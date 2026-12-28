package io.streethold.backend.training.advice

import io.streethold.backend.training.engine.Paces
import io.streethold.backend.training.engine.PlanGenerator
import io.streethold.backend.training.engine.Resize
import io.streethold.backend.training.engine.WorkoutLibrary
import io.streethold.backend.training.monday
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.plan.AdviceKind
import io.streethold.contracts.api.plan.PlanEffort
import io.streethold.contracts.api.plan.PlanFocus
import io.streethold.contracts.api.plan.PlanInputsDto
import io.streethold.contracts.api.plan.PlanWishesDto
import io.streethold.contracts.api.plan.RunFeeling
import io.streethold.contracts.api.plan.RunningZonesDto
import io.streethold.contracts.api.plan.ScheduledWorkoutDto
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.StepComparisonDto
import io.streethold.contracts.api.plan.TrainingPhase
import io.streethold.contracts.api.plan.WeekSign
import io.streethold.contracts.api.plan.WorkoutRole
import io.streethold.contracts.workout.StepIntent
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutStep
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** What would change about one workout. */
sealed interface PlanChange {
    val workout: ScheduledWorkoutDto

    data class Move(override val workout: ScheduledWorkoutDto, val to: LocalDate) : PlanChange

    /** An easy run in its place, on the same day. */
    data class Ease(override val workout: ScheduledWorkoutDto, val definition: WorkoutDefinition) : PlanChange
    data class Skip(override val workout: ScheduledWorkoutDto) : PlanChange

    /** Longer, shorter, or a harder run from before in its place; what it is for stays. */
    data class Become(override val workout: ScheduledWorkoutDto, val definition: WorkoutDefinition) : PlanChange
}

/** Last night as measured; null where nothing was. */
data class Night(val sleepSeconds: Int?, val sleepScore: Int?, val hrv: Int?, val hrvLow: Int?) {
    val lowHrv: Boolean get() = hrv != null && hrvLow != null && hrv < hrvLow
    private val shortSleep: Boolean
        get() = sleepSeconds != null && (sleepSeconds < VERY_SHORT || sleepSeconds < SHORT && sleepScore != null && sleepScore < POOR_SCORE)

    val rough: Boolean get() = lowHrv || shortSleep

    companion object {
        const val VERY_SHORT = 5 * 3600
        const val SHORT = 6 * 3600

        /** Below this Garmin itself calls the night poor. */
        const val POOR_SCORE = 60
    }
}

/** A completed hard session at the plan's own paces: how far off them it was, and its heart rate. */
data class PaceSession(
    val on: LocalDate,
    /** Seconds per km; negative is faster than asked. */
    val offBy: Double,
    /** Whether every fast part's heart rate is known and no higher than such running normally asks for. */
    val calm: Boolean,
)

/** A whole week of the plan: the running it had, and the running that was done. */
data class PlannedAndRun(val plannedSeconds: Int, val ranSeconds: Int)

/** The week that is looked at on its Sunday or the day after. */
data class WeekRun(
    val monday: LocalDate,
    val plannedSeconds: Int,
    val ranSeconds: Int,
    /** The most run in one of the last four weeks, this one included. */
    val mostRan: Int,
    /** The longest run of the last 30 days. */
    val longest: Int,
    val roughNights: Int,
)

/** How a harder or long run of the plan felt. */
data class FeltRun(val on: LocalDate, val feeling: RunFeeling)

/** The rest of the plan built anew: with these [wishes], from [share] of what is run now. */
data class Reshape(val wishes: PlanWishesDto, val share: Double = 1.0)

/** The plan and the days around today. */
class AdviceInput(
    val today: LocalDate,
    val planId: String,
    val planEnd: LocalDate,
    val inputs: PlanInputsDto,
    /** Everything on the calendar from two weeks back to three weeks ahead, with activities that may match. */
    val workouts: List<ScheduledWorkoutDto>,
    /** By Monday. */
    val phases: Map<LocalDate, TrainingPhase>,
    /** The night that ended today. */
    val night: Night?,
    val ranToday: Boolean,
    /** Oldest first. */
    val sessions: List<PaceSession>,
    /** What was answered before, by subject, and when. */
    val answered: Map<String, LocalDate>,
    val maxHr: Int?,
    /** The last two whole weeks, when both were in the plan as it is now and without days off. */
    val lately: List<PlannedAndRun> = emptyList(),
    /** Oldest first. */
    val felt: List<FeltRun> = emptyList(),
    /** The Monday the plan could be built anew from; null when it can't, or for an app that doesn't know of it. */
    val from: LocalDate? = null,
    /** The week to look at; null on other days, or when it had days off. */
    val week: WeekRun? = null,
)

