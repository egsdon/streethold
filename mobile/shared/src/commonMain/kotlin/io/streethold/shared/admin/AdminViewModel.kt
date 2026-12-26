package io.streethold.shared.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import io.streethold.contracts.api.admin.PersonAction
import io.streethold.contracts.api.admin.ReportAction
import io.streethold.contracts.api.admin.Switch
import io.streethold.domain.AdminRepository
import io.streethold.domain.AppError
import io.streethold.domain.LocalFile
import io.streethold.domain.Outcome
import io.streethold.domain.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What one admin page shows: each fills only its own part. */
data class AdminState(
    val busy: Boolean = false,
    val error: String? = null,
    val overview: AdminOverviewDto? = null,
    val online: AdminOnlineDto? = null,
    val days: Int = 30,
    val numbers: AdminNumbersDto? = null,
    val query: String = "",
    val shown: PeopleShown = PeopleShown.ALL,
    val sort: PeopleSort = PeopleSort.NEWEST,
    val people: AdminPeopleDto? = null,
    val file: LocalFile? = null,
    val person: AdminPersonPageDto? = null,
    val settled: Boolean = false,
    val reports: List<AdminReportDto>? = null,
    val comments: List<AdminCommentDto>? = null,
    val moreComments: Boolean = false,
    val crews: List<AdminCrewDto>? = null,
    val crashes: List<AdminCrashDto>? = null,
    val server: AdminServerDto? = null,
    val log: List<AdminLogDto>? = null,
    val moreLog: Boolean = false,
)

class AdminViewModel(private val repo: AdminRepository) : ViewModel() {
    private val _state = MutableStateFlow(AdminState())
    val state: StateFlow<AdminState> = _state.asStateFlow()
    private var looking: Job? = null

    fun look(page: AdminPage, about: String?) {
        when (page) {
            AdminPage.OVERVIEW -> {
                ask({ repo.overview() }) { copy(overview = it) }
                ask({ repo.online() }) { copy(online = it) }
            }
            AdminPage.NUMBERS -> count(_state.value.days)
            AdminPage.PEOPLE -> find()
            AdminPage.PERSON -> ask({ repo.person(about.orEmpty()) }) { copy(person = it) }
            AdminPage.REPORTS -> reports(_state.value.settled)
            AdminPage.COMMENTS -> ask({ repo.comments(about, null) }) { copy(comments = it, moreComments = it.size >= PAGE) }
            AdminPage.CREWS -> ask({ repo.crews() }) { copy(crews = it) }
            AdminPage.CRASHES -> ask({ repo.crashes() }) { copy(crashes = it) }
            AdminPage.SERVER -> ask({ repo.server() }) { copy(server = it) }
            AdminPage.LOG -> ask({ repo.log(null) }) { copy(log = it, moreLog = it.size >= PAGE) }
        }
    }

    fun dismiss() = _state.update { it.copy(error = null) }

    fun turn(switch: Switch, on: Boolean) = act({ repo.turn(switch, on) }) { copy(overview = it) }
    fun tell(text: String, days: Int) = act({ repo.tell(text, days) }) { copy(overview = it) }
    fun untell() = act({ repo.untell() }) { copy(overview = it) }

    fun count(days: Int) {
        _state.update { it.copy(days = days) }
        ask({ repo.numbers(days) }) { if (this.days == days) copy(numbers = it) else this }
    }

    /** Waits until the typing stops. */
    fun search(query: String) {
        _state.update { it.copy(query = query) }
        find(TYPING_MS)
    }

    fun show(shown: PeopleShown) {
        _state.update { it.copy(shown = shown) }
        find()
    }

    fun sort(sort: PeopleSort) {
        _state.update { it.copy(sort = sort) }
        find()
    }

    private fun find(after: Long = 0) {
        looking?.cancel()
        looking = viewModelScope.launch {
            delay(after)
            val s = _state.value
            settle(repo.people(s.query.trim(), s.shown, s.sort, 0)) { copy(people = it) }
        }
    }

    fun morePeople() {
        val before = _state.value
        val had = before.people ?: return
        act({ repo.people(before.query.trim(), before.shown, before.sort, had.people.size) }) {
            if (people !== had) this else copy(people = AdminPeopleDto(it.total, (had.people + it.people).distinctBy { p -> p.id }))
        }
    }

    fun export() = act({ repo.export() }) { copy(file = it) }
    fun exported(error: String?) = _state.update { it.copy(file = null, error = error) }

    /** [onGone] once the account is deleted. */
    fun change(id: String, action: PersonAction, text: String? = null, days: Int? = null, confirm: String? = null, onGone: () -> Unit = {}) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val done = repo.change(id, if (days == null) AdminPersonRequest(action, confirm, text = text) else AdminPersonRequest(action, confirm, days, text))
            _state.update { it.copy(busy = false) }
            when {
                done is Outcome.Failure -> settle(done) { this }
                action == PersonAction.DELETE -> onGone()
                else -> settle(repo.person(id)) { copy(person = it) }
            }
        }
    }

    fun reports(settled: Boolean) {
        _state.update { it.copy(settled = settled, reports = if (it.settled == settled) it.reports else null) }
        ask({ repo.reports(settled) }) { if (this.settled == settled) copy(reports = it) else this }
    }

    /** For good without [days]. */
    fun decide(report: String, action: ReportAction, days: Int? = null) = act({ repo.settle(report, AdminReportRequest(action, days)) }) { copy(reports = it) }

    fun moreComments(person: String?) {
        val last = _state.value.comments?.lastOrNull() ?: return
        act({ repo.comments(person, last.at) }) { copy(comments = (comments.orEmpty() + it).distinctBy { c -> c.id }, moreComments = it.size >= PAGE) }
    }

    /** Its answers go with it, so the list is asked for anew. */
    fun removeComment(id: String, person: String?) = act({ repo.removeComment(id) }) {
        look(AdminPage.COMMENTS, person)
        copy(comments = comments?.filter { c -> c.id != id })
    }

    fun changeCrew(id: String, action: CrewAction) = act({ repo.changeCrew(id, action) }) { copy(crews = it) }

    fun moreLog() {
        val last = _state.value.log?.lastOrNull() ?: return
        act({ repo.log(last.n) }) { copy(log = (log.orEmpty() + it).distinctBy { l -> l.n }, moreLog = it.size >= PAGE) }
    }

    /** One thing at a time that changes something. */
    private fun <T> act(call: suspend () -> Outcome<T>, done: AdminState.(T) -> AdminState) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val r = call()
            _state.update { it.copy(busy = false) }
            settle(r, done)
        }
    }

    private fun <T> ask(call: suspend () -> Outcome<T>, done: AdminState.(T) -> AdminState) {
        viewModelScope.launch { settle(call(), done) }
    }

    private fun <T> settle(r: Outcome<T>, done: AdminState.(T) -> AdminState) = when (r) {
        is Outcome.Success -> _state.value = _state.value.done(r.value)
        // What was wrong with the one thing typed.
        is Outcome.Failure -> _state.update { it.copy(error = (r.error as? AppError.Validation)?.fieldErrors?.values?.firstOrNull() ?: r.error.userMessage()) }
    }

    private companion object {
        /** As many as the server gives at once. */
        const val PAGE = 50
        const val TYPING_MS = 300L
    }
}
