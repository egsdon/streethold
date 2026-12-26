package io.streethold.shared.reminders

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.FitSegments
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.FitSwitchRow
import io.streethold.designsystem.FitWheels
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.SmallNote
import io.streethold.designsystem.WheelColumn
import io.streethold.designsystem.part
import io.streethold.domain.NoteStyle
import io.streethold.domain.RunNewsSettings
import io.streethold.shared.Hours
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.notify_after_run
import io.streethold.shared.resources.notify_after_run_text
import io.streethold.shared.resources.notify_all
import io.streethold.shared.resources.notify_arrivals_name
import io.streethold.shared.resources.notify_follows
import io.streethold.shared.resources.notify_follows_text
import io.streethold.shared.resources.notify_run_days
import io.streethold.shared.resources.notify_run_days_text
import io.streethold.shared.resources.notify_streets
import io.streethold.shared.resources.notify_streets_name
import io.streethold.shared.resources.notify_streets_text
import io.streethold.shared.resources.notify_style_funny
import io.streethold.shared.resources.notify_style_plain
import io.streethold.shared.resources.notify_style_plain_text
import io.streethold.shared.resources.notify_style_roast
import io.streethold.shared.resources.pick_use
import io.streethold.shared.resources.plan_remind
import io.streethold.shared.resources.reminder_denied
import io.streethold.shared.resources.reminder_heading
import io.streethold.shared.resources.reminder_note
import io.streethold.shared.resources.reminder_time
import io.streethold.shared.resources.wheel_half
import io.streethold.shared.resources.wheel_hours
import io.streethold.shared.resources.wheel_minutes
import io.streethold.shared.ui.BackButton
import io.streethold.shared.ui.SkyTitle
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Every notification with one switch, and while that is on, each kind: run days (and when), your runs, followers and your streets. */
@Composable
fun NotificationsScreen(onBack: () -> Unit) {
    FitPage(sky = true, top = { SkyTop { SkyTitle(stringResource(Res.string.reminder_heading)) } }, bar = { BackButton(onBack) }) {
        part(key = "notifications") { Notifications() }
    }
}

