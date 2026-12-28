package io.streethold.backend.training.advice

import io.streethold.backend.activity.ActivityDeleted
import io.streethold.backend.activity.ActivityImported
import io.streethold.backend.common.Uuid7
import io.streethold.backend.push.PushService
import io.streethold.backend.sync.lockUserChanges
import io.streethold.backend.training.PlanRepository
import io.streethold.backend.training.PlanRow
import io.streethold.backend.training.RunLevels
import io.streethold.backend.training.RunningNow
import io.streethold.backend.training.TrainingSupport
import io.streethold.backend.training.effectiveStatus
import io.streethold.backend.training.engine.PaceRaise
import io.streethold.backend.training.engine.Paces
import io.streethold.backend.training.engine.RunningFitness
import io.streethold.contracts.api.plan.PlanChangeDto
import io.streethold.contracts.api.plan.PlanPacesDto
import io.streethold.contracts.api.plan.PlanStatus
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.TrainingGoal
import io.streethold.contracts.workout.EstimateContext
import io.streethold.contracts.workout.WorkoutEstimator
import java.time.Clock
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.days
import kotlin.time.toKotlinInstant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

fun PlanPacesDto.toPaces() = Paces(easySecondsPerKm, tempoSecondsPerKm, intervalSecondsPerKm)
fun Paces.toDto() = PlanPacesDto(easy, tempo, interval)

/** Other paces for a plan under way. */
@Component
class PlanPaces(private val plans: PlanRepository) {
    /** Every session from [from] on aims at the [new] paces, and so does the plan. The race and its pace stay the runner's. */
    fun change(plan: PlanRow, new: Paces, from: LocalDate, time: TrainingSupport.UserTime) {
        val old = PlanAdvisor.pacesOf(plan.inputs)!!
        val inputs = plan.inputs.copy(paces = new.toDto(), zonePacesSecondsPerKm = new.zonePaces())
        plans.updateInputs(plan, inputs, time.now)
        val context = EstimateContext(inputs.zonePacesSecondsPerKm, time.profile.maxHr)
        plans.workoutsOfPlan(plan.id)
            .filter { it.status == ScheduledWorkoutStatus.PLANNED && it.scheduledOn >= from && it.kind != ScheduledWorkoutKind.RACE }
            .forEach { w ->
                val definition = PlanAdvisor.repaced(w.definition, old, new)
                if (definition != w.definition) {
                    plans.updateWorkout(plan.userId, UUID.fromString(w.id), w.version, w.scheduledOn, definition, WorkoutEstimator.estimate(definition, context), time.now)
                }
            }
    }
}

/**
 * A plan under way follows its runner: when a run outdoors, planned or not, shows a better level than the plan's paces,
 * they get faster by themselves ([PaceRaise]). Nothing gets slower this way: a slow run says nothing about the runner.
 * The runner sees what changed and can have the old paces back; a run is only ever looked at once.
 */
@Service
class PlanKeeper(
    private val plans: PlanRepository,
    private val support: TrainingSupport,
    private val levels: RunLevels,
    private val runningNow: RunningNow,
    private val advice: PlanAdviceRepository,
    private val paces: PlanPaces,
    private val jdbc: JdbcClient,
) {
    /** Looks at the runs that came since the last look, and at [run]. True when the plan changed. */
    @Transactional
    fun follow(userId: UUID, run: UUID? = null): Boolean {
        if (active(userId, support.userTime(userId)) == null) return false
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val plan = active(userId, time) ?: return false
        val best = levels.best(userId, runningNow.since(time), plans.runsSeenAt(plan.id), run)
        plans.setRunsSeen(plan.id, time.now)
        val (shown, level) = best ?: return false
        // A plan by heart rate follows on its own; a first 5 km and someone who hurts are not to be hurried.
        val now = plan.inputs.paces?.toPaces() ?: return false
        if (plan.goal == TrainingGoal.FIRST_FIVE_K || plan.inputs.wishes.hurts) return false
        if (advice.openBreaks(userId, plan.id, time.today).any { it.dto.from <= time.today }) return false
        val new = PaceRaise.of(now, RunningFitness.ofVo2max(level.vo2max)) ?: return false
        // What is planned for a day that was run already may be that very run.
        val ranToday = shown.startAt.toLocalDateTime(time.zone).date >= time.today
        paces.change(plan, new, if (ranToday) time.today.plus(1, DateTimeUnit.DAY) else time.today, time)
        val change = PlanChangeDto(Uuid7.next().toString(), shown.id.toString(), time.today, level.meters, level.seconds, now.toDto(), new.toDto())
        advice.saveChange(userId, plan.id, change, time.now)
        return true
    }

    /** The run is gone, and what it changed with it, unless something else changed the paces since. */
    @Transactional
    fun forget(userId: UUID, run: UUID) {
        jdbc.lockUserChanges(userId)
        val time = support.userTime(userId)
        val plan = active(userId, time) ?: return
        val change = advice.changeBy(userId, plan.id, run) ?: return
        if (plan.inputs.paces == change.pacesNow) paces.change(plan, change.pacesBefore.toPaces(), time.today, time)
        advice.answerChange(UUID.fromString(change.id), time.now)
    }

    private fun active(userId: UUID, time: TrainingSupport.UserTime) = plans.currentPlan(userId)?.takeIf { effectiveStatus(it, time.today) == PlanStatus.ACTIVE }
}

/** Looks at each run as it comes, after it was matched with what was planned. A failure here never fails the import. */
@Component
class PlanKeeperJobs(private val keeper: PlanKeeper, private val plans: PlanRepository, private val push: PushService, private val clock: Clock) {
    private val log = LoggerFactory.getLogger(javaClass)

    @EventListener
    fun onImported(event: ActivityImported) {
        try {
            keeper.follow(event.userId, event.activityId)
        } catch (e: Exception) {
            log.warn("Could not look at run {} for the plan", event.activityId, e)
        }
    }

    @EventListener
    fun onDeleted(event: ActivityDeleted) {
        try {
            keeper.forget(event.userId, event.activityId)
        } catch (e: Exception) {
            log.warn("Could not take back what run {} changed", event.activityId, e)
        }
    }

    /** Runs that weren't looked at when they came: that failed, or they are older than this. */
    @Scheduled(initialDelay = 90, fixedDelay = 3600, timeUnit = TimeUnit.SECONDS)
    fun sweep() {
        for (user in plans.withUnseenRuns(clock.instant().toKotlinInstant() - RunningNow.DAYS.days)) {
            try {
                if (keeper.follow(user)) push.changed(user)
            } catch (e: Exception) {
                log.warn("Could not look at the runs of {} for the plan", user, e)
            }
        }
    }
}
