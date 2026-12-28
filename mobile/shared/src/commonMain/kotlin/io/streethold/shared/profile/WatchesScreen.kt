package io.streethold.shared.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.FitSecondaryButton
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.SectionTitle
import io.streethold.designsystem.part
import io.streethold.shared.health.HealthRow
import io.streethold.shared.health.HealthViewModel
import io.streethold.shared.health.rememberHealthAccess
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.garmin_connect
import io.streethold.shared.resources.health_apple
import io.streethold.shared.resources.health_connect
import io.streethold.shared.resources.health_text
import io.streethold.shared.resources.record_strap_title
import io.streethold.shared.resources.watches_allow
import io.streethold.shared.resources.watches_connect
import io.streethold.shared.resources.watches_get
import io.streethold.shared.resources.watches_get_app
import io.streethold.shared.resources.watches_get_text
import io.streethold.shared.resources.watches_line
import io.streethold.shared.resources.watches_open_play
import io.streethold.shared.resources.watches_share
import io.streethold.shared.resources.watches_share_text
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
internal data class WatchMaker(val watch: String, val app: String?, private val play: String? = null, private val appStore: String? = null) {
    /** Where that app is had, or opened, on this phone. */
    fun link(apple: Boolean): String? = if (apple) appStore?.let { "https://apps.apple.com/app/id$it" } else play?.let(::googlePlay)
}

private fun googlePlay(app: String) = "https://play.google.com/store/apps/details?id=$app"

/** The makers whose apps are known to share with the phone's health app. Any other that does works as well. */
internal object WatchMakers {
    private val garmin = WatchMaker("Garmin", "Garmin Connect", "com.garmin.android.apps.connectmobile", "583446403")
    private val polar = WatchMaker("Polar", "Polar Flow", "fi.polar.polarflow", "717172678")
    private val coros = WatchMaker("COROS", "COROS", "com.yf.smart.coros.dist", "1277625343")
    private val amazfit = WatchMaker("Amazfit", "Zepp", "com.huami.watch.hmwatchmanager", "1127269366")
    private val samsung = WatchMaker("Samsung Galaxy Watch", "Samsung Health", play = "com.sec.android.app.shealth")
    private val fitbit = WatchMaker("Fitbit, Pixel Watch", "Google Health", play = "com.fitbit.FitbitMobile")
    private val suunto = WatchMaker("Suunto", "Suunto", appStore = "1230327951")

    /** Health Connect, on Android phones that came without it. */
    val healthConnect = googlePlay("com.google.android.apps.healthdata")

    /** [garminHere]: Garmin is connected without the health app, in a card of its own. */
    fun of(apple: Boolean, garminHere: Boolean): List<WatchMaker> =
        (if (apple) listOf(WatchMaker("Apple Watch", null), garmin, polar, coros, suunto, amazfit) else listOf(garmin, samsung, fitbit, polar, coros, amazfit))
            .filterNot { garminHere && it == garmin }
}

/** What there is to do before a watch's numbers come in. */
internal enum class WatchStep { GET_HEALTH, SHARE, ALLOW }

/** [healthHere]: the phone has its health app already. */
internal fun WatchMaker.steps(healthHere: Boolean): List<WatchStep> =
    WatchStep.entries.filter { (it != WatchStep.GET_HEALTH || !healthHere) && (it != WatchStep.SHARE || app != null) }

/** Whether it is sure to be done. What the watch's own app shares can't be seen from here. */
internal fun WatchStep.isDone(healthHere: Boolean, on: Boolean): Boolean = when (this) {
    WatchStep.GET_HEALTH -> healthHere
    WatchStep.SHARE -> false
    WatchStep.ALLOW -> on
}