class Advice(
    val kind: AdviceKind,
    val subject: String,
    val changes: List<PlanChange> = emptyList(),
    val paces: Paces? = null,
    val reshape: Reshape? = null,
    /** For [AdviceKind.FIT_TO_RUNS]: seconds planned and run in the last two weeks. */
    val planned: Int? = null,
    val ran: Int? = null,
    val sign: WeekSign? = null,
)

/**
 * When the plan suggests changing itself, from fixed rules: one suggestion at a time, the most pressing first.
 *
 * - **Rough night:** a hard session or long run is planned today, and last night's HRV was below the runner's own usual
 *   range (as in trials of HRV-guided training, which run easy on such days), or the sleep was very short. The session
 *   trades places with an easy run of the next days; without one, today becomes an easy run.
 * - **Missed:** a hard session or long run of the last days wasn't done. It moves to a day with room, or takes an easy
 *   run's place; without room it is let go. A missed easy run isn't worth a word.
 * - **Paces:** the last three sessions at the plan's paces were all faster than asked at a normal heart rate, or all
 *   slower.
 * - **Much less run than planned:** under [FIT_BELOW] of two whole weeks. The rest is built anew from what is run now.
 * - **How it felt:** two of the last three harder or long runs too hard, and the rest gets a step easier; all three
 *   easy with nothing missed, and it gets a step harder. Trials that adjusted training to how runners recover had
 *   better results than fixed programs (Nuuttila et al., 2022).
 * - **Every week:** on Sunday the week is looked at whole. After a good one that felt easy, the next has a little more;
 *   after one with much less running than planned, or with two [WeekSign]s, a little less; otherwise it stays. A hard
 *   run that was missed or too slow comes again instead of the next one.
 *
 * Demanding days (hard, long or a race) never end up next to each other, no week gets more than [MAX_HARD] hard
 * sessions or loses its last rest day, and easier weeks stay easy. What wasn't measured suggests nothing.
 */
object PlanAdvisor {
    const val MAX_HARD = 2

    /** How many days ahead a session of today may go, and how long ago a missed one may be. */
    const val AHEAD = 4
    const val MISSED_DAYS = 3

    /** Days between two long runs, at least. */
    const val LONG_APART = 5

    /** Days before a race without anything moved to them. */
    const val BEFORE_RACE = 4
    const val EASY_MAX_SECONDS = 45 * 60
    const val EASY_MIN_SECONDS = 20 * 60

    const val PACE_SESSIONS = 3
    /** The part of the planned running below which the plan no longer fits, and how long a no to that holds. */
    const val FIT_BELOW = 0.65
    const val FIT_WEEKS = 2
    const val FIT_AGAIN_DAYS = 14

    const val FELT_RUNS = 3
    const val FELT_HARD = 2

    /** What is left of the running for someone whose plan is the easiest already and still too hard. */
    const val LESS = 0.9

    /** The week as a whole: well under what was planned, as good as all of it, and nights from which on it was a rough one. */
    const val WEEK_LITTLE = 0.75
    const val WEEK_DONE = 0.9
    const val WEEK_ROUGH_NIGHTS = 3
    const val WEEK_STEP = 5 * 60
    const val WEEK_MORE_RUNS = 2
    const val WEEK_LESS = 0.85

    const val FASTER_BY = 6.0
    const val SLOWER_BY = 8.0

    private val EASING = setOf(TrainingPhase.RECOVERY, TrainingPhase.TAPER, TrainingPhase.RACE)

    fun easeSubject(day: LocalDate) = "EASE:$day"
    fun missedSubject(workoutId: String) = "MISSED:$workoutId"
    fun pacesSubject(planId: String) = "PACES:$planId"

    fun fitSubject(planId: String) = "FIT:$planId"
    fun feltSubject(planId: String) = "FELT:$planId"

