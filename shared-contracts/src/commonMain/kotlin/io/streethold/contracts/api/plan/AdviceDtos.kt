package io.streethold.contracts.api.plan

import io.streethold.contracts.workout.WorkoutDefinition
import io.streethold.contracts.workout.WorkoutEstimate
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
enum class AdviceKind {
    /** A rough night before a hard day: today gets easier. */
    EASE_TODAY,

    /** A hard session or long run that wasn't done, moved to a day with room for it. */
    MISSED_RUN,

    /** The same, without a day that has room: it is let go. */
    DROP_MISSED,

    /** The last hard sessions were faster than asked, at a normal heart rate. */
    FASTER_PACES,

    /** The last hard sessions were slower than asked. */
    SLOWER_PACES,

    /** Much less was run than planned: the rest is built anew from what was. Only for apps that ask with `reshape=true`, like the two below. */
    FIT_TO_RUNS,

    /** The last harder runs felt too hard: the rest is built anew, a step easier. */
    EASIER_PLAN,

    /** The last runs felt easy: the rest is built anew, a step harder. */
    HARDER_PLAN,

    /** The look at a whole week: the next one gets a little more. Only for apps that ask with `weekly=true`, like the two below. */
    WEEK_UP,

    /** The next week stays as planned, but for a harder run that comes again. */
    WEEK_KEEP,

    /** The next week gets a little less. */
    WEEK_DOWN,
}

/** What spoke against more in a week. */
@Serializable
enum class WeekSign {
    /** Well under what was planned. */
    RAN_LESS,
    FELT_HARD,

    /** A harder run that wasn't done. */
    MISSED_HARD,

    /** A harder run slower than asked, hills and heat taken out. */
    SLOWER,

    /** Three nights or more with very little sleep, or with HRV below the usual range. */
    ROUGH_NIGHTS,
}

/** One workout after the change: on another day ([to]), as something else ([definition]), or [skipped]. */
@Serializable
data class AdviceChangeDto(
    /** The workout as it is now. */
    val workout: ScheduledWorkoutDto,
    val to: LocalDate? = null,
    val definition: WorkoutDefinition? = null,
    /** Of [definition]: calculated from it, an estimate. */
    val estimate: WorkoutEstimate? = null,
    val skipped: Boolean = false,
    /** What it is for from now on, when that changes too. */
    val role: WorkoutRole? = null,
)

/** The night behind an [AdviceKind.EASE_TODAY], as Garmin measured it. */
@Serializable
data class AdviceNightDto(
    val sleepSeconds: Int? = null,
    val sleepScore: Int? = null,
    val hrv: Int? = null,
    /** The low end of your own usual HRV, as Garmin has it. */
    val hrvLow: Int? = null,
    /** Whether HRV was below it; otherwise the sleep was short. */
    val lowHrv: Boolean,
)

/**
 * A change to the plan worth making, worked out from fixed rules and measured values only. Nothing changes until it is
 * accepted.
 */
@Serializable
data class AdviceDto(
    /** Names this change exactly: accepting it after something else changed is refused. */
    val id: String,
    val kind: AdviceKind,
    /** The workouts that change. Empty for new paces, which change every hard session still to come. */
    val changes: List<AdviceChangeDto> = emptyList(),
    val night: AdviceNightDto? = null,
    val pacesNow: PlanPacesDto? = null,
    val pacesNew: PlanPacesDto? = null,
    /** [AdviceKind.FIT_TO_RUNS]: what the last two weeks had planned, and what was run in them; for the look at a week, that week. */
    val plannedSeconds: Int? = null,
    val ranSeconds: Int? = null,
    /** The Monday a plan built anew starts from. */
    val from: LocalDate? = null,
    /** For the look at a week: the one thing that weighed most against it; null after a good one. */
    val sign: WeekSign? = null,
)

@Serializable
enum class BreakReason { SICK, AWAY }

/** Days without running, and an easier start after them. Both ends included. */
@Serializable
data class PlanBreakDto(
    val id: String,
    val reason: BreakReason,
    val from: LocalDate,
    val to: LocalDate,
    /** The last day of the easier start after it; null when the plan goes straight on. */
    val easyUntil: LocalDate? = null,
)

/** `POST /plan-breaks`. */
@Serializable
data class CreatePlanBreakRequest(val reason: BreakReason, val from: LocalDate, val to: LocalDate)

/**
 * What a fast run outdoors, planned or not, changed about the plan by itself: tempo and intervals are faster from the
 * next day on. Shown until it is answered with a [PlanChangeAnswerRequest].
 */
@Serializable
data class PlanChangeDto(
    val id: String,
    val activityId: String,
    /** The day it changed. */
    val on: LocalDate,
    /** The stretch of the run that showed it, as it was run. */
    val meters: Int,
    val seconds: Int,
    val pacesBefore: PlanPacesDto,
    val pacesNow: PlanPacesDto,
)

/** `POST /plan-changes/{id}`: keep the new paces, or have the old ones back. */
@Serializable
data class PlanChangeAnswerRequest(val keep: Boolean)

/** `GET /plan-advice`: at most one suggestion at a time, and none during a break. */
@Serializable
data class PlanAdviceDto(
    val advice: AdviceDto? = null,
    /** The break you are on, or the next one. */
    val currentBreak: PlanBreakDto? = null,
    /** What a run changed lately, until it is answered. */
    val change: PlanChangeDto? = null,
)

/** `POST /plan-advice/accept` and `/plan-advice/decline`. */
@Serializable
data class AdviceAnswerRequest(val id: String)
