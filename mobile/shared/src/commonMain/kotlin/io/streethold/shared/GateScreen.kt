package io.streethold.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.part
import io.streethold.domain.Closed
import io.streethold.domain.ServerClock
import io.streethold.shared.home.HomeNews
import io.streethold.shared.profile.DeleteAccount
import io.streethold.shared.profile.ExportAsk
import io.streethold.shared.profile.ProfileViewModel
import io.streethold.shared.profile.SignOut
import io.streethold.shared.profile.rememberFileSaver
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.gate_banned
import io.streethold.shared.resources.gate_days
import io.streethold.shared.resources.gate_forever
import io.streethold.shared.resources.gate_hours
import io.streethold.shared.resources.gate_paused
import io.streethold.shared.resources.gate_paused_text
import io.streethold.shared.resources.gate_until
import io.streethold.shared.resources.gate_why
import io.streethold.shared.resources.profile_delete_account
import io.streethold.shared.resources.profile_export_title
import io.streethold.shared.resources.profile_preparing
import io.streethold.shared.ui.SkyTitle
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import kotlin.math.ceil
import kotlin.time.Instant
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** How much of a ban is left: "5 days left", and in its last day the hours. A begun one counts whole. */
internal fun banLeft(left: Duration): UiText {
    val hours = ceil(left.toDouble(DurationUnit.HOURS)).toInt().coerceAtLeast(1)
    return if (hours > 24) UiText.Counted(Res.plurals.gate_days, (hours + 23) / 24) else UiText.Counted(Res.plurals.gate_hours, hours)
}

/** In place of the whole app while the server lets this account do nothing: why, and for how long. Their data and the way out stay theirs. */
@Composable
internal fun GateScreen(why: Closed) {
    // Asked again while it shows: the app comes back by itself.
    val news = koinInject<HomeNews>()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(news, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { news.follow() } }
    val vm = koinViewModel<ProfileViewModel>()
    val s by vm.state.collectAsStateWithLifecycle()
    val d = s.data
    val save = rememberFileSaver(onDone = vm::exportHandled)
    LaunchedEffect(d.export) { d.export?.let(save) }

    val banned = why as? Closed.Banned
    val until = banned?.until
    val title = stringResource(if (banned != null) Res.string.gate_banned else Res.string.gate_paused)
    val line = when {
        banned == null -> stringResource(Res.string.gate_paused_text)
        until == null -> stringResource(Res.string.gate_forever)
        else -> banLeft(until - ServerClock.now()).resolve()
    }
    FitPage(sky = true, top = { SkyTop { SkyTitle(title, line, Modifier.testTag(TestTags.GATE)) } }, bar = { }) {
        val reason = banned?.reason
        if (reason != null || until != null) part(key = "why") {
            FitCard {
                if (reason != null) {
                    Text(stringResource(Res.string.gate_why), style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
                    Text(reason, style = MaterialTheme.typography.titleMedium)
                }
                if (until != null) Text(
                    stringResource(Res.string.gate_until, moment(until)), Modifier.padding(top = if (reason != null) 10.dp else 0.dp),
                    style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted,
                )
            }
        }
        if (banned != null) part(key = "data", top = 28.dp) {
            RowsCard(
                listOf(
                    {
                        FitRow(
                            stringResource(Res.string.profile_export_title), remark = if (d.exporting) stringResource(Res.string.profile_preparing) else d.exportMessage?.resolve(),
                            onClick = vm::askExport, enabled = !d.exporting && d.export == null,
                        )
                    },
                    { FitRow(stringResource(Res.string.profile_delete_account), onClick = vm::openDelete, titleColor = MaterialTheme.colorScheme.error) },
                ),
            )
        }
        part(key = "sign-out", top = 28.dp) { SignOut(vm) }
    }
    if (d.exportAsked) ExportAsk(vm)
    if (d.deleteOpen) DeleteAccount(d, vm)
}

@Composable
private fun moment(at: Instant): String = at.toLocalDateTime(TimeZone.currentSystemDefault()).let { "${Dates.dayMonthYear(it.date).resolve()}, ${Hours.time(it.hour, it.minute)}" }