    fun weekSubject(planId: String, monday: LocalDate) = "WEEK:$planId:$monday"

    fun advise(input: AdviceInput): Advice? = roughNight(input) ?: fitToRuns(input) ?: missed(input) ?: felt(input) ?: paces(input) ?: weekly(input)

    /** The Monday of the week to look at on [today]: this one on Sunday, the last one the day after. */
    fun weekToLookAt(today: LocalDate): LocalDate? = when (today.dayOfWeek) {
        DayOfWeek.SUNDAY -> monday(today)
        DayOfWeek.MONDAY -> today.minus(7, DateTimeUnit.DAY)
        else -> null
    }

    fun weekly(i: AdviceInput): Advice? {
        val week = i.week?.takeIf { it.plannedSeconds > 0 } ?: return null
        val subject = weekSubject(i.planId, week.monday)
        val next = week.monday.plus(7, DateTimeUnit.DAY)
        val phase = i.phases[next]
        if (subject in i.answered || phase == null || phase == TrainingPhase.RACE) return null
        val days = week.monday..week.monday.plus(6, DateTimeUnit.DAY)
        val done = i.workouts.filter { it.planId == i.planId && it.scheduledOn in days && !it.race }
        // What is still to come today counts too.
        if (done.any { it.open && it.scheduledOn >= i.today }) return null

        val missed = done.filter { i.hard(it) && it.status != ScheduledWorkoutStatus.COMPLETED }
        val slow = i.sessions.filter { it.on in days && it.offBy >= SLOWER_BY }.map { it.on }
        val felt = i.felt.filter { it.on in days }.map { it.feeling }
        val share = week.ranSeconds.toDouble() / week.plannedSeconds
        val signs = buildList {
            if (share < WEEK_LITTLE) add(WeekSign.RAN_LESS)
            if (RunFeeling.HARD in felt) add(WeekSign.FELT_HARD)
            if (missed.isNotEmpty()) add(WeekSign.MISSED_HARD)
            if (slow.isNotEmpty()) add(WeekSign.SLOWER)
            if (week.roughNights >= WEEK_ROUGH_NIGHTS) add(WeekSign.ROUGH_NIGHTS)
        }
        val coming = i.workouts.filter { it.planId == i.planId && it.open && it.scheduledOn >= maxOf(next, i.today) && it.scheduledOn < next.plus(7, DateTimeUnit.DAY) && !it.race }
            .sortedBy { it.scheduledOn }
        // An easier week, or one before the race, is as it should be.
        val loading = phase !in EASING
        val wishes = i.inputs.wishes
        val careful = wishes.hurts || wishes.effort == PlanEffort.EASIER || i.inputs.focus == PlanFocus.COMEBACK || i.inputs.focus == PlanFocus.MAINTAIN
        val again = done.lastOrNull { i.hard(it) && (it in missed || it.scheduledOn in slow) }?.let { i.again(it, coming) }
        val (kind, changes) = when {
            loading && (WeekSign.RAN_LESS in signs || signs.size >= 2) -> AdviceKind.WEEK_DOWN to i.less(coming, again)
            loading && signs.isEmpty() && share >= WEEK_DONE && RunFeeling.EASY in felt && !careful ->
                i.more(coming, week).let { (if (it.isEmpty()) AdviceKind.WEEK_KEEP else AdviceKind.WEEK_UP) to it }
            else -> AdviceKind.WEEK_KEEP to listOfNotNull(again)
        }
        return Advice(kind, subject, changes, planned = week.plannedSeconds, ran = week.ranSeconds, sign = signs.firstOrNull())
    }

    /** [before] once more, in the place of the next hard run of its kind. */
    private fun AdviceInput.again(before: ScheduledWorkoutDto, coming: List<ScheduledWorkoutDto>): PlanChange? {
        val targets = targets(before.definition.steps)
        // One at paces that are no longer the plan's stays in the past.
        if (inputs.paces != null && targets.isNotEmpty() && targets.none { it == inputs.paces!!.tempoSecondsPerKm || it == inputs.paces!!.intervalSecondsPerKm }) return null
        val next = coming.firstOrNull { it.role == before.role && kind(it) == kind(before) } ?: return null
        return if (next.definition == before.definition) null else PlanChange.Become(next, before.definition)
    }

