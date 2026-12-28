package io.streethold.backend.training.advice

import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.plan.AdviceKind
import io.streethold.contracts.api.plan.InputSource
import io.streethold.contracts.api.plan.PlanEffort
import io.streethold.contracts.api.plan.PlanFocus
import io.streethold.contracts.api.plan.PlanInputsDto
import io.streethold.contracts.api.plan.PlanPacesDto
import io.streethold.contracts.api.plan.PlanWishesDto
import io.streethold.contracts.api.plan.RunFeeling
import io.streethold.contracts.api.plan.ScheduledWorkoutDto
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.StepActualDto
import io.streethold.contracts.api.plan.StepComparisonDto
import io.streethold.contracts.api.plan.TrainingPhase
import io.streethold.contracts.api.plan.WeekSign
import io.streethold.contracts.api.plan.WorkoutRole
import io.streethold.contracts.workout.StepDuration
import io.streethold.contracts.workout.StepIntent
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutEstimate
import io.streethold.contracts.workout.WorkoutStep
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import org.junit.jupiter.api.Test

class PlanAdvisorTest {
    private fun day(d: Int) = LocalDate(2026, 12, d)

    private val inputs = PlanInputsDto(
        runDaysPerWeek = 4, restDays = listOf(1, 5), restDaysSource = InputSource.ENTERED, longRunDay = 7,
        currentWeeklySeconds = 3 * 3600, currentWeeklySource = InputSource.ENTERED,
        longestRecentRunSeconds = 75 * 60, longestRecentRunSource = InputSource.ENTERED,
        paces = PlanPacesDto(330, 275, 255), zonePacesSecondsPerKm = mapOf(1 to 360, 2 to 330, 3 to 302, 4 to 275, 5 to 255),
    )

    private fun at(pace: Int, minutes: Int) = WorkoutStep.Single(StepIntent.ACTIVE, StepDuration.Time(minutes * 60), StepTarget.Pace(pace, 5))

    private fun w(
        id: String, on: LocalDate, role: WorkoutRole = WorkoutRole.EASY, status: ScheduledWorkoutStatus = ScheduledWorkoutStatus.PLANNED,
        minutes: Int = 40, planId: String? = "p", may: String? = null,
    ) = ScheduledWorkoutDto(
        id = id, planId = planId, scheduledOn = on, kind = if (role == WorkoutRole.RACE) ScheduledWorkoutKind.RACE else ScheduledWorkoutKind.WORKOUT, role = role,
        definition = WorkoutDefinition(sport = Sport.RUNNING, name = role.name, steps = listOf(at(if (role == WorkoutRole.EASY) 330 else 275, minutes))),
        estimate = WorkoutEstimate(minutes * 60, null, null, emptySet()), status = status, suggestedActivityId = may, version = 1,
        updatedAt = Instant.parse("2026-12-01T00:00:00Z"),
    )

    /** Two weeks from Monday 14 December: easy Tuesday, hard Wednesday, easy Saturday, long Sunday. */
    private val calendar = listOf(
        w("e1", day(15)), w("t1", day(16), WorkoutRole.THRESHOLD, minutes = 60), w("e2", day(19)), w("l1", day(20), WorkoutRole.LONG, minutes = 90),
        w("e3", day(22)), w("t2", day(23), WorkoutRole.INTERVALS, minutes = 60), w("e4", day(26)), w("l2", day(27), WorkoutRole.LONG, minutes = 90),
    )

    private fun input(
        today: LocalDate, workouts: List<ScheduledWorkoutDto> = calendar, night: Night? = null, ranToday: Boolean = false,
        phases: Map<LocalDate, TrainingPhase> = emptyMap(), sessions: List<PaceSession> = emptyList(), answered: Map<String, LocalDate> = emptyMap(),
    ) = AdviceInput(today, "p", day(31), inputs, workouts, phases, night, ranToday, sessions, answered, maxHr = 190)

    /** Everything before [today] done, but for those in [missed]. */
    private fun doneBut(today: LocalDate, vararg missed: String, workouts: List<ScheduledWorkoutDto> = calendar) =
        workouts.map { if (it.scheduledOn < today && it.id !in missed) it.copy(status = ScheduledWorkoutStatus.COMPLETED) else it }

    private val lowHrv = Night(7 * 3600, 80, 38, 45)

