package io.streethold.backend.training.engine

import io.streethold.contracts.workout.StepDuration
import io.streethold.contracts.workout.StepIntent
import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutStep
import io.streethold.contracts.workout.WorkoutText
import kotlin.math.max

/** The same workout with less or more time for it. Only for workouts whose every step is timed, as all of a plan's are. */
object Resize {
    /** The shortest warm-up and cool-down left before a hard run. */
    const val SHORT_WARMUP = 10 * 60
    const val SHORT_COOLDOWN = 5 * 60
    const val SHORTEST_TEMPO = 5 * 60

    /** Less easy running than this before the fast end of a long run or before strides, and those go. */
    const val EASY_BEFORE = 20 * 60

    /** How long it takes; null when a step ends on anything but time. */
    fun seconds(steps: List<WorkoutStep>): Int? = steps.sumOf { s ->
        when (s) {
            is WorkoutStep.Repeat -> s.count * (seconds(s.steps) ?: return null)
            is WorkoutStep.Single -> (s.duration as? StepDuration.Time)?.seconds ?: return null
        }
    }

    /**
     * [d] within [limit] seconds, its hard part kept as long as possible: the cool-down and the warm-up give way
     * first, then the last repeats or the end of a tempo run. An easy or long run is simply shorter. Null when what
     * makes the workout what it is doesn't fit.
     */
    fun within(d: WorkoutDefinition, limit: Int): WorkoutDefinition? {
        val total = seconds(d.steps) ?: return null
        if (total <= limit) return d
        val first = d.steps.first()
        if (first is WorkoutStep.Single && first.intent == StepIntent.ACTIVE) {
            val rest = seconds(d.steps.drop(1))!!
            val left = limit - rest
            return when {
                rest == 0 -> d.copy(name = retimed(d.name, limit), steps = listOf(first.lasting(limit)))
                left >= EASY_BEFORE -> d.copy(steps = listOf(first.lasting(left)) + d.steps.drop(1))
                else -> null
            }
        }
        var over = total - limit
        fun shorter(s: WorkoutStep, least: Int): WorkoutStep {
            val now = ((s as WorkoutStep.Single).duration as StepDuration.Time).seconds
            val cut = minOf(over, max(0, now - least))
            over -= cut
            return s.lasting(now - cut)
        }
        val steps = d.steps.toMutableList()
        steps.indices.filter { steps[it].intent == StepIntent.COOLDOWN }.forEach { steps[it] = shorter(steps[it], SHORT_COOLDOWN) }
        steps.indices.filter { steps[it].intent == StepIntent.WARMUP }.forEach { steps[it] = shorter(steps[it], SHORT_WARMUP) }
        if (over == 0) return d.copy(steps = steps)
        val main = steps.indexOfFirst { it is WorkoutStep.Repeat || it.intent == StepIntent.ACTIVE }.takeIf { it >= 0 } ?: return null
        return when (val s = steps[main]) {
            is WorkoutStep.Repeat -> {
                val one = seconds(s.steps)!!
                val gone = (over + one - 1) / one
                if (s.count - gone < 2) return null
                steps[main] = s.copy(count = s.count - gone)
                d.copy(name = recounted(d.name, gone), steps = steps)
            }
            is WorkoutStep.Single -> {
                val left = ((s.duration as StepDuration.Time).seconds - over) / 60 * 60
                if (left < SHORTEST_TEMPO || d.name.startsWith(TEST)) return null
                steps[main] = s.lasting(left)
                d.copy(name = retimed(d.name, left), steps = steps)
            }
        }
    }

    /** An easy or long run [by] seconds longer; null for any other workout. */
    fun longer(d: WorkoutDefinition, by: Int): WorkoutDefinition? {
        val first = d.steps.first() as? WorkoutStep.Single ?: return null
        val now = (first.duration as? StepDuration.Time)?.seconds?.takeIf { first.intent == StepIntent.ACTIVE } ?: return null
        return d.copy(steps = listOf(first.lasting(now + by)) + d.steps.drop(1))
    }

    const val TEST = "Test run"
    private val WorkoutStep.intent: StepIntent? get() = (this as? WorkoutStep.Single)?.intent
    private fun WorkoutStep.lasting(seconds: Int) = (this as WorkoutStep.Single).copy(duration = StepDuration.Time(seconds))

    /** "Tempo 20 min", "Run 25 min": the names that say how long. */
    private fun retimed(name: String, seconds: Int) = Regex("^(Tempo|Run) \\d.*").find(name)?.let { "${it.groupValues[1]} ${WorkoutText.time(seconds)}" } ?: name

    /** "Intervals 5 × 3 min" with fewer of them. */
    private fun recounted(name: String, gone: Int): String {
        val count = Regex("\\d+(?= × )").find(name) ?: return name
        return name.replaceRange(count.range, "${count.value.toInt() - gone}")
    }
}