@Composable
private fun Notifications(vm: ReminderViewModel = koinViewModel()) {
    val r by vm.state.collectAsStateWithLifecycle()
    val news by vm.news.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // What to turn on once the phone allows it.
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    LifecycleResumeEffect(Unit) {
        vm.read()
        onPauseOrDispose { }
    }
    val ask = rememberAskToNotify { allowed ->
        denied = !allowed
        if (allowed) asking?.invoke()
        asking = null
    }
    fun toggle(on: Boolean, turnOn: () -> Unit, turnOff: () -> Unit) = if (on) { asking = turnOn; ask() } else turnOff()
    Column {
        RowsCard(listOf { FitSwitchRow(stringResource(Res.string.notify_all), news.all, { on -> toggle(on, { vm.setAll(true) }, { vm.setAll(false) }) }, Modifier.testTag(TestTags.NOTIFY_ALL)) })
        AnimatedVisibility(news.all) {
            Column(Modifier.padding(top = 24.dp)) {
                RowsCard(
                    listOfNotNull(
                        { FitSwitchRow(stringResource(Res.string.notify_run_days), r.on || news.skipped, { on -> toggle(on, { vm.setOn(true) }, { vm.setOn(false) }) }, Modifier.testTag(TestTags.NOTIFY_RUN_DAYS), remark = stringResource(Res.string.notify_run_days_text)) },
                        if (r.on) ({ FitRow(stringResource(Res.string.reminder_time), value = clockText(r.minuteOfDay), onClick = { picking = true }) }) else null,
                        { FitSwitchRow(stringResource(Res.string.notify_after_run), news.afterRun || news.weekly, { on -> toggle(on, { vm.setAfterRun(true) }, { vm.setAfterRun(false) }) }, Modifier.testTag(TestTags.NOTIFY_AFTER_RUN), remark = stringResource(Res.string.notify_after_run_text)) },
                        { FitSwitchRow(stringResource(Res.string.notify_follows), news.follows, { on -> toggle(on, { vm.setFollows(true) }, { vm.setFollows(false) }) }, Modifier.testTag(TestTags.NOTIFY_FOLLOWS), remark = stringResource(Res.string.notify_follows_text)) },
                        { FitSwitchRow(stringResource(Res.string.notify_streets), news.streets, { on -> toggle(on, { vm.setStreets(true) }, { vm.setStreets(false) }) }, Modifier.testTag(TestTags.NOTIFY_STREETS), remark = stringResource(Res.string.notify_streets_text)) },
                    ),
                )
                val styles = listOf(
                    NoteStyle.PLAIN to stringResource(Res.string.notify_style_plain),
                    NoteStyle.FUNNY to stringResource(Res.string.notify_style_funny),
                    NoteStyle.ROAST to stringResource(Res.string.notify_style_roast),
                )
                if (r.on || news.afterRun || news.weekly || news.skipped) FitCard(Modifier.padding(top = 10.dp)) {
                    FitSegments(styles, news.style, vm::setStyle, Modifier.fillMaxWidth().testTag(TestTags.NOTIFY_STYLE), container = FitColors.Raised)
                    // How that sounds.
                    Text(Jokes.morning(news.style, SAMPLE)?.resolve() ?: stringResource(Res.string.notify_style_plain_text), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
                }
            }
        }
        if (denied || news.all) SmallNote(stringResource(if (denied) Res.string.reminder_denied else Res.string.reminder_note), Modifier.padding(top = 10.dp))
    }
    if (picking) TimeOfDaySheet(r.minuteOfDay, vm::setTime) { picking = false }
}

/** Offers the reminder of run days, where a plan was just made; nothing when it was on already. */
@Composable
internal fun RunDayReminderRow(modifier: Modifier = Modifier, vm: ReminderViewModel = koinViewModel()) {
    val r by vm.state.collectAsStateWithLifecycle()
    val news by vm.news.collectAsStateWithLifecycle()
    // It stays while it is being switched on.
    if (!remember { vm.read(); !vm.state.value.on || !vm.news.value.all }) return
    var denied by remember { mutableStateOf(false) }
    val ask = rememberAskToNotify { allowed -> denied = !allowed; if (allowed) vm.setOn(true) }
    RowsCard(
        listOf {
            FitSwitchRow(
                stringResource(Res.string.plan_remind), r.on && news.all, { on -> if (on) ask() else vm.setOn(false) }, Modifier.testTag(TestTags.NOTIFY_RUN_DAYS),
                remark = if (denied) stringResource(Res.string.reminder_denied) else clockText(r.minuteOfDay),
            )
        },
        modifier,
    )
}

/** Asks the phone, once, to allow the notes about followers, which are on by themselves; refused, all are off. */
@Composable
internal fun AskAboutFollowers(vm: ReminderViewModel = koinViewModel()) {
    val ask = rememberAskToNotify { allowed -> if (!allowed) vm.setAll(false) }
    LaunchedEffect(Unit) { if (vm.followsToAsk()) ask() }
}

/** Offers the note about a run that came in, where one just did; nothing once it is on. */
@Composable
internal fun ArrivalNoteRow(modifier: Modifier = Modifier, vm: ReminderViewModel = koinViewModel()) {
    // It stays while it is being switched on.
    val offered = remember { vm.read(); !vm.news.value.heard().afterRun }
    if (offered) NoteRow(stringResource(Res.string.notify_arrivals_name), { it.afterRun }, vm::setAfterRun, TestTags.NOTIFY_AFTER_RUN, modifier, vm, card = false)
}

/** Switches the note about a street taken on or off, beside those who can take them. */
@Composable
internal fun StreetNoteRow(modifier: Modifier = Modifier, vm: ReminderViewModel = koinViewModel()) =
    NoteRow(stringResource(Res.string.notify_streets_name), { it.streets }, vm::setStreets, TestTags.NOTIFY_STREETS, modifier, vm)

@Composable
private fun NoteRow(title: String, on: (RunNewsSettings) -> Boolean, set: (Boolean) -> Unit, tag: String, modifier: Modifier, vm: ReminderViewModel, card: Boolean = true) {
    val news by vm.news.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val ask = rememberAskToNotify { allowed -> denied = !allowed; if (allowed) set(true) }
    LifecycleResumeEffect(Unit) {
        vm.read()
        onPauseOrDispose { }
    }
    val row: @Composable (Modifier) -> Unit = {
        FitSwitchRow(
            title, on(news.heard()), { turn -> if (turn) ask() else { denied = false; set(false) } }, it.testTag(tag),
            remark = if (denied) stringResource(Res.string.reminder_denied) else null,
        )
    }
    if (card) RowsCard(listOf { row(Modifier) }, modifier) else row(modifier)
}

private const val SAMPLE = 2

/** Hours and minutes on wheels, minutes in fives unless the time set is between them. */
@Composable
private fun TimeOfDaySheet(value: Int, onUse: (Int) -> Unit, onDismiss: () -> Unit) {
    var minute by remember { mutableIntStateOf(value) }
    val shown = clockText(minute)
    FitSheet(
        title = stringResource(Res.string.reminder_time),
        subtitle = shown,
        onDismiss = onDismiss,
        draggable = false,
        buttons = { sheet -> FitPrimaryButton(stringResource(Res.string.pick_use, shown), { sheet.close { onUse(minute) } }, Modifier.weight(1f).testTag(TestTags.PICK_USE)) },
    ) {
        ClockWheels(minute) { minute = it }
    }
}

/** A time of day, in minutes since midnight, to five of them. */
@Composable
internal fun ClockWheels(minute: Int, onChange: (Int) -> Unit) {
    val minutes = remember { ((0..55 step 5) + minute % 60).distinct().sorted() }
    val hour = minute / 60
    val minuteWheel = WheelColumn(stringResource(Res.string.wheel_minutes), minutes.map { "$it".padStart(2, '0') }, minutes.indexOf(minute % 60).coerceAtLeast(0), null, 56.dp) { onChange(hour * 60 + minutes[it]) }
    FitWheels(
        if (Hours.twentyFour) listOf(
            WheelColumn(stringResource(Res.string.wheel_hours), (0..23).map { "$it".padStart(2, '0') }, hour, null, 56.dp) { onChange(it * 60 + minute % 60) },
            minuteWheel,
        ) else listOf(
            WheelColumn(stringResource(Res.string.wheel_hours), (0..11).map { "${Hours.ofTwelve(it)}" }, hour % 12, null, 56.dp) { onChange((hour / 12 * 12 + it) * 60 + minute % 60) },
            minuteWheel,
            WheelColumn(stringResource(Res.string.wheel_half), listOf(Hours.AM, Hours.PM), hour / 12, null, 56.dp) { onChange((it * 12 + hour % 12) * 60 + minute % 60) },
        ),
    )
}
