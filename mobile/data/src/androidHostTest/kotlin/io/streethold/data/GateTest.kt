package io.streethold.data

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.ContractsJson
import io.streethold.contracts.api.admin.AdminPersonDto
import io.streethold.contracts.api.error.ApiProblem
import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.data.api.ApiConfig
import io.streethold.data.api.FitApi
import io.streethold.data.auth.SessionManager
import io.streethold.data.auth.StoredTokens
import io.streethold.data.repository.AdminRepositoryImpl
import io.streethold.data.repository.NewsRepositoryImpl
import io.streethold.domain.AppGate
import io.streethold.domain.Closed
import io.streethold.domain.Outcome
import io.streethold.domain.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class GateTest {
    private val until = Instant.parse("2027-01-01T10:00:00Z")

    @Test
    fun aBanShutsTheAppWithoutSigningOutAndTheNextAnswerOpensIt() = runTest {
        var refusal: ApiProblem? = ApiProblem(title = "Banned", status = 403, code = ErrorCodes.ACCOUNT_BANNED, detail = "Rude comments", until = until)
        val gate = AppGate()
        val session = SessionManager(MemoryTokenStore(StoredTokens("u1", "access", "refresh")))
        val api = FitApi(MockEngine {
            val no = refusal
            if (no == null) respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            else respond(ContractsJson.encodeToString(ApiProblem.serializer(), no), HttpStatusCode.fromValue(no.status), headersOf(HttpHeaders.ContentType, ApiPaths.PROBLEM_CONTENT_TYPE))
        }, ApiConfig("http://test.local/"), session, gate)
        val news = NewsRepositoryImpl(api)

        assertIs<Outcome.Failure>(news.get())
        assertEquals(Closed.Banned(until, "Rude comments"), gate.closed.value)
        assertIs<SessionState.SignedIn>(session.state.value, "they stay signed in, to read why")
        refusal = ApiProblem(title = "Paused", status = 503, code = ErrorCodes.APP_PAUSED)
        news.get()
        assertEquals(Closed.Paused, gate.closed.value)
        refusal = null
        assertIs<Outcome.Success<*>>(news.get())
        assertNull(gate.closed.value)
    }

    @Test
    fun theTableOfPeopleStartsNoFormula() {
        val p = AdminPersonDto("1", "=1+1", "a@example.com", until, activities = 3, shutOut = true, admin = false, owner = false, username = "say \"hi\"")
        val row = AdminRepositoryImpl.table(listOf(p)).lines()[1]
        assertTrue(row.startsWith("\"'=1+1\",\"say \"\"hi\"\"\",\"a@example.com\""), row)
        assertTrue("\"for good\"" in row, row)
    }
}
