package io.streethold.shared.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.streethold.domain.MorningReminder
import io.streethold.domain.NoteStyle
import io.streethold.domain.ReminderSettings
import io.streethold.domain.RunNewsSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The notifications: saved on the phone at once, and the scheduled ones set again to match. */
class ReminderViewModel(private val settings: ReminderSettings, private val reminders: MorningReminders) : ViewModel() {
    private val _state = MutableStateFlow(settings.read())
    val state: StateFlow<MorningReminder> = _state.asStateFlow()
    private val _news = MutableStateFlow(settings.readNews())
    val news: StateFlow<RunNewsSettings> = _news.asStateFlow()

    /** They are switched on more than one page. */
    fun read() {
        _state.value = settings.read()
        _news.value = settings.readNews()
    }

    fun setAll(on: Boolean) = saveNews { copy(all = on) }

    /** One switched on elsewhere while all were off: only that one comes back. */
    private fun wake() {
        if (settings.readNews().all) return
        save { copy(on = false) }
        saveNews { heard().copy(all = true) }
    }

    /** The morning of a run day, and the evening when it is still to do. */
    fun setOn(on: Boolean) {
        if (on) wake()
        save { copy(on = on) }
        saveNews { copy(skipped = on) }
    }

    fun setTime(minuteOfDay: Int) = save { copy(minuteOfDay = minuteOfDay.coerceIn(0, 24 * 60 - 1)) }

    /** Each run that comes in, and the week on Monday. */
    fun setAfterRun(on: Boolean) {
        if (on) wake()
        saveNews { copy(afterRun = on, weekly = on) }
    }

    fun setStreets(on: Boolean) {
        if (on) wake()
        saveNews { copy(streets = on) }
    }

    fun setFollows(on: Boolean) = saveNews { copy(follows = on) }

    /** True the first time only. */
    fun followsToAsk(): Boolean = (settings.readNews().heard().follows && !settings.followsAsked()).also { settings.askFollows(true) }

    fun setStyle(style: NoteStyle) = saveNews { copy(style = style) }

    private fun save(block: MorningReminder.() -> MorningReminder) {
        _state.value = settings.read().block()
        settings.save(_state.value)
        viewModelScope.launch { reminders.refreshQuietly() }
    }

    private fun saveNews(block: RunNewsSettings.() -> RunNewsSettings) {
        _news.value = settings.readNews().block()
        settings.saveNews(_news.value)
        viewModelScope.launch { reminders.refreshQuietly() }
    }
}
