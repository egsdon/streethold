package io.streethold.domain

import io.streethold.contracts.api.admin.AdminCommentDto
import io.streethold.contracts.api.admin.AdminCrashDto
import io.streethold.contracts.api.admin.AdminCrewDto
import io.streethold.contracts.api.admin.AdminLogDto
import io.streethold.contracts.api.admin.AdminNumbersDto
import io.streethold.contracts.api.admin.AdminOnlineDto
import io.streethold.contracts.api.admin.AdminOverviewDto
import io.streethold.contracts.api.admin.AdminPeopleDto
import io.streethold.contracts.api.admin.AdminPersonPageDto
import io.streethold.contracts.api.admin.AdminPersonRequest
import io.streethold.contracts.api.admin.AdminReportDto
import io.streethold.contracts.api.admin.AdminReportRequest
import io.streethold.contracts.api.admin.AdminServerDto
import io.streethold.contracts.api.admin.CrewAction
import io.streethold.contracts.api.admin.PeopleShown
import io.streethold.contracts.api.admin.PeopleSort
import io.streethold.contracts.api.admin.Switch
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Why the server lets this account do nothing. */
sealed interface Closed {
    /** For good without [until]. */
    data class Banned(val until: Instant?, val reason: String?) : Closed

    /** The app is paused for everyone. */
    data object Paused : Closed
}

/** What the server's answers say about being let in: shut by a refusal, open again once an answer comes through. */
class AppGate {
    private val _closed = MutableStateFlow<Closed?>(null)
    val closed: StateFlow<Closed?> = _closed.asStateFlow()

    fun shut(why: Closed) {
        _closed.value = why
    }

    fun open() {
        _closed.value = null
    }
}

/** The admin panel. The server answers only admins. */
interface AdminRepository {
    suspend fun overview(): Outcome<AdminOverviewDto>
    suspend fun online(): Outcome<AdminOnlineDto>
    suspend fun numbers(days: Int): Outcome<AdminNumbersDto>
    suspend fun turn(switch: Switch, on: Boolean): Outcome<AdminOverviewDto>

    /** On everyone's Home. */
    suspend fun tell(text: String, days: Int): Outcome<AdminOverviewDto>
    suspend fun untell(): Outcome<AdminOverviewDto>
    suspend fun people(query: String, show: PeopleShown, sort: PeopleSort, from: Int): Outcome<AdminPeopleDto>
    suspend fun person(id: String): Outcome<AdminPersonPageDto>
    suspend fun change(id: String, request: AdminPersonRequest): Outcome<AdminOverviewDto>

    /** Everyone, as a table. */
    suspend fun export(): Outcome<LocalFile>
    suspend fun reports(settled: Boolean): Outcome<List<AdminReportDto>>
    suspend fun settle(id: String, request: AdminReportRequest): Outcome<List<AdminReportDto>>
    suspend fun comments(person: String?, before: Instant?): Outcome<List<AdminCommentDto>>
    suspend fun removeComment(id: String): Outcome<Unit>
    suspend fun crews(): Outcome<List<AdminCrewDto>>
    suspend fun changeCrew(id: String, action: CrewAction): Outcome<List<AdminCrewDto>>
    suspend fun crashes(): Outcome<List<AdminCrashDto>>
    suspend fun server(): Outcome<AdminServerDto>
    suspend fun log(before: Long?): Outcome<List<AdminLogDto>>
}
