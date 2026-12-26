package io.streethold.shared.home

import io.streethold.contracts.api.news.MessageDto
import io.streethold.contracts.api.news.NewsDto
import io.streethold.domain.NewsRepository
import io.streethold.domain.Outcome
import io.streethold.domain.ReminderSettings
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The message for everyone, on Home until it is closed here or taken down, what an admin told this person alone, and how many notifications are not seen yet. */
class HomeNews(private val repo: NewsRepository, private val settings: ReminderSettings) {
    private val _message = MutableStateFlow<MessageDto?>(null)
    val message: StateFlow<MessageDto?> = _message.asStateFlow()
    private val _word = MutableStateFlow<MessageDto?>(null)
    val word: StateFlow<MessageDto?> = _word.asStateFlow()
    private var read: String? = null

    /** Open reports, for admins; null for everyone else. */
    private val _reports = MutableStateFlow<Int?>(null)
    val reports: StateFlow<Int?> = _reports.asStateFlow()
    private val _unread = MutableStateFlow(0)
    val unread: StateFlow<Int> = _unread.asStateFlow()

    /** While the app is in front. */
    suspend fun follow() {
        while (true) {
            look()
            delay(NewsDto.EVERY_S.seconds)
        }
    }

    suspend fun look() {
        val news = (repo.get() as? Outcome.Success)?.value ?: return
        _message.value = news.message?.takeIf { it.id != settings.messageSeen() }
        _word.value = news.word?.takeIf { it.id != read }
        _reports.value = news.reports
        _unread.value = news.unread
    }

    /** The list was looked at. */
    fun noticesSeen() {
        _unread.value = 0
    }

    fun forget() {
        _message.value = null
        _word.value = null
        _reports.value = null
        _unread.value = 0
    }

    /** The server forgets it too, so that no other phone of theirs shows it again. */
    suspend fun closeWord() {
        val id = _word.value?.id ?: return
        read = id
        _word.value = null
        repo.wordRead(id)
    }

    fun close() {
        _message.value?.let { settings.seeMessage(it.id) }
        _message.value = null
    }
}
