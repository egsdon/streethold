package io.streethold.backend

import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.ContractsJson
import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.contracts.api.plan.CreatePlanDraftRequest
import io.streethold.contracts.api.plan.TrainingGoal
import io.streethold.contracts.api.safety.SafetyRunRequest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.serializer
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import kotlin.test.assertEquals
import kotlin.time.Instant

/**
 * A field that is valid JSON but not a date or instant must be a 400, not a 500: an older or buggy app
 * that sends a bad value should get a clear answer, and never make the server log an internal error.
 */
class MalformedDateTest : IntegrationTest() {

    private fun raw(path: String, body: String, token: String) = perform(
        MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("Authorization", "Bearer $token"),
    )

    @Test
    fun `a bad instant in the body is a 400, not a 500`() {
        val token = register().accessToken
        val good = ContractsJson.encodeToString(
            serializer<SafetyRunRequest>(),
            SafetyRunRequest(startedAt = Instant.parse("2026-12-20T10:00:00Z"), distanceM = 1.0, seconds = 1),
        )
        val bad = good.replace("2026-12-20T10:00:00Z", "_")
        assertEquals(ErrorCodes.MALFORMED_REQUEST, raw(ApiPaths.SAFETY_RUN, bad, token).problem(400).code)
    }

    @Test
    fun `a bad date in the body is a 400, not a 500`() {
        val token = register().accessToken
        val good = ContractsJson.encodeToString(
            serializer<CreatePlanDraftRequest>(),
            CreatePlanDraftRequest(goal = TrainingGoal.MARATHON, raceDate = LocalDate(2027, 6, 1), runDaysPerWeek = 4),
        )
        val bad = good.replace("2027-06-01", "_")
        assertEquals(ErrorCodes.MALFORMED_REQUEST, raw(ApiPaths.PLAN_DRAFTS, bad, token).problem(400).code)
    }

    @Test
    fun `a missing required query parameter is a 400, not a 500`() {
        val token = register().accessToken
        // GET /plan-length needs ?goal=…; leaving it out must be a clean 400, not an internal error.
        assertEquals(ErrorCodes.MALFORMED_REQUEST, perform(get(ApiPaths.PLAN_LENGTH, token)).problem(400).code)
    }
}
