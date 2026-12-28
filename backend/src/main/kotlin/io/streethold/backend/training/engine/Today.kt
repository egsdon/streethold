package io.streethold.backend.training.engine

import io.streethold.contracts.api.plan.TodayDto
import io.streethold.contracts.api.plan.WorkoutRole
import io.streethold.contracts.workout.Heat
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutStep
import kotlin.math.roundToInt

/**
 * Today's run when today is different, from the one that was planned:
 *
 * - **Tired:** a hard run becomes an easy one, any other gets [TIRED_SHARE] of its time.
 * - **Less time:** the hard part stays as long as it can ([Resize.within]); too little time for it makes the run easy.
 * - **A treadmill:** hills are set as an incline.
 * - **A hot day:** every pace is as much slower as heat makes runners ([Heat]).
 */
object Today {
    /** The least and most minutes worth asking for. */
    val MINUTES = 15..240
    const val TIRED_SHARE = 0.7
    const val EASY_MOST = 45 * 60
    const val EASY_LEAST = 20 * 60

    const val INCLINE = "Set the treadmill to 6% uphill"
    const val FLAT = "Flat again, jog easily"

    class Remade(val definition: WorkoutDefinition, val role: WorkoutRole?)

    fun of(planned: WorkoutDefinition, role: WorkoutRole?, paces: Paces?, today: TodayDto): Remade {
        val library = WorkoutLibrary(paces, null)
        var d = planned
        var now = role
        val hard = role == WorkoutRole.THRESHOLD || role == WorkoutRole.INTERVALS || role == null && planned.steps.any { it is WorkoutStep.Repeat }
        fun easy(seconds: Int) {
            d = if (now == WorkoutRole.LONG) library.long(seconds, PlanGoal.GENERAL_FITNESS) else library.easy(seconds)
            if (hard && role != null) now = WorkoutRole.EASY
        }
        if (today.tired) {
            val seconds = Resize.seconds(d.steps)
            if (hard || seconds == null) {
                easy(minOf(EASY_MOST, seconds ?: EASY_MOST))
            } else {
                val less = ((seconds * TIRED_SHARE / 300).toInt() * 300).coerceIn(minOf(EASY_LEAST, seconds), seconds)
                Resize.within(d, less)?.let { d = it } ?: easy(less)
            }
        }
        today.minutes?.let { m -> Resize.within(d, m * 60)?.let { d = it } ?: easy(m * 60) }
        if (today.treadmill && d.name.startsWith("Hills ")) d = d.copy(steps = d.steps.map(::inclined))
        today.feelsC?.takeIf { it >= Heat.HOT_C }?.let { feels -> d = d.copy(steps = d.steps.map { cooler(it, 1 + Heat.slower(feels)) }) }
        return Remade(d, now)
    }

    private fun inclined(step: WorkoutStep): WorkoutStep = when (step) {
        is WorkoutStep.Repeat -> step.copy(steps = step.steps.map(::inclined))
        is WorkoutStep.Single -> when {
            step.notes?.startsWith("Uphill") == true -> step.copy(notes = INCLINE)
            step.notes == "Jog back down" -> step.copy(notes = FLAT)
            else -> step
        }
    }

    private fun cooler(step: WorkoutStep, by: Double): WorkoutStep = when (step) {
        is WorkoutStep.Repeat -> step.copy(steps = step.steps.map { cooler(it, by) })
        is WorkoutStep.Single -> when (val t = step.target) {
            is StepTarget.Pace -> step.copy(target = t.copy(secondsPerKm = (t.secondsPerKm * by).roundToInt()))
            else -> step
        }
    }
}
