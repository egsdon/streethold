package io.streethold.backend.training.advice

import io.streethold.backend.activity.TimedActivity
import io.streethold.backend.common.ApiException
import io.streethold.backend.common.Uuid7
import io.streethold.backend.health.HealthDays
import io.streethold.backend.sync.lockUserChanges
import io.streethold.backend.training.PlanRepository
import io.streethold.backend.training.PlanRow
import io.streethold.backend.training.PlanService
import io.streethold.backend.training.TrainingSupport
import io.streethold.backend.training.effectiveStatus
import io.streethold.backend.training.engine.PlanGenerator
import io.streethold.backend.training.invalidState
import io.streethold.backend.training.matching.MatchSuggestions
import io.streethold.backend.training.notFound
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.error.FieldError
import io.streethold.contracts.api.plan.AdviceChangeDto
import io.streethold.contracts.api.plan.AdviceDto
import io.streethold.contracts.api.plan.AdviceKind
import io.streethold.contracts.api.plan.AdviceNightDto
import io.streethold.contracts.api.plan.BreakReason
import io.streethold.contracts.api.plan.CreatePlanBreakRequest
import io.streethold.contracts.api.plan.PlanAdviceDto
import io.streethold.contracts.api.plan.PlanBreakDto
import io.streethold.contracts.api.plan.PlanStatus
import io.streethold.contracts.api.plan.ReshapePlanRequest
import io.streethold.contracts.api.plan.ScheduledWorkoutDto
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.TrainingGoal
import io.streethold.contracts.api.plan.WorkoutRole
import io.streethold.contracts.workout.EstimateContext
import io.streethold.contracts.workout.WorkoutEstimator
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** The newer suggestions the app that asks can show. */
data class AppKnows(val reshape: Boolean = false, val weekly: Boolean = false)

/**
 * The plan that adapts: reads the days around today and last night, asks [PlanAdvisor] whether something is worth
 * changing, and changes it only when told to. Also breaks: days off, with an easier start after them.
 */