    private fun kind(w: ScheduledWorkoutDto) = if (w.role == WorkoutRole.THRESHOLD) "tempo" else w.definition.name.takeWhile { !it.isDigit() }

    private fun targets(steps: List<WorkoutStep>): List<Int> = steps.flatMap { s ->
        when (s) {
            is WorkoutStep.Repeat -> targets(s.steps)
            is WorkoutStep.Single -> listOfNotNull((s.target as? StepTarget.Pace)?.secondsPerKm)
        }
    }

    /** Five minutes more for up to [WEEK_MORE_RUNS] runs, easy ones first: never past a tenth more than the most run lately, for the week or the long run. */
    private fun AdviceInput.more(coming: List<ScheduledWorkoutDto>, week: WeekRun): List<PlanChange> {
        var room = PlanGenerator.MAX_GROWTH * week.mostRan - coming.sumOf { it.estimate.durationSeconds ?: 0 }
        return coming.filter { it.role == WorkoutRole.EASY || it.role == WorkoutRole.LONG }.sortedBy { it.role == WorkoutRole.LONG }.mapNotNull { w ->
            val seconds = (w.estimate.durationSeconds ?: return@mapNotNull null) + WEEK_STEP
            if (room < WEEK_STEP || w.role == WorkoutRole.LONG && seconds > PlanGenerator.longestNext(week.longest)) return@mapNotNull null
            if (w.role == WorkoutRole.EASY && inputs.wishes.maxRunSeconds.let { it != null && seconds > it }) return@mapNotNull null
            Resize.longer(w.definition, WEEK_STEP)?.let { PlanChange.Become(w, it) }?.also { room -= WEEK_STEP }
        }.take(WEEK_MORE_RUNS)
    }

    /** Every easy and long run a little shorter, and one hard run at most: [again], when there is one. */
    private fun AdviceInput.less(coming: List<ScheduledWorkoutDto>, again: PlanChange?): List<PlanChange> {
        val first = again?.workout ?: coming.firstOrNull { hard(it) }
        return coming.mapNotNull { w ->
            val seconds = w.estimate.durationSeconds ?: return@mapNotNull null
            val less = ((seconds * WEEK_LESS / WEEK_STEP).toInt() * WEEK_STEP).coerceAtLeast(EASY_MIN_SECONDS)
            when {
                hard(w) -> if (w.id == first?.id) again else PlanChange.Ease(w, easyRun(inputs, less.coerceAtMost(EASY_MAX_SECONDS)))
                less >= seconds -> null
                else -> Resize.within(w.definition, less)?.let { PlanChange.Become(w, it) }
            }
        }
    }

    fun fitToRuns(i: AdviceInput): Advice? {
        if (i.from == null || i.lately.size < FIT_WEEKS) return null
        val subject = fitSubject(i.planId)
        if (i.answered[subject]?.let { i.today <= it.plus(FIT_AGAIN_DAYS - 1, DateTimeUnit.DAY) } == true) return null
        val planned = i.lately.sumOf { it.plannedSeconds }
        val ran = i.lately.sumOf { it.ranSeconds }
        if (ran >= FIT_BELOW * planned) return null
        return Advice(AdviceKind.FIT_TO_RUNS, subject, reshape = Reshape(i.inputs.wishes), planned = planned, ran = ran)
    }

    fun felt(i: AdviceInput): Advice? {
        if (i.from == null) return null
        val subject = feltSubject(i.planId)
        val answered = i.answered[subject]
        val last = i.felt.filter { answered == null || it.on > answered }.takeLast(FELT_RUNS)
        if (last.size < FELT_RUNS) return null
        val wishes = i.inputs.wishes
        if (last.count { it.feeling == RunFeeling.HARD } >= FELT_HARD) {
            val lower = PlanEffort.entries.getOrNull(wishes.effort.ordinal - 1)
            val reshape = if (lower != null) Reshape(wishes.copy(effort = lower)) else Reshape(wishes, LESS)
            return Advice(AdviceKind.EASIER_PLAN, subject, reshape = reshape)
        }
        val higher = PlanEffort.entries.getOrNull(wishes.effort.ordinal + 1) ?: return null
        val careful = wishes.hurts || i.inputs.focus == PlanFocus.COMEBACK || i.inputs.focus == PlanFocus.MAINTAIN
        val missed = i.workouts.any { it.planId == i.planId && it.open && it.scheduledOn < i.today }
        if (careful || missed || last.any { it.feeling != RunFeeling.EASY }) return null
        return Advice(AdviceKind.HARDER_PLAN, subject, reshape = Reshape(wishes.copy(effort = higher)))
    }