    private fun moves(a: Advice?) = a?.changes.orEmpty().map {
        when (it) {
            is PlanChange.Move -> "${it.workout.id} to ${it.to.day}"
            is PlanChange.Ease -> "${it.workout.id} easy ${(it.definition.steps.single() as WorkoutStep.Single).duration}"
            is PlanChange.Skip -> "${it.workout.id} skipped"
            is PlanChange.Become -> "${it.workout.id} ${it.definition.name} ${it.definition.steps.sumOf { s -> ((s as WorkoutStep.Single).duration as StepDuration.Time).seconds } / 60}"
        }
    }

    @Test
    fun `a night is rough when HRV is under your own range or the sleep was very short, and unknown is never rough`() {
        assertTrue(lowHrv.rough)
        assertTrue(Night(4 * 3600 + 1800, null, null, null).rough)
        assertTrue(Night(5 * 3600 + 1800, 52, 50, 45).rough)
        assertTrue(!Night(5 * 3600 + 1800, 70, 50, 45).rough, "short but good")
        assertTrue(!Night(8 * 3600, 55, 50, 45).rough, "poor but long")
        assertTrue(!Night(null, null, null, null).rough)
        assertTrue(!Night(null, null, 30, null).rough, "no range to compare with")
    }

    @Test
    fun `after a rough night the hard session trades places with the next easy run that leaves days between`() {
        // Saturday's easy run is next to Sunday's long run, so there is no swap: today becomes easy.
        val wednesday = input(day(16), doneBut(day(16)), lowHrv)
        assertEquals(listOf("t1 easy Time(seconds=2700)"), moves(PlanAdvisor.advise(wednesday)))

        val friday = calendar.map { if (it.id == "e2") it.copy(scheduledOn = day(18)) else it }
        val advice = PlanAdvisor.advise(input(day(16), doneBut(day(16), workouts = friday), lowHrv))
        assertEquals(AdviceKind.EASE_TODAY, advice?.kind)
        assertEquals(listOf("t1 to 18", "e2 to 16"), moves(advice))
    }

    @Test
    fun `a rough night says nothing about an easy day, a race, a run already done or an answered question`() {
        assertNull(PlanAdvisor.advise(input(day(15), night = lowHrv)))
        assertNull(PlanAdvisor.advise(input(day(16), doneBut(day(16)), lowHrv, ranToday = true)))
        assertNull(PlanAdvisor.advise(input(day(16), doneBut(day(16)), lowHrv, answered = mapOf(PlanAdvisor.easeSubject(day(16)) to day(16)))))
        assertNull(PlanAdvisor.advise(input(day(16), doneBut(day(16)), night = null)))
        assertNull(PlanAdvisor.advise(input(day(16), listOf(w("r", day(16), WorkoutRole.RACE)), lowHrv)))
        assertNull(PlanAdvisor.advise(input(day(16), listOf(w("own", day(16), WorkoutRole.THRESHOLD, planId = null)), lowHrv)), "your own workouts are yours")
    }

    @Test
    fun `a missed hard session moves to the first free day that isn't a rest day or next to a demanding one`() {
        // Missed on Wednesday, today Thursday: free, Friday is a rest day anyway.
        val advice = PlanAdvisor.advise(input(day(17), doneBut(day(17), "t1")))
        assertEquals(AdviceKind.MISSED_RUN, advice?.kind)
        assertEquals(listOf("t1 to 17"), moves(advice))
        // With a run today already, only days next to the long run are left before Monday, and Tuesday is next to intervals.
        val late = PlanAdvisor.advise(input(day(17), doneBut(day(17), "t1"), ranToday = true))
        assertEquals(AdviceKind.DROP_MISSED, late?.kind)
        assertEquals(listOf("t1 skipped"), moves(late))
        assertEquals(AdviceKind.DROP_MISSED, PlanAdvisor.advise(input(day(17), doneBut(day(17), "t1"), lowHrv))?.kind, "not today after a rough night")
    }