@Service
class PlanAdviceService(
    private val plans: PlanRepository,
    private val planService: PlanService,
    private val support: TrainingSupport,
    private val suggestions: MatchSuggestions,
    private val health: HealthDays,
    private val repo: PlanAdviceRepository,
    private val jdbc: JdbcClient,
    private val paces: PlanPaces,
) {
    private class Found(val advice: Advice, val dto: AdviceDto)

    @Transactional(readOnly = true)
    fun current(userId: UUID, knows: AppKnows = AppKnows()): PlanAdviceDto {
        val time = support.userTime(userId)
        val plan = activePlan(userId, time.today) ?: return PlanAdviceDto()
        val pause = repo.openBreaks(userId, plan.id, time.today).firstOrNull()?.dto
        val change = repo.openChange(userId, plan.id)?.takeIf { it.on >= time.today.minus(CHANGE_SHOWN_DAYS, DateTimeUnit.DAY) }
        return PlanAdviceDto(find(plan, time, knows)?.dto, pause, change)
    }

    /** What a run changed is seen now: it stays, or the paces from before it come back. */
    @Transactional
    fun answerChange(userId: UUID, id: String, keep: Boolean, knows: AppKnows = AppKnows()): PlanAdviceDto {
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val plan = activePlan(userId, time.today) ?: throw notFound("Change")
        val change = repo.openChange(userId, plan.id)?.takeIf { it.id == id } ?: throw if (repo.hasChange(userId, id)) invalidState("Out of date", "This was answered already.") else notFound("Change")
        if (!keep) paces.change(plan, change.pacesBefore.toPaces(), time.today, time)
        repo.answerChange(UUID.fromString(id), time.now)
        return current(userId, knows)
    }

    @Transactional
    fun accept(userId: UUID, id: String, knows: AppKnows = AppKnows()): PlanAdviceDto {
        val (plan, time, found) = answering(userId, id, knows)
        val advice = found.advice
        when {
            advice.reshape != null -> planService.reshape(userId, plan.id, ReshapePlanRequest(wishes = advice.reshape.wishes), advice.reshape.share)
            advice.paces != null -> {
                paces.change(plan, advice.paces, time.today, time)
                repo.openChange(userId, plan.id)?.let { repo.answerChange(UUID.fromString(it.id), time.now) }
            }
            else -> apply(plan, advice.changes, time)
        }
        repo.saveAnswer(userId, advice.subject, time.today)
        return current(userId, knows)
    }

    @Transactional
    fun decline(userId: UUID, id: String, knows: AppKnows = AppKnows()): PlanAdviceDto {
        val (_, time, found) = answering(userId, id, knows)
        repo.saveAnswer(userId, found.advice.subject, time.today)
        return current(userId, knows)
    }

    @Transactional
    fun startBreak(userId: UUID, req: CreatePlanBreakRequest): PlanBreakDto {
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val plan = activePlan(userId, time.today) ?: throw invalidState("No active plan", "A break is from a plan that is active.")
        val errors = mutableListOf<FieldError>()
        if (req.from < time.today) errors += FieldError("from", "IN_PAST", "Start the break today or later")
        if (req.to < req.from) errors += FieldError("to", "BEFORE_FROM", "End it on or after its first day")
        else if (req.from.daysUntil(req.to) >= BreakPlanner.MAX_DAYS) errors += FieldError("to", "TOO_FAR", "Take at most ${BreakPlanner.MAX_DAYS} days")
        if (req.from < plan.startDate) errors += FieldError("from", "OUTSIDE_PLAN", "The plan starts on ${plan.startDate}")
        if (req.to > plan.endDate) errors += FieldError("to", "OUTSIDE_PLAN", "The plan ends on ${plan.endDate}")
        if (plan.raceDate != null && plan.raceDate in req.from..req.to) errors += FieldError("to", "RACE_DAY", "The race is on ${plan.raceDate}")
        if (errors.isNotEmpty()) throw ApiException.validation(errors)
        if (repo.openBreaks(userId, plan.id, time.today).isNotEmpty()) throw invalidState("Already on a break", "End the break you have first.")
        return saveBreak(plan, req.reason, req.from, req.to, time)
    }

    /**
     * Back early, or not going after all: what the break changed and nobody changed since is as it was, from today on.
     * Days already off still count for the easier start after them.
     */
    @Transactional
    fun endBreak(userId: UUID, id: UUID) {
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val stored = repo.findOpen(userId, id)?.takeIf { it.dto.to >= time.today } ?: throw notFound("Break")
        for (c in stored.changes) {
            val before = c.workout
            if (before.scheduledOn < time.today) continue
            val workoutId = UUID.fromString(before.id)
            val now = plans.findWorkout(userId, workoutId, forUpdate = true)?.takeIf { it.version == c.versionAfter } ?: continue
            if (now.status == ScheduledWorkoutStatus.SKIPPED) {
                plans.setWorkoutStatus(userId, workoutId, ScheduledWorkoutStatus.PLANNED, time.now)
            } else {
                plans.updateWorkout(userId, workoutId, now.version, before.scheduledOn, before.definition, before.estimate, time.now, before.role)
            }
        }
        repo.endBreak(id, time.now)
        val plan = activePlan(userId, time.today)?.takeIf { it.id == stored.planId } ?: return
        val lastOff = time.today.minus(1, DateTimeUnit.DAY)
        if (stored.dto.from <= lastOff) saveBreak(plan, stored.dto.reason, stored.dto.from, lastOff, time)
    }

    private fun saveBreak(plan: PlanRow, reason: BreakReason, from: LocalDate, to: LocalDate, time: TrainingSupport.UserTime): PlanBreakDto {
        val result = BreakPlanner.plan(
            from, from.daysUntil(to) + 1, reason == BreakReason.SICK, plan.id.toString(), plan.endDate, plan.inputs,
            plans.workoutsBetween(plan.userId, maxOf(from, time.today), plan.endDate),
        )
        val dto = PlanBreakDto(Uuid7.next().toString(), reason, from, to, result.easyUntil)
        apply(plan, result.changes, time)
        val before = result.changes.map { c -> BeforeBreak(c.workout, plans.findWorkout(plan.userId, UUID.fromString(c.workout.id))!!.version) }
        repo.insertBreak(plan.userId, plan.id, dto, before, time.now)
        return dto
    }

    private data class Answering(val plan: PlanRow, val time: TrainingSupport.UserTime, val found: Found)

    private fun answering(userId: UUID, id: String, knows: AppKnows): Answering {
        // Two answers at once: the second finds the calendar as the first left it.
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val plan = activePlan(userId, time.today)
        val found = plan?.let { find(it, time, knows) }?.takeIf { it.dto.id == id }
            ?: throw invalidState("Out of date", "The plan changed since. Look at it again.")
        return Answering(plan, time, found)
    }

    private fun activePlan(userId: UUID, today: LocalDate): PlanRow? = plans.currentPlan(userId)?.takeIf { effectiveStatus(it, today) == PlanStatus.ACTIVE }

    private fun find(plan: PlanRow, time: TrainingSupport.UserTime, knows: AppKnows): Found? {
        val today = time.today
        if (repo.openBreaks(plan.userId, plan.id, today).any { it.dto.from <= today }) return null
        val from = today.minus(LOOK_BACK_DAYS, DateTimeUnit.DAY)
        val to = today.plus(LOOK_AHEAD_DAYS, DateTimeUnit.DAY)
        val activities = support.activitiesByDay(plan.userId, time.zone, from.minus(1, DateTimeUnit.DAY), today)
        val workouts = suggestions.apply(plan.userId, today, plans.workoutsBetween(plan.userId, from, to), activities).filter { it.definition.sport != Sport.STRENGTH }
        val night = health.days(plan.userId, today.toJavaLocalDate(), today.toJavaLocalDate()).firstOrNull()
            ?.let { Night(it.sleepSeconds, it.sleepScore, it.hrvNight, it.hrvBalancedLow) }
        val sessions = workouts.filter {
            it.planId == plan.id.toString() && it.status == ScheduledWorkoutStatus.COMPLETED && (it.role == WorkoutRole.THRESHOLD || it.role == WorkoutRole.INTERVALS)
        }.mapNotNull { w ->
            plans.findComparison(plan.userId, UUID.fromString(w.id))?.let { PlanAdvisor.session(w.scheduledOn, it.compliance.steps, plan.inputs, time.profile.maxHr) }
        }
        val anew = if (knows.reshape && repo.openBreaks(plan.userId, plan.id, today).isEmpty()) planService.reshapeFrom(plan, time) else null
        val input = AdviceInput(
            today = today,
            planId = plan.id.toString(),
            planEnd = plan.endDate,
            inputs = plan.inputs,
            workouts = workouts,
            phases = plans.weeksOf(plan.id).associate { it.startsOn to it.phase },
            night = night,
            ranToday = activities[today].orEmpty().any { it.summary.sport == Sport.RUNNING },
            sessions = sessions,
            answered = repo.answers(plan.userId),
            maxHr = time.profile.maxHr,
            lately = if (anew == null) emptyList() else lately(plan, today, workouts, activities),
            felt = workouts.filter { it.planId == plan.id.toString() && it.role in DEMANDING }.mapNotNull { w -> w.feeling?.let { FeltRun(w.scheduledOn, it) } },
            from = anew,
            week = if (knows.weekly) week(plan, today, workouts, activities) else null,
        )
        val advice = PlanAdvisor.advise(input) ?: return null
        val context = context(plan, time)
        return Found(
            advice,
            AdviceDto(
                id = id(advice),
                kind = advice.kind,
                changes = advice.changes.map { c ->
                    when (c) {
                        is PlanChange.Move -> AdviceChangeDto(c.workout, to = c.to)
                        is PlanChange.Ease -> AdviceChangeDto(c.workout, definition = c.definition, estimate = WorkoutEstimator.estimate(c.definition, context), role = WorkoutRole.EASY)
                        is PlanChange.Skip -> AdviceChangeDto(c.workout, skipped = true)
                        is PlanChange.Become -> AdviceChangeDto(c.workout, definition = c.definition, estimate = WorkoutEstimator.estimate(c.definition, context))
                    }
                },
                night = night?.takeIf { advice.kind == AdviceKind.EASE_TODAY }?.let { AdviceNightDto(it.sleepSeconds, it.sleepScore, it.hrv, it.hrvLow, it.lowHrv) },
                pacesNow = plan.inputs.paces.takeIf { advice.paces != null },
                pacesNew = advice.paces?.toDto(),
                plannedSeconds = advice.planned,
                ranSeconds = advice.ran,
                from = anew.takeIf { advice.reshape != null },
                sign = advice.sign,
            ),
        )
    }

    /** The last two whole weeks, when both were in the plan as it is now and none of their days was off. */
    private fun lately(plan: PlanRow, today: LocalDate, workouts: List<ScheduledWorkoutDto>, activities: Map<LocalDate, List<TimedActivity>>): List<PlannedAndRun> {
        val monday = PlanGenerator.monday(today)
        val first = monday.minus(PlanAdvisor.FIT_WEEKS * 7, DateTimeUnit.DAY)
        if (!whole(plan, first, monday)) return emptyList()
        return (0 until PlanAdvisor.FIT_WEEKS).map { w ->
            val week = weekFrom(first.plus(w * 7, DateTimeUnit.DAY))
            PlannedAndRun(planned(plan, workouts, week), activities.runs(week).sum())
        }
    }

    /** The week to look at today, when it was whole; a first 5 km has its own steps and no look. */
    private fun week(plan: PlanRow, today: LocalDate, workouts: List<ScheduledWorkoutDto>, activities: Map<LocalDate, List<TimedActivity>>): WeekRun? {
        val monday = PlanAdvisor.weekToLookAt(today) ?: return null
        if (plan.goal == TrainingGoal.FIRST_FIVE_K || !whole(plan, monday, monday.plus(7, DateTimeUnit.DAY))) return null
        val days = weekFrom(monday)
        val lately = (0..3).map { activities.runs(weekFrom(monday.minus(it * 7, DateTimeUnit.DAY))) }
        return WeekRun(
            monday, planned(plan, workouts, days), lately.first().sum(), lately.maxOf { it.sum() }, lately.flatten().maxOrNull() ?: 0,
            health.days(plan.userId, days.start.toJavaLocalDate(), days.endInclusive.toJavaLocalDate()).count { Night(it.sleepSeconds, it.sleepScore, it.hrvNight, it.hrvBalancedLow).rough },
        )
    }

    /** Whether the days from [first] to before [end] were in the plan as it is now, and none of them off. */
    private fun whole(plan: PlanRow, first: LocalDate, end: LocalDate): Boolean =
        first >= plan.startDate && plan.inputs.reshapedFrom.let { it == null || first >= it } &&
            repo.allBreaks(plan.userId).none { it.from < end && (it.easyUntil ?: it.to) >= first }

    private fun weekFrom(monday: LocalDate) = monday..monday.plus(6, DateTimeUnit.DAY)

    private fun planned(plan: PlanRow, workouts: List<ScheduledWorkoutDto>, week: ClosedRange<LocalDate>) =
        workouts.filter { it.planId == plan.id.toString() && it.scheduledOn in week }.sumOf { it.estimate.durationSeconds ?: 0 }

    /** How long each run was, in seconds. */
    private fun Map<LocalDate, List<TimedActivity>>.runs(week: ClosedRange<LocalDate>): List<Int> =
        filterKeys { it in week }.values.flatten().filter { it.summary.sport == Sport.RUNNING }.map { (it.timerS ?: it.summary.elapsedS ?: 0.0).roundToInt() }

    /** The subject and everything that would change, with the versions it was worked out from. */
    private fun id(a: Advice): String = (listOf(a.kind.name, a.subject) + a.changes.map { c ->
        val what = when (c) {
            is PlanChange.Move -> "to ${c.to}"
            is PlanChange.Ease -> "easy"
            is PlanChange.Skip -> "skip"
            is PlanChange.Become -> "as ${c.definition.name} ${c.definition.steps.hashCode()}"
        }
        "${c.workout.id} v${c.workout.version} $what"
    } + listOfNotNull(a.paces?.let { "${it.tempo}/${it.interval}" }, a.reshape?.toString())).joinToString("|")
        .let { UUID.nameUUIDFromBytes(it.toByteArray()).toString() }

    private fun context(plan: PlanRow, time: TrainingSupport.UserTime) = EstimateContext(plan.inputs.zonePacesSecondsPerKm, time.profile.maxHr)

    private fun apply(plan: PlanRow, changes: List<PlanChange>, time: TrainingSupport.UserTime) = changes.forEach { c ->
        val w = c.workout
        val id = UUID.fromString(w.id)
        when (c) {
            is PlanChange.Move -> check(plans.updateWorkout(plan.userId, id, w.version, c.to, w.definition, w.estimate, time.now)) { "changed under the lock" }
            is PlanChange.Ease -> check(
                plans.updateWorkout(plan.userId, id, w.version, w.scheduledOn, c.definition, WorkoutEstimator.estimate(c.definition, context(plan, time)), time.now, WorkoutRole.EASY),
            ) { "changed under the lock" }
            is PlanChange.Skip -> plans.setWorkoutStatus(plan.userId, id, ScheduledWorkoutStatus.SKIPPED, time.now)
            is PlanChange.Become -> check(
                plans.updateWorkout(plan.userId, id, w.version, w.scheduledOn, c.definition, WorkoutEstimator.estimate(c.definition, context(plan, time)), time.now),
            ) { "changed under the lock" }
        }
    }

    companion object {
        const val LOOK_BACK_DAYS = 28
        const val LOOK_AHEAD_DAYS = 14

        /** After that nobody wonders any more. */
        const val CHANGE_SHOWN_DAYS = 14

        /** The runs worth asking about: how an easy one felt says little about the plan. */
        val DEMANDING = setOf(WorkoutRole.LONG, WorkoutRole.THRESHOLD, WorkoutRole.INTERVALS)
    }
}
