package io.streethold.data.repository

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.streethold.contracts.api.admin.AdminCommentDto
import io.streethold.contracts.api.admin.AdminCrashDto
import io.streethold.contracts.api.admin.AdminCrewDto
import io.streethold.contracts.api.admin.AdminLogDto
import io.streethold.contracts.api.admin.AdminNumbersDto
import io.streethold.contracts.api.admin.AdminOnlineDto
import io.streethold.contracts.api.admin.AdminOverviewDto
import io.streethold.contracts.api.admin.AdminPeopleDto
import io.streethold.contracts.api.admin.AdminPersonPageDto
import io.streethold.contracts.api.admin.AdminReportDto
import io.streethold.contracts.api.admin.AdminServerDto
import io.streethold.contracts.api.admin.AdminCrewRequest
import io.streethold.contracts.api.admin.AdminMessageRequest
import io.streethold.contracts.api.admin.AdminPaths
import io.streethold.contracts.api.admin.AdminPersonDto
import io.streethold.contracts.api.admin.AdminPersonRequest
import io.streethold.contracts.api.admin.AdminReportRequest
import io.streethold.contracts.api.admin.AdminSwitchRequest
import io.streethold.contracts.api.admin.CrewAction
import io.streethold.contracts.api.admin.PeopleShown
import io.streethold.contracts.api.admin.PeopleSort
import io.streethold.contracts.api.admin.Switch
import io.streethold.data.api.FitApi
import io.streethold.domain.AdminRepository
import io.streethold.domain.LocalFile
import io.streethold.domain.Outcome
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString

class AdminRepositoryImpl(private val api: FitApi, private val io: CoroutineDispatcher, private val folder: Path = SystemTemporaryDirectory) : AdminRepository {
    /** The answer, once it is one. */
    private suspend inline fun <reified T> ask(crossinline call: suspend () -> HttpResponse): Outcome<T> = apiCall { api.checked(call()).body() }

    private val http get() = api.client

    override suspend fun overview() = ask<AdminOverviewDto> { http.get(AdminPaths.OVERVIEW) }

    override suspend fun online() = ask<AdminOnlineDto> { http.get(AdminPaths.ONLINE) }

    override suspend fun numbers(days: Int) = ask<AdminNumbersDto> { http.get(AdminPaths.NUMBERS) { parameter("days", days) } }

    override suspend fun turn(switch: Switch, on: Boolean) =
        ask<AdminOverviewDto> { http.put(AdminPaths.SWITCHES) { setBody(AdminSwitchRequest(switch, on)) } }

    override suspend fun tell(text: String, days: Int) =
        ask<AdminOverviewDto> { http.put(AdminPaths.MESSAGE) { setBody(AdminMessageRequest(text, days)) } }

    override suspend fun untell() = ask<AdminOverviewDto> { http.delete(AdminPaths.MESSAGE) }

    override suspend fun people(query: String, show: PeopleShown, sort: PeopleSort, from: Int) = ask<AdminPeopleDto> {
        http.get(AdminPaths.PEOPLE) {
            parameter("q", query)
            parameter("show", show.name)
            parameter("sort", sort.name)
            parameter("from", from)
        }
    }

    override suspend fun person(id: String) = ask<AdminPersonPageDto> { http.get(AdminPaths.person(id)) }

    override suspend fun change(id: String, request: AdminPersonRequest) =
        ask<AdminOverviewDto> { http.post(AdminPaths.person(id)) { setBody(request) } }

    override suspend fun export(): Outcome<LocalFile> = when (val all = ask<List<AdminPersonDto>> { http.post(AdminPaths.EXPORT) }) {
        is Outcome.Failure -> all
        is Outcome.Success -> withContext(io) {
            val path = Path(folder, NAME)
            SystemFileSystem.sink(path).buffered().use { it.writeString(table(all.value)) }
            Outcome.Success(LocalFile(path.toString(), NAME, "text/csv"))
        }
    }

    override suspend fun reports(settled: Boolean) = ask<List<AdminReportDto>> { http.get(AdminPaths.REPORTS) { parameter("settled", settled) } }

    override suspend fun settle(id: String, request: AdminReportRequest) =
        ask<List<AdminReportDto>> { http.post(AdminPaths.report(id)) { setBody(request) } }

    override suspend fun comments(person: String?, before: Instant?) = ask<List<AdminCommentDto>> {
        http.get(AdminPaths.COMMENTS) {
            if (person != null) parameter("person", person)
            if (before != null) parameter("before", before.toString())
        }
    }

    override suspend fun removeComment(id: String) = apiCall<Unit> { api.checked(http.delete(AdminPaths.comment(id))) }

    override suspend fun crews() = ask<List<AdminCrewDto>> { http.get(AdminPaths.CREWS) }

    override suspend fun changeCrew(id: String, action: CrewAction) =
        ask<List<AdminCrewDto>> { http.post(AdminPaths.crew(id)) { setBody(AdminCrewRequest(action)) } }

    override suspend fun crashes() = ask<List<AdminCrashDto>> { http.get(AdminPaths.CRASHES) }

    override suspend fun server() = ask<AdminServerDto> { http.get(AdminPaths.SERVER) }

    override suspend fun log(before: Long?) = ask<List<AdminLogDto>> { http.get(AdminPaths.LOG) { if (before != null) parameter("before", before) } }

    internal companion object {
        const val NAME = "streethold-people.csv"

        /** For a spreadsheet; no cell can start a formula. */
        fun table(people: List<AdminPersonDto>): String {
            fun cell(v: Any?): String = v?.toString().orEmpty().let { if (it.isNotEmpty() && it[0] in "=+-@\t\r") "'$it" else it }.let { "\"${it.replace("\"", "\"\"")}\"" }
            val head = listOf("Name", "Username", "Email", "Joined", "Last here", "Activities", "Plus until", "Banned", "Admin")
            val rows = people.map { p ->
                listOf(p.name, p.username, p.email, p.joinedAt, p.lastSeenAt, p.activities, listOfNotNull(p.plusPaidUntil, p.plusGiftUntil).maxOrNull(), if (p.shutOut) p.bannedUntil ?: "for good" else "", if (p.admin || p.owner) "yes" else "")
            }
            return "\uFEFF" + (listOf(head) + rows).joinToString("\r\n") { it.joinToString(",", transform = ::cell) }
        }
    }
}
