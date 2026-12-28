package io.streethold.backend

import com.garmin.fit.SubSport
import io.streethold.backend.activity.FitFixtures
import io.streethold.backend.training.advice.PlanKeeperJobs
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.contracts.api.plan.CreatePlanDraftRequest
import io.streethold.contracts.api.plan.PlanAdviceDto
import io.streethold.contracts.api.plan.PlanChangeAnswerRequest
import io.streethold.contracts.api.plan.PlanDto
import io.streethold.contracts.api.plan.PlanPacesDto
import io.streethold.contracts.api.plan.PlanWishesDto
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.ScheduledWorkoutStatus
import io.streethold.contracts.api.plan.TrainingGoal
import io.streethold.contracts.workout.StepTarget
import io.streethold.contracts.workout.WorkoutStep
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.todayIn
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient

/** A plan under way follows what its runner shows in any run outdoors, planned or not. */
class PlanFollowsRunsApiTest : IntegrationTest() {
    @Autowired
    private lateinit var jdbc: JdbcClient

    @Autowired
    private lateinit var keeper: PlanKeeperJobs

    private val today = Clock.System.todayIn(TimeZone.of("Europe/Rome"))
    private val old = PlanPacesDto(360, 300, 275)

    private fun plan(token: String, paces: PlanPacesDto? = old, wishes: PlanWishesDto = PlanWishesDto()): String {
        val draft = perform(
            post(
                ApiPaths.PLAN_DRAFTS,
                CreatePlanDraftRequest(
                    goal = TrainingGoal.TEN_K, raceDate = today.plus(84, DateTimeUnit.DAY), runDaysPerWeek = 4, restDays = listOf(1, 5),
                    currentWeeklySeconds = 3 * 3600, longestRecentRunSeconds = 70 * 60, paces = paces, wishes = wishes,
                ),
                token,
            ),
        ).decode<PlanDto>()
        return perform(postAction(ApiPaths.planApprove(draft.summary.id), token)).decode<PlanDto>().summary.id
    }

    /** 3.1 km at 4:10 a km, yesterday unless told otherwise. The road climbs a little all the way. */
    private fun fast(token: String, daysAgo: Int = 1, speed: Double = 1000.0 / 250, subSport: SubSport = SubSport.GENERIC, gps: Boolean = true, hour: Int = 6) = importFit(
        token,
        FitFixtures.activity(
            FitFixtures.Spec(
                start = today.minus(daysAgo, DateTimeUnit.DAY).toJavaLocalDate().atTime(hour, 0).toInstant(ZoneOffset.UTC),
                speedMps = speed, distanceM = 3100.0, pauseAtM = null, subSport = subSport, gps = gps,
            ),
        ),
    )

    private fun read(token: String, id: String) = perform(get(ApiPaths.plan(id), token)).decode<PlanDto>()
    private fun news(token: String) = perform(get(ApiPaths.PLAN_ADVICE, token)).decode<PlanAdviceDto>()
    private fun answer(token: String, id: String, keep: Boolean) = perform(post(ApiPaths.planChange(id), PlanChangeAnswerRequest(keep), token))

    private fun PlanDto.targets(): Set<Int> = weeks.flatMap { it.workouts }.filter { it.kind != ScheduledWorkoutKind.RACE && it.status == ScheduledWorkoutStatus.PLANNED && it.scheduledOn > today }
        .flatMap { w -> w.definition.steps.flatMap { if (it is WorkoutStep.Repeat) it.steps else listOf(it) } }
        .mapNotNull { ((it as? WorkoutStep.Single)?.target as? StepTarget.Pace)?.secondsPerKm }.toSet()