    @Test
    fun `a missed long run takes an easy run's place, but never in an easier week`() {
        // Missed on Sunday; Monday is a rest day, Tuesday next to Wednesday's intervals.
        val soon = calendar.map { if (it.id == "t2") it.copy(scheduledOn = day(24)) else it }
        val missed = doneBut(day(21), "l1", workouts = soon)
        assertEquals(listOf("l1 to 22", "e3 skipped"), moves(PlanAdvisor.advise(input(day(21), missed))))
        assertEquals(AdviceKind.DROP_MISSED, PlanAdvisor.advise(input(day(21), missed, phases = mapOf(day(21) to TrainingPhase.RECOVERY)))?.kind)
        assertEquals(AdviceKind.DROP_MISSED, PlanAdvisor.advise(input(day(21), doneBut(day(21), "l1")))?.kind)
    }

    @Test
    fun `a missed easy run, one that may have been done, and an old one are left alone`() {
        assertNull(PlanAdvisor.advise(input(day(16), doneBut(day(16), "e1"))))
        assertNull(PlanAdvisor.advise(input(day(17), doneBut(day(17), "t1").map { if (it.id == "t1") it.copy(suggestedActivityId = "a") else it })))
        assertNull(PlanAdvisor.advise(input(day(22), doneBut(day(22), "t1"))))
        assertNull(PlanAdvisor.advise(input(day(17), doneBut(day(17), "t1"), answered = mapOf(PlanAdvisor.missedSubject("t1") to day(17)))))
    }

    @Test
    fun `nothing moves close before the race`() {
        val race = listOf(w("t1", day(16), WorkoutRole.INTERVALS), w("e", day(18)), w("r", day(21), WorkoutRole.RACE))
        assertEquals(AdviceKind.DROP_MISSED, PlanAdvisor.advise(input(day(17), race))?.kind)
    }

    @Test
    fun `three sessions off the same way change the paces, half as much and at most ten seconds`() {
        fun sessions(vararg off: Double, calm: Boolean = true) = off.mapIndexed { i, o -> PaceSession(day(1 + 3 * i), o, calm) }
        val today = day(15)
        val faster = assertNotNull(PlanAdvisor.advise(input(today, sessions = sessions(-9.0, -11.0, -10.0))))
        assertEquals(AdviceKind.FASTER_PACES, faster.kind)
        assertEquals(270, faster.paces?.tempo)
        assertEquals(250, faster.paces?.interval)
        assertEquals(330, faster.paces?.easy, "easy stays easy")
        assertEquals(285, PlanAdvisor.advise(input(today, sessions = sessions(40.0, 30.0, 50.0)))?.paces?.tempo)

        assertNull(PlanAdvisor.advise(input(today, sessions = sessions(-9.0, -11.0, -10.0, calm = false))), "fast, but at a high or unknown heart rate")
        assertNull(PlanAdvisor.advise(input(today, sessions = sessions(-9.0, 2.0, -10.0))))
        assertNull(PlanAdvisor.advise(input(today, sessions = sessions(-9.0, -11.0))))
        assertNull(PlanAdvisor.advise(input(today, sessions = sessions(-9.0, -11.0, -10.0), answered = mapOf(PlanAdvisor.pacesSubject("p") to day(4)))), "asked before: three new ones first")
    }

    @Test
    fun `a session counts its steps at the plan's paces, with their heart rate`() {
        fun step(target: Int, secondsPerKm: Double, hr: Int?, seconds: Double = 480.0, intent: StepIntent = StepIntent.ACTIVE) = StepComparisonDto(
            0, 0, intent = intent, duration = StepDuration.Time(480), target = StepTarget.Pace(target, 5),
            actual = StepActualDto(0.0, seconds, avgSpeedMps = 1000 / secondsPerKm, avgHr = hr), completed = true,
        )
        val s = assertNotNull(PlanAdvisor.session(day(2), listOf(step(330, 300.0, 120, intent = StepIntent.WARMUP), step(275, 265.0, 165), step(275, 267.0, 168)), inputs, 190))
        assertEquals(-9.0, s.offBy, 0.01)
        assertTrue(s.calm)
        assertEquals(false, PlanAdvisor.session(day(2), listOf(step(275, 265.0, 180)), inputs, 190)?.calm)
        assertEquals(false, PlanAdvisor.session(day(2), listOf(step(275, 265.0, null)), inputs, 190)?.calm)
        assertEquals(false, PlanAdvisor.session(day(2), listOf(step(275, 265.0, 150)), inputs, null)?.calm)
        assertNull(PlanAdvisor.session(day(2), listOf(step(255, 200.0, 150, seconds = 20.0)), inputs, 190), "strides")
        assertNull(PlanAdvisor.session(day(2), listOf(step(290, 280.0, 150)), inputs, 190), "race pace says nothing about these")
    }