    fun roughNight(i: AdviceInput): Advice? {
        val subject = easeSubject(i.today)
        if (i.night?.rough != true || i.ranToday || subject in i.answered) return null
        val hard = i.workouts.singleOrNull { it.planId == i.planId && it.scheduledOn == i.today && it.open && i.demanding(it) && !it.race } ?: return null
        val days = (1..AHEAD).map { i.today.plus(it, DateTimeUnit.DAY) }
        val swap = days.firstNotNullOfOrNull { day -> i.easyOn(day)?.takeIf { i.roomFor(hard, day, listOf(it)) } }
        val changes = if (swap != null) {
            listOf(PlanChange.Move(hard, swap.scheduledOn), PlanChange.Move(swap, i.today))
        } else {
            val seconds = (hard.estimate.durationSeconds ?: EASY_MAX_SECONDS).coerceAtMost(EASY_MAX_SECONDS)
            listOf(PlanChange.Ease(hard, easyRun(i.inputs, seconds)))
        }
        return Advice(AdviceKind.EASE_TODAY, subject, changes)
    }

    fun missed(i: AdviceInput): Advice? {
        val since = i.today.minus(MISSED_DAYS, DateTimeUnit.DAY)
        val w = i.workouts.filter {
            it.planId == i.planId && it.open && !it.race && it.scheduledOn >= since && it.scheduledOn < i.today && i.demanding(it) &&
                // A run that may have been it: that question comes first.
                it.suggestedActivityId == null && missedSubject(it.id) !in i.answered
        }.maxByOrNull { it.scheduledOn } ?: return null
        val first = if (i.ranToday || i.night?.rough == true) 1 else 0
        val days = (first..AHEAD).map { i.today.plus(it, DateTimeUnit.DAY) }
        val free = days.firstOrNull { day -> day.dayOfWeek.isoDayNumber !in i.inputs.restDays && i.on(day).isEmpty() && i.keepsRest(day) && i.roomFor(w, day) }
        if (free != null) return Advice(AdviceKind.MISSED_RUN, missedSubject(w.id), listOf(PlanChange.Move(w, free)))
        val instead = days.firstNotNullOfOrNull { day -> i.easyOn(day)?.takeIf { i.roomFor(w, day, listOf(it)) } }
        if (instead != null) {
            return Advice(AdviceKind.MISSED_RUN, missedSubject(w.id), listOf(PlanChange.Move(w, instead.scheduledOn), PlanChange.Skip(instead)))
        }
        return Advice(AdviceKind.DROP_MISSED, missedSubject(w.id), listOf(PlanChange.Skip(w)))
    }

    fun paces(i: AdviceInput): Advice? {
        val now = i.inputs.paces ?: return null
        val subject = pacesSubject(i.planId)
        val answered = i.answered[subject]
        val last = i.sessions.filter { answered == null || it.on > answered }.takeLast(PACE_SESSIONS)
        if (last.size < PACE_SESSIONS) return null
        val faster = last.all { it.offBy <= -FASTER_BY && it.calm }
        val slower = last.all { it.offBy >= SLOWER_BY }
        if (!faster && !slower) return null
        // Halfway to what was run, in steps of 5 s a km.
        val step = (abs(last.map { it.offBy }.average()) / 2 / 5).roundToInt().coerceIn(1, 2) * 5
        val by = if (faster) -step else step
        val new = Paces(now.easySecondsPerKm, now.tempoSecondsPerKm + by, now.intervalSecondsPerKm + by)
        if (new.interval !in Paces.RANGE || new.tempo >= new.easy) return null
        // Nothing left that they would change.
        if (i.workouts.none { it.planId == i.planId && it.open && it.scheduledOn >= i.today && !it.race }) return null
        return Advice(if (faster) AdviceKind.FASTER_PACES else AdviceKind.SLOWER_PACES, subject, paces = new)
    }