/** Which watches work and how: Garmin itself where the server can ask it, any other through the phone's health app, step by step, and a strap for the pulse. */
@Composable
fun WatchesScreen(onBack: () -> Unit, onSetUpWatch: () -> Unit, onRecord: () -> Unit) {
    val garmin = koinViewModel<GarminViewModel>()
    val garminState by garmin.state.collectAsStateWithLifecycle()
    val intervals = koinViewModel<IntervalsViewModel>()
    val sending by intervals.state.collectAsStateWithLifecycle()
    val health = koinViewModel<HealthViewModel>()
    // Looked at again on coming back from the store.
    var healthHere by remember { mutableStateOf(health.available) }
    var chosen by remember { mutableStateOf<WatchMaker?>(null) }
    val links = LocalUriHandler.current
    val open: (String) -> Unit = { url -> runCatching { links.openUri(url) } }
    LifecycleResumeEffect(Unit) {
        garmin.refresh()
        intervals.refresh()
        healthHere = health.available
        onPauseOrDispose { }
    }
    val garminHere = garminState.connection?.let { it.configured || it.takesKey } == true
    val title = stringResource(Res.string.watches_connect)
    val line = stringResource(Res.string.watches_line)
    chosen?.let { WatchSheet(it, health, healthHere, open) { chosen = null } }
    FitPage(sky = true, top = { SkyTop { Column { SkyTitle(title); SkyLineText(line) } } }, bar = { BackButton(onBack) }) {
        if (garminHere) part(key = "garmin") { GarminCard(garmin) }
        part(key = "health", top = if (garminHere) 18.dp else 0.dp) {
            if (healthHere) HealthRow(health) else if (!health.apple) {
                RowsCard(listOf { FitRow(stringResource(Res.string.watches_get), Modifier.testTag(TestTags.GET_HEALTH), remark = stringResource(Res.string.watches_get_text), onClick = { open(WatchMakers.healthConnect) }) })
            }
            SectionTitle(stringResource(Res.string.watches_works_with), Modifier.padding(top = 22.dp))
            RowsCard(
                WatchMakers.of(health.apple, garminHere).map<WatchMaker, @Composable () -> Unit> { w ->
                    { FitRow(w.watch, Modifier.testTag(TestTags.watch(w.watch)), remark = w.app, onClick = { chosen = w }, icon = FitIcons.Watch) }
                },
                Modifier.testTag(TestTags.WATCHES),
            )
        }
        part(key = "strap", top = 28.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RowsCard(listOf { FitRow(stringResource(Res.string.record_strap_title), remark = stringResource(Res.string.watches_strap), icon = FitIcons.Heart, onClick = onRecord) })
                if (sending.status?.available == true) WatchSetupRow(sending, onSetUpWatch)
            }
        }
    }
}

/** The way from [w] to its numbers in the app, one step after the other. */
@Composable
private fun WatchSheet(w: WatchMaker, health: HealthViewModel, healthHere: Boolean, open: (String) -> Unit, onDismiss: () -> Unit) {
    val on by health.on.collectAsStateWithLifecycle()
    val s by health.state.collectAsStateWithLifecycle()
    val ask = rememberHealthAccess(health::allowed)
    val app = stringResource(if (health.apple) Res.string.health_apple else Res.string.health_connect)
    // A step done meanwhile stays, with its tick.
    val steps = remember(w) { w.steps(healthHere) }
    FitSheet(w.watch, onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            steps.forEachIndexed { i, step ->
                val done = step.isDone(healthHere, on)
                when (step) {
                    WatchStep.GET_HEALTH -> Step(i + 1, done, stringResource(Res.string.watches_get), stringResource(Res.string.watches_get_text), if (done) null else {
                        { FitPrimaryButton(stringResource(Res.string.watches_open_play), { open(WatchMakers.healthConnect) }, Modifier.fillMaxWidth()) }
                    }, FitColors.Field)
                    WatchStep.SHARE -> Step(i + 1, done, stringResource(Res.string.watches_share), stringResource(Res.string.watches_share_text, w.app.orEmpty(), app), w.link(health.apple)?.let { link ->
                        { FitSecondaryButton(stringResource(Res.string.watches_get_app, w.app.orEmpty()), { open(link) }, Modifier.fillMaxWidth()) }
                    }, FitColors.Field)
                    WatchStep.ALLOW -> Step(i + 1, done, stringResource(Res.string.watches_allow), s.problem?.resolve() ?: stringResource(Res.string.health_text), if (done) null else {
                        { FitPrimaryButton(stringResource(Res.string.garmin_connect), ask, Modifier.fillMaxWidth().testTag(TestTags.WATCH_ALLOW), enabled = healthHere, loading = s.busy) }
                    }, FitColors.Field)
                }
            }
        }
    }
}
