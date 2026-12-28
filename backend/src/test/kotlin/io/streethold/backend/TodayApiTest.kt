package io.streethold.backend

import io.streethold.backend.activity.ActivityRepository
import io.streethold.backend.health.HealthDays
import io.streethold.backend.profile.ProfileRepository
import io.streethold.backend.training.PlanRepository
import io.streethold.backend.training.PlanService
import io.streethold.backend.training.TrainingSupport
import io.streethold.backend.training.advice.AppKnows
import io.streethold.backend.training.advice.PlanAdviceRepository
import io.streethold.backend.training.advice.PlanAdviceService
import io.streethold.backend.training.advice.PlanPaces
import io.streethold.backend.training.matching.MatchSuggestions
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.contracts.api.plan.AdviceKind
import io.streethold.contracts.api.plan.CreatePlanDraftRequest
import io.streethold.contracts.api.plan.PlanDto
import io.streethold.contracts.api.plan.PlanPacesDto
import io.streethold.contracts.api.plan.ScheduledWorkoutDto
import io.streethold.contracts.api.plan.ScheduledWorkoutKind
import io.streethold.contracts.api.plan.TodayDto
import io.streethold.contracts.api.plan.TrainingGoal
import io.streethold.contracts.api.plan.WeekSign
import io.streethold.contracts.api.plan.WorkoutRole
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.todayIn
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient

/** A plan's run on a day that is different, and the look at a whole week. */
class TodayApiTest : IntegrationTest() {
    @Autowired
    private lateinit var jdbc: JdbcClient

    private val today = kotlin.time.Clock.System.todayIn(TimeZone.of("Europe/Rome"))

    private fun plan(token: String): PlanDto {
        val draft = perform(
            post(
                ApiPaths.PLAN_DRAFTS,
                CreatePlanDraftRequest(
                    goal = TrainingGoal.TEN_K, raceDate = today.plus(84, DateTimeUnit.DAY), runDaysPerWeek = 4, restDays = listOf(1, 5),
                    currentWeeklySeconds = 4 * 3600, longestRecentRunSeconds = 75 * 60, paces = PlanPacesDto(330, 275, 255),
                ),
                token,
            ),
        ).decode<PlanDto>()
        return perform(postAction(ApiPaths.planApprove(draft.summary.id), token)).decode()
    }

    /** A hard run of the plan, put on today. */
    private fun hardToday(plan: PlanDto): ScheduledWorkoutDto {
        val w = plan.weeks.flatMap { it.workouts }.first { it.role == WorkoutRole.THRESHOLD || it.role == WorkoutRole.INTERVALS }
        jdbc.sql("update scheduled_workout set scheduled_on = :d where id = :id").param("d", today.toJavaLocalDate()).param("id", UUID.fromString(w.id)).update()
        return w
    }

    private fun different(token: String, id: String, ask: TodayDto) = perform(put(ApiPaths.scheduledWorkoutToday(id), ask, token))
    private fun workout(token: String, id: String) = perform(get(ApiPaths.scheduledWorkout(id), token)).decode<ScheduledWorkoutDto>()

    @Test
    fun `today's run is made anew from the planned one each time, and comes back whole`() {
        val token = register().accessToken
        val planned = hardToday(plan(token))
        val short = different(token, planned.id, TodayDto(minutes = 30)).decode<ScheduledWorkoutDto>()
        assertTrue(short.estimate.durationSeconds!! <= 30 * 60)
        assertEquals(TodayDto(minutes = 30), short.today)
        val tired = different(token, planned.id, TodayDto(tired = true)).decode<ScheduledWorkoutDto>()
        assertEquals(Triple("Easy run", WorkoutRole.EASY, true), Triple(tired.definition.name, tired.role, tired.estimate.durationSeconds!! > 30 * 60), "from the planned run, not the short one")
        assertEquals(TodayDto(tired = true), workout(token, planned.id).today)
        val back = different(token, planned.id, TodayDto()).decode<ScheduledWorkoutDto>()
        assertEquals(listOf<Any?>(planned.definition, planned.role, planned.estimate, null), listOf<Any?>(back.definition, back.role, back.estimate, back.today))
        assertTrue(back.version > tired.version, "other devices hear of it")
    }

    @Test
    fun `only today's planned run of one's own, and only sensible times`() {
        val token = register().accessToken
        val plan = plan(token)
        val planned = hardToday(plan)
        assertEquals("OUT_OF_RANGE", different(token, planned.id, TodayDto(minutes = 5)).problem(400).fieldErrors.single().code)
        assertEquals(404, different(register().accessToken, planned.id, TodayDto(tired = true)).response.status)
        val race = plan.weeks.flatMap { it.workouts }.single { it.kind == ScheduledWorkoutKind.RACE }
        assertEquals(ErrorCodes.INVALID_STATE, different(token, race.id, TodayDto(tired = true)).problem(409).code)
        val later = plan.weeks.flatMap { it.workouts }.last { it.role == WorkoutRole.EASY }
        assertEquals(ErrorCodes.INVALID_STATE, different(token, later.id, TodayDto(tired = true)).problem(409).code)
        perform(postAction(ApiPaths.scheduledWorkoutSkip(planned.id), token))
        assertEquals(ErrorCodes.INVALID_STATE, different(token, planned.id, TodayDto(tired = true)).problem(409).code)
        assertNull(workout(token, planned.id).today)
    }

    @Autowired private lateinit var plans: PlanRepository
    @Autowired private lateinit var planService: PlanService
    @Autowired private lateinit var suggestions: MatchSuggestions
    @Autowired private lateinit var health: HealthDays
    @Autowired private lateinit var advice: PlanAdviceRepository
    @Autowired private lateinit var paces: PlanPaces
    @Autowired private lateinit var profiles: ProfileRepository
    @Autowired private lateinit var activities: ActivityRepository

    /** Noon of [day] in Rome. */
    private fun supportAt(day: LocalDate) = TrainingSupport(profiles, activities, Clock.fixed(day.toJavaLocalDate().atTime(11, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC))

    @Test
    fun `on the Sunday of a whole week the next one is looked at, once, and only for apps that know of it`() {
        val me = register()
        val plan = plan(me.accessToken)
        val sunday = plan.weeks.map { it.startsOn }.first { it >= plan.summary.startDate }.plus(6, DateTimeUnit.DAY)
        assertEquals(7, sunday.dayOfWeek.isoDayNumber)
        jdbc.sql("update scheduled_workout set status = 'COMPLETED', scheduled_on = scheduled_on where plan_id = :p and scheduled_on <= :d")
            .param("p", UUID.fromString(plan.summary.id)).param("d", sunday.toJavaLocalDate()).update()
        val service = PlanAdviceService(plans, planService, supportAt(sunday), suggestions, health, advice, jdbc, paces)
        val userId = UUID.fromString(me.userId)
        assertNull(service.current(userId).advice)
        // Done by the calendar, but no run was recorded.
        val look = assertNotNull(service.current(userId, AppKnows(weekly = true)).advice)
        assertTrue(look.kind == AdviceKind.WEEK_DOWN || look.kind == AdviceKind.WEEK_KEEP, "$look")
        assertEquals(WeekSign.RAN_LESS, look.sign)
        assertEquals(0, look.ranSeconds)
        assertTrue(look.plannedSeconds!! > 0)
        assertNull(service.accept(userId, look.id, AppKnows(weekly = true)).advice)
        look.changes.forEach { c ->
            val now = workout(me.accessToken, c.workout.id)
            assertEquals(c.definition, now.definition)
            assertTrue(now.estimate.durationSeconds!! < c.workout.estimate.durationSeconds!!)
        }
    }
}