    /** How a completed session went against the plan's tempo and interval pace; null when nothing in it was run at them. */
    fun session(on: LocalDate, steps: List<StepComparisonDto>, inputs: PlanInputsDto, maxHr: Int?): PaceSession? {
        val paces = inputs.paces ?: return null
        var seconds = 0.0
        var off = 0.0
        var calm = maxHr != null
        for (s in steps) {
            val target = (s.target as? StepTarget.Pace)?.secondsPerKm ?: continue
            if (s.intent != StepIntent.ACTIVE || target != paces.tempoSecondsPerKm && target != paces.intervalSecondsPerKm) continue
            // Strides are over before pace or heart rate says anything.
            val actual = s.actual?.takeIf { it.durationSeconds >= 60 } ?: continue
            // A hill or a hot day is no reason to change the paces.
            val speed = (actual.flatSpeedMps ?: actual.avgSpeedMps)?.takeIf { it > 0 } ?: continue
            seconds += actual.durationSeconds
            off += (1000 / speed - target) * actual.durationSeconds
            val limit = if (target == paces.intervalSecondsPerKm) 0.95 else 0.90
            val hr = actual.avgHr
            if (maxHr == null || hr == null || hr > limit * maxHr) calm = false
        }
        return if (seconds >= WorkoutIntensity.HARD_MIN_SECONDS) PaceSession(on, off / seconds, calm) else null
    }

    fun easyRun(inputs: PlanInputsDto, seconds: Int): WorkoutDefinition =
        WorkoutLibrary(pacesOf(inputs), null).easy((seconds / 300.0).roundToInt().times(300).coerceAtLeast(EASY_MIN_SECONDS))

    fun pacesOf(inputs: PlanInputsDto): Paces? = inputs.paces?.let { Paces(it.easySecondsPerKm, it.tempoSecondsPerKm, it.intervalSecondsPerKm) }
        ?: inputs.zonePacesSecondsPerKm.takeIf { inputs.paceMethod != RunningZonesDto.METHOD }.orEmpty().let { z -> Paces(z[2] ?: return null, z[4] ?: return null, z[5] ?: return null) }

    /** [definition] with the [old] paces replaced by the [new] ones, and those in between with them; the goal's race pace stays. */
    fun repaced(definition: WorkoutDefinition, old: Paces, new: Paces): WorkoutDefinition {
        if ("race pace" in definition.name) return definition
        val map = derived(new).let { to -> derived(old).mapIndexed { i, from -> from to to[i] }.asReversed().toMap() }
        fun step(s: WorkoutStep): WorkoutStep = when (s) {
            is WorkoutStep.Repeat -> s.copy(steps = s.steps.map(::step))
            is WorkoutStep.Single -> when (val t = s.target) {
                is StepTarget.Pace -> s.copy(target = t.copy(secondsPerKm = map[t.secondsPerKm] ?: t.secondsPerKm))
                else -> s
            }
        }
        return definition.copy(steps = definition.steps.map(::step))
    }

    /** The paces a plan's sessions use, the chosen ones first: see [WorkoutLibrary]. */
    private fun derived(p: Paces) = listOf(
        p.easy, p.tempo, p.interval, (p.interval + p.easy) / 2, (p.interval + p.tempo) / 2,
        p.tempo + (p.easy - p.tempo) / 3, p.tempo + (p.easy - p.tempo) / 10, WorkoutLibrary.fastPace(p),
    )

    private val ScheduledWorkoutDto.open: Boolean get() = status == ScheduledWorkoutStatus.PLANNED
    private val ScheduledWorkoutDto.race: Boolean get() = kind == ScheduledWorkoutKind.RACE || role == WorkoutRole.RACE

    private fun AdviceInput.hard(w: ScheduledWorkoutDto): Boolean = w.role == WorkoutRole.THRESHOLD || w.role == WorkoutRole.INTERVALS ||
        w.role == null && !w.race && WorkoutIntensity.isHard(w.definition, maxHr, inputs.paces?.tempoSecondsPerKm)

    private fun AdviceInput.demanding(w: ScheduledWorkoutDto): Boolean = hard(w) || w.role == WorkoutRole.LONG || w.race

