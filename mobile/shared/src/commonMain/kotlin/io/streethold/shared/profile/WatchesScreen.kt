package io.streethold.shared.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.SectionTitle
import io.streethold.designsystem.SmallNote
import io.streethold.designsystem.part
import io.streethold.shared.health.HealthRow
import io.streethold.shared.health.HealthViewModel
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.health_apple
import io.streethold.shared.resources.health_connect
import io.streethold.shared.resources.record_strap_title
import io.streethold.shared.resources.watches_apple
import io.streethold.shared.resources.watches_connect
import io.streethold.shared.resources.watches_first
import io.streethold.shared.resources.watches_get
import io.streethold.shared.resources.watches_line
import io.streethold.shared.resources.watches_strap
import io.streethold.shared.resources.watches_works_with
import io.streethold.shared.ui.BackButton
import io.streethold.shared.ui.SkyLineText
import io.streethold.shared.ui.SkyTitle
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** A watch, and the [app] of its maker that shares what it measured; null when it needs none. */
internal data class WatchMaker(val watch: String, val app: String?)

/** The makers whose apps are known to share with the phone's health app. Any other that does works as well. */
internal object WatchMakers {
    private val garmin = WatchMaker("Garmin", "Garmin Connect")
    private val polar = WatchMaker("Polar", "Polar Flow")
    private val coros = WatchMaker("COROS", "COROS")
    private val amazfit = WatchMaker("Amazfit", "Zepp")

    /** [garminHere]: Garmin is connected without the health app, in a card of its own. */
    fun of(apple: Boolean, garminHere: Boolean): List<WatchMaker> = (
        if (apple) listOf(WatchMaker("Apple Watch", null), garmin, polar, coros, WatchMaker("Suunto", "Suunto"), amazfit)
        else listOf(garmin, WatchMaker("Samsung Galaxy Watch", "Samsung Health"), WatchMaker("Fitbit, Pixel Watch", "Google Health"), polar, coros, amazfit)
    ).filterNot { garminHere && it == garmin }
}

/** Which watches work and how: Garmin itself where the server can ask it, any other through the phone's health app, and a strap for the pulse. */
@Composable
fun WatchesScreen(onBack: () -> Unit, onSetUpWatch: () -> Unit, onRecord: () -> Unit) {
    val garmin = koinViewModel<GarminViewModel>()
    val garminState by garmin.state.collectAsStateWithLifecycle()
    val intervals = koinViewModel<IntervalsViewModel>()
    val sending by intervals.state.collectAsStateWithLifecycle()
    val health = koinViewModel<HealthViewModel>()
    LifecycleResumeEffect(Unit) {
        garmin.refresh()
        intervals.refresh()
        onPauseOrDispose { }
    }
    val garminHere = garminState.connection?.let { it.configured || it.takesKey } == true
    val title = stringResource(Res.string.watches_connect)
    val line = stringResource(Res.string.watches_line)
    FitPage(sky = true, top = { SkyTop { Column { SkyTitle(title); SkyLineText(line) } } }, bar = { BackButton(onBack) }) {
        if (garminHere) part(key = "garmin") { GarminCard(garmin) }
        part(key = "health", top = if (garminHere) 18.dp else 0.dp) {
            val app = stringResource(if (health.apple) Res.string.health_apple else Res.string.health_connect)
            if (health.available) HealthRow(health) else SmallNote(stringResource(Res.string.watches_get))
            SectionTitle(stringResource(Res.string.watches_works_with), Modifier.padding(top = 22.dp))
            RowsCard(
                WatchMakers.of(health.apple, garminHere).map<WatchMaker, @Composable () -> Unit> { w -> { FitRow(w.watch, remark = w.app ?: stringResource(Res.string.watches_apple), icon = FitIcons.Watch) } },
                Modifier.testTag(TestTags.WATCHES),
            )
            SmallNote(stringResource(Res.string.watches_first, app), Modifier.padding(top = 8.dp))
        }
        part(key = "strap", top = 28.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RowsCard(listOf { FitRow(stringResource(Res.string.record_strap_title), remark = stringResource(Res.string.watches_strap), icon = FitIcons.Heart, onClick = onRecord) })
                if (sending.status?.available == true) WatchSetupRow(sending, onSetUpWatch)
            }
        }
    }
}
