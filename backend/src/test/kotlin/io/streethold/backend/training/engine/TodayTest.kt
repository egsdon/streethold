package io.streethold.backend.training.engine

import io.streethold.contracts.api.plan.TodayDto
import io.streethold.contracts.api.plan.WorkoutRole
import io.streethold.contracts.workout.EstimateContext
import io.streethold.contracts.workout.StepDuration
import io.streethold.contracts.workout.StepIntent
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutEstimator
import io.streethold.contracts.workout.WorkoutStep
import io.streethold.contracts.workout.WorkoutValidation
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class TodayTest {
    private val paces = Paces(330, 275, 255)
    private val library = WorkoutLibrary(paces, null)

    private fun of(d: WorkoutDefinition, role: WorkoutRole?, ask: TodayDto) = Today.of(d, role, paces, ask).also { assertEquals(emptyList(), WorkoutValidation.validate(it.definition)) }
    private fun minutes(d: WorkoutDefinition) = WorkoutEstimator.estimate(d, EstimateContext(emptyMap(), null)).durationSeconds!! / 60.0
    private fun warmup(d: WorkoutDefinition) = ((d.steps.first() as WorkoutStep.Single).duration as StepDuration.Time).seconds / 60

    @Test
    fun `less time keeps the hard part and takes from the ends first`() {
        // 15 min, 5 × 3 min with 2 min between, 10 min: 50 minutes.
        val intervals = library.intervals(15 * 60, 0.5)
        assertEquals("Intervals 5 × 3 min" to 50.0, intervals.name to minutes(intervals))
        val forty = of(intervals, WorkoutRole.INTERVALS, TodayDto(minutes = 40)).definition
        assertEquals("Intervals 5 × 3 min" to 40.0, forty.name to minutes(forty))
        assertEquals(10, warmup(forty))
        val thirty = of(intervals, WorkoutRole.INTERVALS, TodayDto(minutes = 30))
        assertEquals("Intervals 3 × 3 min" to 30.0, thirty.definition.name to minutes(thirty.definition))
        assertEquals(WorkoutRole.INTERVALS, thirty.role)

        val tempo = of(library.threshold(20 * 60, 0.0), WorkoutRole.THRESHOLD, TodayDto(minutes = 30)).definition
        assertEquals("Tempo 15 min" to 30.0, tempo.name to minutes(tempo))
        // Too little time for anything hard with a warm-up before it.
        val short = of(intervals, WorkoutRole.INTERVALS, TodayDto(minutes = 20))
        assertEquals(Triple("Easy run", 20.0, WorkoutRole.EASY), Triple(short.definition.name, minutes(short.definition), short.role))
    }

    @Test
    fun `an easy or long run is as long as there is time, and enough time changes nothing`() {
        val long = library.long(90 * 60, PlanGoal.HALF_MARATHON, 20 * 60)
        val hour = of(long, WorkoutRole.LONG, TodayDto(minutes = 60))
        assertEquals(Triple(long.name, 60.0, WorkoutRole.LONG), Triple(hour.definition.name, minutes(hour.definition), hour.role))
        assertEquals(Triple("Long run", 35.0, WorkoutRole.LONG), of(long, WorkoutRole.LONG, TodayDto(minutes = 35)).let { Triple(it.definition.name, minutes(it.definition), it.role) })
        assertEquals("Easy run" to 25.0, of(library.easy(40 * 60, strides = true), WorkoutRole.EASY, TodayDto(minutes = 25)).definition.let { it.name to minutes(it) })
        assertEquals("Easy run + strides" to 30.0, of(library.easy(40 * 60, strides = true), WorkoutRole.EASY, TodayDto(minutes = 30)).definition.let { it.name to minutes(it) })
        assertEquals(long, of(long, WorkoutRole.LONG, TodayDto(minutes = 90)).definition)
        assertEquals("Walk and run 6 × 4 min" to 30.0, of(library.runWalk(40 * 60), WorkoutRole.EASY, TodayDto(minutes = 30)).definition.let { it.name to minutes(it) })
    }

    @Test
    fun `tired makes a hard run easy and any other shorter`() {
        val hard = of(library.intervals(15 * 60, 0.5), WorkoutRole.INTERVALS, TodayDto(tired = true))
        assertEquals(Triple("Easy run", 45.0, WorkoutRole.EASY), Triple(hard.definition.name, minutes(hard.definition), hard.role))
        assertEquals("Long run" to 60.0, of(library.long(90 * 60, PlanGoal.TEN_K), WorkoutRole.LONG, TodayDto(tired = true)).definition.let { it.name to minutes(it) })
        assertEquals(20.0, minutes(of(library.easy(20 * 60), WorkoutRole.EASY, TodayDto(tired = true)).definition))
        assertEquals(30.0, minutes(of(library.intervals(15 * 60, 0.5), WorkoutRole.INTERVALS, TodayDto(tired = true, minutes = 30)).definition), "both")
    }

    @Test
    fun `on a treadmill a hill is set, not looked for`() {
        val hills = of(library.hills(8 * 60, 0.5), WorkoutRole.INTERVALS, TodayDto(treadmill = true)).definition
        val repeat = hills.steps[1] as WorkoutStep.Repeat
        assertEquals(listOf(Today.INCLINE, Today.FLAT), repeat.steps.map { (it as WorkoutStep.Single).notes })
        val easy = library.easy(40 * 60)
        assertEquals(easy, of(easy, WorkoutRole.EASY, TodayDto(treadmill = true)).definition)
    }

    @Test
    fun `heat makes every pace slower, and only heat`() {
        fun paces(d: WorkoutDefinition) = d.steps.flatMap { if (it is WorkoutStep.Repeat) it.steps else listOf(it) }.mapNotNull { ((it as WorkoutStep.Single).target as? StepTarget.Pace)?.secondsPerKm }
        val tempo = library.threshold(20 * 60, 0.0)
        // 30 °C is 15 above comfortable: 4.5 %.
        assertEquals(listOf(345, 287), paces(of(tempo, WorkoutRole.THRESHOLD, TodayDto(feelsC = 30.0)).definition))
        assertEquals(tempo, of(tempo, WorkoutRole.THRESHOLD, TodayDto(feelsC = 18.0)).definition)
        assertEquals(tempo, of(tempo, WorkoutRole.THRESHOLD, TodayDto()).definition)
    }

    @Test
    fun `a test run is done whole or not at all`() {
        val test = library.test()
        val less = of(test, WorkoutRole.INTERVALS, TodayDto(minutes = 30)).definition
        assertEquals("Test run 12 min" to 30.0, less.name to minutes(less))
        assertTrue(less.steps.any { it is WorkoutStep.Single && it.intent == StepIntent.ACTIVE && it.duration == StepDuration.Time(12 * 60) })
        assertEquals("Easy run", of(test, WorkoutRole.INTERVALS, TodayDto(minutes = 25)).definition.name)
    }
}