    @Test
    fun `new paces reach every step at the old ones, but not the goal's race pace`() {
        val old = PlanAdvisor.pacesOf(inputs)!!
        val new = old.copy(tempo = 270, interval = 250)
        val d = WorkoutDefinition(sport = Sport.RUNNING, name = "Mixed", steps = listOf(at(330, 10), WorkoutStep.Repeat(3, listOf(at(275, 5), at(255, 2))), at(301, 5)))
        val paces = { x: WorkoutDefinition -> x.steps.flatMap { if (it is WorkoutStep.Repeat) it.steps else listOf(it) }.map { ((it as WorkoutStep.Single).target as StepTarget.Pace).secondsPerKm } }
        assertEquals(listOf(330, 270, 250, 301), paces(PlanAdvisor.repaced(d, old, new)))
        assertEquals(d.copy(name = "4 × 5 min at race pace"), PlanAdvisor.repaced(d.copy(name = "4 × 5 min at race pace"), old, new))
    }

    @Test
    fun `a break clears its days and the way back depends on how long it was`() {
        fun plan(from: Int, days: Int, sick: Boolean = false) = BreakPlanner.plan(day(from), days, sick, "p", day(31), inputs, calendar)
        val short = plan(15, 3)
        assertEquals(listOf("e1 skipped", "t1 skipped"), short.changes.map { "${it.workout.id} skipped" })
        assertNull(short.easyUntil)

        val sick = plan(15, 4, sick = true)
        assertEquals(listOf("e1", "t1"), sick.changes.filterIsInstance<PlanChange.Skip>().map { it.workout.id })
        assertEquals(listOf("e2", "l1"), sick.changes.filterIsInstance<PlanChange.Ease>().map { it.workout.id })
        assertEquals(day(20), sick.easyUntil)

        // Two weeks off would last past the 31st; from the 5th, half as long at first, then three quarters.
        val long = plan(5, 14)
        assertEquals(day(28), long.easyUntil)
        assertEquals(listOf("e2 easy Time(seconds=1200)", "l1 easy Time(seconds=2700)", "e3 easy Time(seconds=1200)"), moves(Advice(AdviceKind.EASE_TODAY, "", long.changes.filterIsInstance<PlanChange.Ease>())).take(3))
        assertEquals("l2 easy Time(seconds=4200)", moves(Advice(AdviceKind.EASE_TODAY, "", long.changes)).last())
    }

    /** What the running plan asked for and got, with the next Monday free to build it anew from. */
    private fun lately(
        weeks: List<PlannedAndRun> = emptyList(), felt: List<FeltRun> = emptyList(), wishes: PlanWishesDto = PlanWishesDto(), focus: PlanFocus? = null,
        answered: Map<String, LocalDate> = emptyMap(), missed: Boolean = false, from: LocalDate? = day(21),
    ) = AdviceInput(
        day(16), "p", day(31), inputs.copy(wishes = wishes, focus = focus), if (missed) doneBut(day(16), "t0", workouts = calendar + w("t0", day(9), WorkoutRole.THRESHOLD)) else doneBut(day(16)),
        emptyMap(), null, false, emptyList(), answered, maxHr = 190, lately = weeks, felt = felt, from = from,
    )

    private fun weeks(vararg w: Pair<Int, Int>) = w.map { (planned, run) -> PlannedAndRun(planned * 60, run * 60) }

    @Test
    fun `two weeks with much less running than planned fit the rest to what is run`() {
        val advice = PlanAdvisor.advise(lately(weeks(200 to 90, 210 to 120)))
        assertEquals(AdviceKind.FIT_TO_RUNS, advice?.kind)
        assertEquals(410 * 60 to 210 * 60, advice?.planned to advice?.ran)
        assertEquals(PlanWishesDto(), advice?.reshape?.wishes)
        assertNull(PlanAdvisor.advise(lately(weeks(200 to 150, 210 to 140))), "a run missed here and there changes nothing")
        assertNull(PlanAdvisor.advise(lately(weeks(200 to 90))), "one week says little")
        assertNull(PlanAdvisor.advise(lately(weeks(200 to 90, 210 to 120), from = null)), "nothing left to build anew")
        val subject = PlanAdvisor.fitSubject("p")
        assertNull(PlanAdvisor.advise(lately(weeks(200 to 90, 210 to 120), answered = mapOf(subject to day(3)))), "a no holds for two weeks")
        assertEquals(AdviceKind.FIT_TO_RUNS, PlanAdvisor.advise(lately(weeks(200 to 90, 210 to 120), answered = mapOf(subject to day(2))))?.kind)
    }