    @Test
    fun `a fast run that wasn't in the plan makes the plan faster by itself`() {
        val token = register().accessToken
        val id = plan(token)
        assertNull(news(token).change)
        val run = fast(token)
        val after = read(token, id)
        val now = assertNotNull(after.inputs.paces)
        assertEquals(360, now.easySecondsPerKm, "easy stays easy")
        assertTrue(now.tempoSecondsPerKm in 280..295 && now.intervalSecondsPerKm in 255..270, "$now")
        assertTrue(now.tempoSecondsPerKm in after.targets() && old.tempoSecondsPerKm !in after.targets(), "${after.targets()}")

        val change = assertNotNull(news(token).change)
        assertEquals(listOf(3000, 750), listOf(change.meters, change.seconds))
        assertEquals(run, change.activityId)
        assertEquals(old, change.pacesBefore)
        assertEquals(now, change.pacesNow)

        assertNull(answer(token, change.id, keep = true).decode<PlanAdviceDto>().change)
        assertEquals(now, read(token, id).inputs.paces)
        assertEquals(ErrorCodes.INVALID_STATE, answer(token, change.id, keep = true).problem(409).code, "once")
        assertEquals(404, answer(register().accessToken, change.id, keep = true).response.status, "someone else's")
    }

    @Test
    fun `the old paces come back when asked for, and only a new run changes them again`() {
        val token = register().accessToken
        val id = plan(token)
        val before = read(token, id).targets()
        fast(token)
        val change = assertNotNull(news(token).change)
        assertNull(answer(token, change.id, keep = false).decode<PlanAdviceDto>().change)
        assertEquals(old, read(token, id).inputs.paces)
        assertEquals(before, read(token, id).targets())
        keeper.sweep()
        assertEquals(old, read(token, id).inputs.paces, "the same run isn't counted again")
        fast(token, hour = 16)
        assertTrue(read(token, id).inputs.paces!!.tempoSecondsPerKm < old.tempoSecondsPerKm)
    }

    @Test
    fun `treadmills, slow runs and runs of long ago change nothing`() {
        val token = register().accessToken
        val id = plan(token)
        fast(token, subSport = SubSport.TREADMILL, gps = false)
        fast(token, daysAgo = 2, subSport = SubSport.TREADMILL)
        fast(token, daysAgo = 3, gps = false)
        fast(token, daysAgo = 4, speed = 1000.0 / 330)
        fast(token, daysAgo = 60)
        assertEquals(old, read(token, id).inputs.paces)
        assertNull(news(token).change)
    }

    @Test
    fun `it leaves alone a plan by heart rate, and one for someone who hurts`() {
        val heart = register().accessToken
        val byHeart = plan(heart, paces = null)
        fast(heart)
        assertNull(read(heart, byHeart).inputs.paces)
        assertNull(news(heart).change)
        val hurt = register().accessToken
        val careful = plan(hurt, wishes = PlanWishesDto(hurts = true))
        fast(hurt)
        assertEquals(old, read(hurt, careful).inputs.paces)
    }

    @Test
    fun `a run that is deleted takes its change along`() {
        val token = register().accessToken
        val id = plan(token)
        val run = fast(token)
        assertTrue(read(token, id).inputs.paces != old)
        assertEquals(204, perform(delete(ApiPaths.activity(run), token)).response.status)
        assertEquals(old, read(token, id).inputs.paces)
        assertNull(news(token).change)
    }

    @Test
    fun `runs that came before the plan could follow them are counted once`() {
        val token = register().accessToken
        val id = plan(token)
        fast(token)
        answer(token, news(token).change!!.id, keep = false)
        jdbc.sql("update training_plan set runs_seen_at = null where id = :p").param("p", UUID.fromString(id)).update()
        keeper.sweep()
        assertTrue(read(token, id).inputs.paces!!.tempoSecondsPerKm < old.tempoSecondsPerKm)
        assertNotNull(news(token).change)
    }

    @Test
    fun `a hard three kilometres count for what is suggested to a new plan too`() {
        val token = register().accessToken
        fast(token)
        val paces = assertNotNull(perform(get(ApiPaths.RUNNING_ZONES, token)).decode<io.streethold.contracts.api.plan.RunningZonesDto>().paces)
        assertTrue(paces.tempoSecondsPerKm <= 270, "by its fastest mile alone it would be 4:45: $paces")
    }
}
