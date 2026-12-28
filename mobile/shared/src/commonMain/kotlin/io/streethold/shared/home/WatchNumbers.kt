package io.streethold.shared.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.integration.IntegrationStatus
import io.streethold.contracts.api.progress.ProgressDto
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitSecondaryButton
import io.streethold.designsystem.SectionTitle
import io.streethold.designsystem.part
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.home_no_data
import io.streethold.shared.resources.home_no_data_text
import io.streethold.shared.resources.home_watch
import io.streethold.shared.resources.home_watch_waits
import io.streethold.shared.resources.watches_connect
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource

/** What Home says of the watch. */
internal sealed interface WatchNumbers {
    /** Not read yet, or not to be had without a connection: nothing is said. */
    data object Unknown : WatchNumbers

    /** No number at all; [connected] when there is a watch or health app they will come from. */
    data class None(val connected: Boolean) : WatchNumbers

    data class Found(val progress: ProgressDto, val cards: List<InsightCard>) : WatchNumbers

    companion object {
        /** What changes from day to day; a week's minutes and VO2max are under your stats. */
        private val DAILY = setOf(Insight.SLEEP, Insight.HRV, Insight.BATTERY, Insight.RESTING, Insight.STRESS, Insight.STEPS)

        /** [health]: whether the phone's health app is switched on. */
        fun of(s: HomeState, health: Boolean): WatchNumbers {
            val p = s.progress ?: return Unknown
            val cards = Insights.of(p, s.today).filter { it.insight in DAILY }
            if (cards.isNotEmpty()) return Found(p, cards)
            val garmin = s.garmin ?: return if (health) None(connected = true) else Unknown
            return None(connected = health || garmin.status == IntegrationStatus.CONNECTED && garmin.capabilities.activityImport)
        }
    }
}

/** Last night and today as the watch measured them, or the way to connect one. */
internal fun LazyListScope.watchParts(w: WatchNumbers, onConnect: () -> Unit) {
    if (w == WatchNumbers.Unknown) return
    part(key = "watch-title", top = 26.dp) { SectionTitle(stringResource(Res.string.home_watch)) }
    part(key = "watch") {
        when (w) {
            WatchNumbers.Unknown -> Unit
            is WatchNumbers.Found -> InsightGrid(w.progress, w.cards)
            is WatchNumbers.None -> FitCard(Modifier.fillMaxWidth().testTag(TestTags.HOME_NO_WATCH)) {
                Text(stringResource(Res.string.home_no_data), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (w.connected) Res.string.home_watch_waits else Res.string.home_no_data_text), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
                if (!w.connected) FitSecondaryButton(stringResource(Res.string.watches_connect), onConnect, Modifier.fillMaxWidth().padding(top = 14.dp).testTag(TestTags.CONNECT_WATCH), container = FitColors.Raised)
            }
        }
    }
}