    private fun felt(vararg f: Pair<Int, RunFeeling>) = f.map { (d, feeling) -> FeltRun(day(d), feeling) }

    @Test
    fun `runs that felt too hard make the plan a step easier, and easy ones a step harder`() {
        val hard = felt(8 to RunFeeling.HARD, 10 to RunFeeling.RIGHT, 13 to RunFeeling.HARD)
        val easier = PlanAdvisor.advise(lately(felt = hard))
        assertEquals(AdviceKind.EASIER_PLAN, easier?.kind)
        assertEquals(PlanEffort.EASIER, easier?.reshape?.wishes?.effort)
        assertEquals(1.0, easier?.reshape?.share)
        val lowest = PlanAdvisor.advise(lately(felt = hard, wishes = PlanWishesDto(effort = PlanEffort.EASIER)))
        assertEquals(PlanEffort.EASIER to 0.9, lowest?.reshape?.let { it.wishes.effort to it.share }, "already the easiest: a tenth less running")
        assertNull(PlanAdvisor.advise(lately(felt = felt(8 to RunFeeling.HARD, 10 to RunFeeling.RIGHT, 13 to RunFeeling.RIGHT))))
        assertNull(PlanAdvisor.advise(lately(felt = felt(8 to RunFeeling.HARD, 10 to RunFeeling.HARD))), "two runs are too few to say")

        val easy = felt(8 to RunFeeling.EASY, 10 to RunFeeling.EASY, 13 to RunFeeling.EASY)
        assertEquals(PlanEffort.HARDER, PlanAdvisor.advise(lately(felt = easy))?.takeIf { it.kind == AdviceKind.HARDER_PLAN }?.reshape?.wishes?.effort)
        assertNull(PlanAdvisor.advise(lately(felt = easy, wishes = PlanWishesDto(effort = PlanEffort.HARDER))), "there is nothing harder")
        assertNull(PlanAdvisor.advise(lately(felt = easy, wishes = PlanWishesDto(hurts = true))), "never when something hurts")
        assertNull(PlanAdvisor.advise(lately(felt = easy, focus = PlanFocus.COMEBACK)), "nor on the way back")
        assertNull(PlanAdvisor.advise(lately(felt = easy, missed = true)), "nor when a run was missed")
        assertNull(PlanAdvisor.advise(lately(felt = easy, answered = mapOf(PlanAdvisor.feltSubject("p") to day(9)))), "only runs since the last answer count")
    }

    private val week = WeekRun(day(14), plannedSeconds = 230 * 60, ranSeconds = 230 * 60, mostRan = 230 * 60, longest = 90 * 60, roughNights = 0)
    private val loading = mapOf(day(14) to TrainingPhase.BASE, day(21) to TrainingPhase.BUILD)

    /** Sunday, everything done; the next week has two easy runs of 40 min, a hard one of 60 and a long one of 90. */
    private fun look(
        week: WeekRun = this.week, workouts: List<ScheduledWorkoutDto> = calendar.map { if (it.scheduledOn <= day(20)) it.copy(status = ScheduledWorkoutStatus.COMPLETED) else it },
        phases: Map<LocalDate, TrainingPhase> = loading, sessions: List<PaceSession> = emptyList(), felt: List<FeltRun> = emptyList(), wishes: PlanWishesDto = PlanWishesDto(),
        answered: Map<String, LocalDate> = emptyMap(), today: LocalDate = day(20),
    ) = PlanAdvisor.weekly(
        AdviceInput(today, "p", day(31), inputs.copy(wishes = wishes), workouts, phases, null, true, sessions, answered, 190, felt = felt, week = week),
    )

    private val easyLong = listOf(FeltRun(day(20), RunFeeling.EASY))

    @Test
    fun `the week is looked at from Sunday to Monday`() {
        assertEquals(listOf(null, day(14), day(14), null), listOf(19, 20, 21, 22).map { PlanAdvisor.weekToLookAt(day(it)) })
        assertNull(look(workouts = calendar), "today's long run is still to come")
        assertNull(look(answered = mapOf(PlanAdvisor.weekSubject("p", day(14)) to day(20))))
        assertNull(look(phases = mapOf(day(14) to TrainingPhase.TAPER, day(21) to TrainingPhase.RACE)), "the race week is the race week")
    }

