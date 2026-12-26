package io.streethold.shared.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.designsystem.EmptyState
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitSecondaryButton
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.SectionTitle
import io.streethold.designsystem.part
import io.streethold.domain.PlannedWorkout
import io.streethold.domain.ProfileRepository
import io.streethold.domain.ServerClock
import io.streethold.shared.activities.ActivitiesViewModel
import io.streethold.shared.activities.ActivityCard
import io.streethold.shared.activities.ActivityFormat
import io.streethold.shared.calendar.PlanCard
import io.streethold.shared.calendar.TodayCard
import io.streethold.shared.calendar.toDoFirst
import io.streethold.shared.friends.CommentsSheet
import io.streethold.shared.friends.FriendsViewModel
import io.streethold.shared.friends.NoticesBell
import io.streethold.shared.friends.Said
import io.streethold.shared.profile.PhotoViewModel
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.activities_empty_text
import io.streethold.shared.resources.activities_empty_title
import io.streethold.shared.resources.home_first_run
import io.streethold.shared.resources.home_latest
import io.streethold.shared.resources.home_make_plan
import io.streethold.shared.resources.home_your_plan
import io.streethold.shared.town.AlsoRow
import io.streethold.shared.town.CARD_GAP
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import io.streethold.shared.ui.loadingPart
import io.streethold.shared.ui.messagePart
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** What Home says of the plan. */
internal sealed interface HomePlan {
    /** Not known yet, or not to be had without a connection: nothing is said. */
    data object Unknown : HomePlan
    /** The way to make one. */
    data object None : HomePlan
    /** [today]'s workouts, or on a day without one the [next]. */
    data class Running(val today: List<PlannedWorkout>, val next: PlannedWorkout?) : HomePlan

    companion object {
        fun of(s: HomeState): HomePlan = when {
            s.week == null -> Unknown
            s.currentPlan == null -> None
            else -> s.todayDay?.workouts.orEmpty().toDoFirst(s.today).let { Running(it, if (it.isEmpty()) s.next else null) }
        }
    }
}

/** What the app opens on: your latest activity, and your plan below it. */
@Composable
fun HomeScreen(
    onOpenActivity: (String) -> Unit,
    onOpenWorkout: (String) -> Unit,
    onOpenPlan: (String) -> Unit,
    onNewPlan: () -> Unit,
    onRecord: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNotices: () -> Unit,
) {
    val days = koinViewModel<HomeViewModel>()
    val s by days.state.collectAsStateWithLifecycle()
    val runs = koinViewModel<ActivitiesViewModel>()
    val a by runs.state.collectAsStateWithLifecycle()
    val friends = koinViewModel<FriendsViewModel>()
    val f by friends.state.collectAsStateWithLifecycle()
    val me by koinInject<ProfileRepository>().let { repo -> remember(repo) { repo.observe() } }.collectAsStateWithLifecycle(null)
    val photo by koinViewModel<PhotoViewModel>().state.collectAsStateWithLifecycle()
    var talk by rememberSaveable { mutableStateOf<String?>(null) }
    fun refresh() {
        days.refresh()
        runs.sync()
        friends.refresh()
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    val words = firstWords(s, onOpenSettings)
    val latest = a.activities.firstOrNull { !it.hidden }
    val plan = remember(s) { HomePlan.of(s) }
    val hint = todayHint(s, (plan as? HomePlan.Running)?.today?.firstOrNull())
    val zone = remember(a.timezone) { a.timezone?.let { runCatching { TimeZone.of(it) }.getOrNull() } ?: TimeZone.currentSystemDefault() }

    FitPage(
        sky = true, top = { SkyTop(room = 104.dp) },
        bar = {
            Spacer(Modifier.weight(1f))
            NoticesBell(onOpenNotices)
        },
        refreshing = a.syncing && a.activities.isNotEmpty(), onRefresh = ::refresh,
    ) {
        messagePart(a.message, a.messageIsError, runs::dismissMessage)
        words()
        when {
            !a.loaded -> loadingPart()
            latest == null -> part(key = "empty") {
                EmptyState(
                    FitIcons.Activity, stringResource(Res.string.activities_empty_title), stringResource(Res.string.activities_empty_text),
                    action = { FitPrimaryButton(stringResource(Res.string.home_first_run), onRecord) },
                )
            }
            else -> {
                part(key = "latest-title") { SectionTitle(stringResource(Res.string.home_latest)) }
                part(key = "latest-run") {
                    ActivityCard(
                        latest, me?.displayName.orEmpty(), photo.photo, a.units, ActivityFormat.feedTime(latest.startAt, latest.utcOffsetS, zone, ServerClock.now()), a.trophies[latest.id],
                        friends = f.friends?.cheers?.firstOrNull { it.id == latest.id }, onTalk = { talk = latest.id },
                        won = a.taken.firstOrNull { it.runId == latest.id }?.areas.orEmpty(),
                    ) { onOpenActivity(latest.id) }
                }
            }
        }
        if (plan != HomePlan.Unknown) part(key = "plan-title", top = 26.dp) { SectionTitle(stringResource(Res.string.home_your_plan)) }
        when (plan) {
            HomePlan.Unknown -> Unit
            HomePlan.None -> part(key = "make-plan") {
                val make = Modifier.fillMaxWidth().testTag(TestTags.HOME_PLAN)
                // One thing to do first: a run, then a plan.
                if (latest == null) FitSecondaryButton(stringResource(Res.string.home_make_plan), onNewPlan, make) else FitPrimaryButton(stringResource(Res.string.home_make_plan), onNewPlan, make)
            }
            is HomePlan.Running -> {
                plan.today.firstOrNull()?.let { w -> part(key = "today") { TodayCard(w, s.today, s.units, hint, { onOpenWorkout(w.id) }, onRecord) } }
                val rest = plan.today.drop(1) + listOfNotNull(plan.next)
                if (rest.isNotEmpty()) part(key = "also", top = if (plan.today.isEmpty()) 0.dp else CARD_GAP) { RowsCard(rest.map { w -> { AlsoRow(w, s.today, s.units) { onOpenWorkout(w.id) } } }) }
                val current = s.currentPlan
                val week = s.week
                if (current != null && week != null) part(key = "plan", top = if (plan.today.isEmpty() && rest.isEmpty()) 0.dp else CARD_GAP) { PlanCard(current, week, s.today, onOpenPlan) }
            }
        }
    }
    talk?.let { run -> CommentsSheet(run, Said.under(run, emptyList(), f.friends), f, friends) { talk = null } }
}
