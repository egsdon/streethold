package io.streethold.backend.training.engine

import io.streethold.contracts.api.plan.PlanLengthDto
import io.streethold.contracts.api.plan.PlanLengthReason
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutStep
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlanLengthTest {
    private val hour = 3600
    private val fiveK2205 = RunningFitness.fromPerformance(5000.0, 1325.0)

    private fun half(target: Int?, now: RunningFitness? = fiveK2205, weekly: Int = 4 * hour, longest: Int = 90 * 60) =
        PlanLength.of(PlanGoal.HALF_MARATHON, target, now, weekly, longest)

    @Test
    fun `a target far from today's running takes most of a year, a near one the usual weeks`() {
        val hard = half(5400)
        assertEquals(PlanLengthReason.TARGET, hard.reason)
        assertTrue(hard.weeks in 32..38, "1:30 from a 22:05 5K: ${hard.weeks} weeks")
        assertEquals(PlanLengthDto(12, PlanLengthReason.USUAL), half(6300), "1:45 is within reach")
        assertEquals(PlanLengthDto(51, PlanLengthReason.TOO_FAR), half(4500))
        assertTrue(half(5700).weeks < hard.weeks)
    }

    @Test
    fun `little running needs longer whatever the target`() {
        val little = half(null, weekly = 0, longest = 0)
        assertEquals(PlanLengthReason.VOLUME, little.reason)
        assertTrue(little.weeks in 16..24, "${little.weeks}")
        assertEquals(PlanLengthDto(12, PlanLengthReason.USUAL), half(null))
        assertEquals(16, PlanLength.of(PlanGoal.MARATHON, null, null, 6 * hour, 3 * hour).weeks)
    }

    @Test
    fun `without a run to judge by it says so`() {
        assertEquals(PlanLengthDto(12, PlanLengthReason.UNKNOWN_LEVEL), half(5400, now = null))
    }

    @Test
    fun `a target more than a year away isn't trained at its pace`() {
        fun five(target: Int?, now: RunningFitness? = fiveK2205, paces: Paces? = null) = PlanLength.inReach(PlanGoal.FIVE_K, target, now, paces)
        assertTrue(five(null) && five(1200), "20:00 from 22:05")
        assertFalse(five(13 * 60), "13:00 from 22:05")
        assertFalse(five(13 * 60, now = null), "nobody that fast has no run to show it")
        assertTrue(five(1200, now = null))
        assertTrue(five(13 * 60 + 30, paces = Paces(easy = 230, tempo = 175, interval = 160)), "their own paces count too")

        val inputs = PlanInputs(
            goal = PlanGoal.FIVE_K, startDate = LocalDate(2027, 1, 4), raceDate = LocalDate(2027, 4, 11), currentWeeklySeconds = 4 * hour,
            longestRecentRunSeconds = 75 * 60, runDaysPerWeek = 5, targetTimeSeconds = 13 * 60, paces = Paces(easy = 330, tempo = 275, interval = 255),
        )
        fun fastest(steps: List<WorkoutStep>): Int = steps.minOf { s ->
            if (s is WorkoutStep.Repeat) fastest(s.steps) else ((s as WorkoutStep.Single).target as? StepTarget.Pace)?.secondsPerKm ?: 999
        }
        fun fastest(plan: GeneratedPlan) = plan.days.mapNotNull { it.workout }.minOf { fastest(it.steps) }
        assertEquals(156, fastest(PlanGenerator.generate(inputs)))
        val far = PlanGenerator.generate(inputs.copy(targetInReach = false))
        assertTrue(fastest(far) >= 245, "nothing much faster than their intervals: ${fastest(far)}")
        assertTrue(far.warnings.any { it.code == "TARGET_FAR" })
    }

    @Test
    fun `the longest answer still makes a plan, with its last part as long as ever`() {
        val start = LocalDate(2026, 12, 23)
        val inputs = PlanInputs(
            goal = PlanGoal.HALF_MARATHON, startDate = start, raceDate = PlanGenerator.monday(start).plus(52 * 7 - 1, DateTimeUnit.DAY),
            currentWeeklySeconds = 3 * hour, longestRecentRunSeconds = 75 * 60, runDaysPerWeek = 4, targetTimeSeconds = 5400,
        )
        assertEquals(emptyList(), PlanGenerator.validate(inputs))
        val plan = PlanGenerator.generate(inputs)
        assertEquals(52, plan.weeks.size)
        val phases = PlanGenerator.phases(PlanGoal.HALF_MARATHON, 52)
        assertEquals(WeekPhase.BASE, phases[35 - 1].takeIf { it != WeekPhase.RECOVERY } ?: phases[35])
        assertTrue(phases.count { it == WeekPhase.PEAK } <= PlanGenerator.MAX_PEAK_WEEKS)
    }
}