    @Test
    fun `a good week that felt easy gives the next one a little more, within the limits`() {
        val up = assertNotNull(look(felt = easyLong))
        assertEquals(AdviceKind.WEEK_UP, up.kind)
        assertNull(up.sign)
        assertEquals(listOf("e3 EASY 45", "e4 EASY 45"), moves(up))
        // The next week is a tenth more already.
        val most = look(week.copy(mostRan = 210 * 60), felt = easyLong)
        assertEquals(AdviceKind.WEEK_KEEP to emptyList(), most?.kind to moves(most))
        assertEquals(AdviceKind.WEEK_KEEP, look()?.kind, "nobody said it was easy")
        assertEquals(AdviceKind.WEEK_KEEP, look(felt = easyLong, wishes = PlanWishesDto(hurts = true))?.kind)
        assertEquals(AdviceKind.WEEK_KEEP, look(felt = easyLong, phases = loading + (day(21) to TrainingPhase.RECOVERY))?.kind)
    }

    @Test
    fun `a week with little running or two bad signs gives the next one less`() {
        val less = assertNotNull(look(week.copy(ranSeconds = 160 * 60)))
        assertEquals(AdviceKind.WEEK_DOWN to WeekSign.RAN_LESS, less.kind to less.sign)
        assertEquals(230 * 60 to 160 * 60, less.planned to less.ran)
        assertEquals(listOf("e3 EASY 30", "e4 EASY 30", "l2 LONG 75"), moves(less))
        val two = look(week.copy(roughNights = 3), felt = listOf(FeltRun(day(16), RunFeeling.HARD)))
        assertEquals(AdviceKind.WEEK_DOWN to WeekSign.FELT_HARD, two?.kind to two?.sign)
        val one = look(week.copy(roughNights = 3))
        assertEquals(AdviceKind.WEEK_KEEP to WeekSign.ROUGH_NIGHTS, one?.kind to one?.sign)
        assertEquals(emptyList(), moves(look(week.copy(ranSeconds = 160 * 60), phases = loading + (day(21) to TrainingPhase.RECOVERY))), "easier already")
    }

    @Test
    fun `a hard run that was too slow or not done comes again instead of the next one`() {
        val workouts = calendar.map {
            when (it.id) {
                "t1" -> it.copy(definition = it.definition.copy(name = "Tempo 15 min", steps = listOf(at(330, 15), at(275, 15))))
                "t2" -> it.copy(role = WorkoutRole.THRESHOLD, definition = it.definition.copy(name = "Tempo 20 min", steps = listOf(at(330, 15), at(275, 20))))
                else -> it
            }
        }
        fun done(vararg missed: String) = workouts.map { if (it.scheduledOn <= day(20)) it.copy(status = if (it.id in missed) ScheduledWorkoutStatus.SKIPPED else ScheduledWorkoutStatus.COMPLETED) else it }
        val slow = look(workouts = done(), sessions = listOf(PaceSession(day(16), 12.0, true)))
        assertEquals(Triple(AdviceKind.WEEK_KEEP, WeekSign.SLOWER, listOf("t2 Tempo 15 min 30")), Triple(slow?.kind, slow?.sign, moves(slow)))
        val missed = look(workouts = done("t1"))
        assertEquals(Triple(AdviceKind.WEEK_KEEP, WeekSign.MISSED_HARD, listOf("t2 Tempo 15 min 30")), Triple(missed?.kind, missed?.sign, moves(missed)))
        // Threshold and hills are different runs: one doesn't stand in for the other.
        val other = done("t1").map { if (it.id == "t2") it.copy(role = WorkoutRole.INTERVALS, definition = it.definition.copy(name = "Hills 8 × 45 s")) else it }
        assertEquals(emptyList(), moves(look(workouts = other)))
        // At paces that aren't the plan's any more it stays in the past.
        val before = done("t1").map { if (it.id == "t1") it.copy(definition = it.definition.copy(steps = listOf(at(330, 15), at(290, 15)))) else it }
        assertEquals(emptyList(), moves(look(workouts = before)))
    }
}