    private fun AdviceInput.on(day: LocalDate) = workouts.filter { it.scheduledOn == day && it.status != ScheduledWorkoutStatus.SKIPPED }

    /** The day's only workout, when it is one of the plan's easy runs still to do. */
    private fun AdviceInput.easyOn(day: LocalDate): ScheduledWorkoutDto? =
        on(day).singleOrNull()?.takeIf { it.planId == planId && it.open && it.role == WorkoutRole.EASY }

    /** What was or will be run: not skipped, not missed. */
    private fun AdviceInput.real() = workouts.filter { it.status == ScheduledWorkoutStatus.COMPLETED || it.open && it.scheduledOn >= today }

    /** Whether the week of [day] still has a day off with a run added on it. */
    private fun AdviceInput.keepsRest(day: LocalDate): Boolean {
        val week = monday(day)..monday(day).plus(6, DateTimeUnit.DAY)
        return (real().map { it.scheduledOn }.filter { it in week } + day).distinct().size < 7
    }

    /** Whether [w] fits on [day], the workouts in [gone] being off it. */
    private fun AdviceInput.roomFor(w: ScheduledWorkoutDto, day: LocalDate, gone: List<ScheduledWorkoutDto> = emptyList()): Boolean {
        if (day > planEnd) return false
        val others = real().filter { o -> o.id != w.id && gone.none { it.id == o.id } }
        val before = day.minus(1, DateTimeUnit.DAY)
        val after = day.plus(1, DateTimeUnit.DAY)
        if (others.any { demanding(it) && it.scheduledOn in before..after }) return false
        if (others.any { it.race && it.scheduledOn > day && it.scheduledOn <= day.plus(BEFORE_RACE, DateTimeUnit.DAY) }) return false
        val target = monday(day)
        if (target != monday(w.scheduledOn) && phases[target] in EASING) return false
        if (w.role == WorkoutRole.LONG) {
            val near = day.minus(LONG_APART - 1, DateTimeUnit.DAY)..day.plus(LONG_APART - 1, DateTimeUnit.DAY)
            return others.none { (it.role == WorkoutRole.LONG || it.race) && it.scheduledOn in near }
        }
        val week = target..target.plus(6, DateTimeUnit.DAY)
        return others.count { hard(it) && it.scheduledOn in week } < MAX_HARD
    }
}

/**
 * Days off, and the way back. A few days change nothing after them; from a week on, the first days are easy runs only,
 * and shorter: the longer the break, the longer that lasts. After being sick the first two days are always easy.
 */
object BreakPlanner {
    const val MAX_DAYS = 28

    class Result(val changes: List<PlanChange>, val easyUntil: LocalDate?)

    /** How many easier days follow [days] off. */
    fun easyDays(days: Int, sick: Boolean): Int = when {
        days < 7 -> if (sick) 2 else 0
        days <= 10 -> 2
        days <= 17 -> 10
        else -> 14
    }

    fun plan(from: LocalDate, days: Int, sick: Boolean, planId: String, planEnd: LocalDate, inputs: PlanInputsDto, workouts: List<ScheduledWorkoutDto>): Result {
        val to = from.plus(days - 1, DateTimeUnit.DAY)
        val open = workouts.filter { it.status == ScheduledWorkoutStatus.PLANNED }
        val skipped = open.filter { it.scheduledOn in from..to }.map { PlanChange.Skip(it) }
        val back = easyDays(days, sick)
        if (back == 0 || to >= planEnd) return Result(skipped, null)
        val until = to.plus(back, DateTimeUnit.DAY)
        val eased = open.filter { it.planId == planId && it.scheduledOn > to && it.scheduledOn <= until && it.role != WorkoutRole.RACE }.map { w ->
            if (w.definition.sport == Sport.STRENGTH) return@map PlanChange.Skip(w)
            // Half as long at first after a longer break, then three quarters.
            val share = if (back > 2 && w.scheduledOn <= to.plus(back / 2, DateTimeUnit.DAY)) 0.5 else 0.75
            PlanChange.Ease(w, PlanAdvisor.easyRun(inputs, ((w.estimate.durationSeconds ?: PlanAdvisor.EASY_MAX_SECONDS) * share).roundToInt()))
        }
        return Result(skipped + eased, if (eased.isEmpty()) null else minOf(until, planEnd))
    }
}
