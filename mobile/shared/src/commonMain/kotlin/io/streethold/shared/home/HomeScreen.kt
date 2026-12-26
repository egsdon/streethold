package io.streethold.shared.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.contracts.api.streets.StreetsStatus
import io.streethold.designsystem.EmptyState
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitRow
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
import io.streethold.shared.calendar.TodayCard
import io.streethold.shared.calendar.TrainingFormat
import io.streethold.shared.calendar.WorkoutState
import io.streethold.shared.calendar.isStrength
import io.streethold.shared.calendar.toDoFirst
import io.streethold.shared.friends.FriendsViewModel
import io.streethold.shared.friends.NoticesBell
import io.streethold.shared.friends.Talk
import io.streethold.shared.plus.PlusBook
import io.streethold.shared.profile.PhotoViewModel
import io.streethold.shared.progress.RecoveryFormat
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.activities_empty_text
import io.streethold.shared.resources.activities_empty_title
import io.streethold.shared.resources.home_first_run
import io.streethold.shared.resources.home_latest
import io.streethold.shared.resources.home_make_plan
import io.streethold.shared.resources.home_open_plan
import io.streethold.shared.resources.home_week_runs
import io.streethold.shared.resources.home_your_plan
import io.streethold.shared.resources.home_your_town
import io.streethold.shared.resources.streets_looking_text
import io.streethold.shared.resources.streets_looking_title
import io.streethold.shared.resources.streets_none_text
import io.streethold.shared.resources.streets_none_title
import io.streethold.shared.town.AlsoRow
import io.streethold.shared.town.CARD_GAP
import io.streethold.shared.town.DrawnTown
import io.streethold.shared.town.SkyWords
import io.streethold.shared.town.TownViewModel
import io.streethold.shared.town.heldWords
import io.streethold.shared.town.toDo
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import io.streethold.shared.ui.loadingPart
import io.streethold.shared.ui.messagePart
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** What Home says of the plan. */
internal sealed interface HomePlan {
    /** Not known yet, or not to be had without a connection: nothing is said. */
    data object Unknown : HomePlan
    /** The way to make one. */
    data object None : HomePlan
    /** [today]'s workouts; the [next] once none of them is left; and how many of the week's runs are [done]. */
    data class Running(val today: List<PlannedWorkout>, val next: PlannedWorkout?, val done: Int, val runs: Int) : HomePlan

    companion object {
        fun of(s: HomeState): HomePlan {
            val week = s.week ?: return Unknown
            val plan = s.currentPlan ?: return None
            val today = s.todayDay?.workouts.orEmpty().toDoFirst(s.today)
            val runs = week.days.flatMap { it.workouts }.filter { it.planId == plan.id && !it.isStrength }
            return Running(today, if (s.toDo == null) s.next else null, runs.count { TrainingFormat.state(it, s.today) == WorkoutState.DONE }, runs.size)
        }
    }
}

/** What the app opens on: the weather, today's workout, your latest activity, and with Plus your town. */
@Composable
fun HomeScreen(
    onOpenActivity: (String) -> Unit,
    onOpenWorkout: (String) -> Unit,
    onOpenPlan: () -> Unit,
    onNewPlan: () -> Unit,
    onOpenTown: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenMe: () -> Unit,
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
    val locked by koinInject<PlusBook>().locked.collectAsStateWithLifecycle()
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
    // The best hour is on the sky already.
    val night = s.recovery?.let { RecoveryFormat.hint(it, s.today) }?.resolve()
    val outside = outsideNow(s)
    val zone = remember(a.timezone) { a.timezone?.let { runCatching { TimeZone.of(it) }.getOrNull() } ?: TimeZone.currentSystemDefault() }

    FitPage(
        sky = true, top = { SkyTop(room = 104.dp) { outside?.let { (now, best) -> Column(Modifier.testTag(TestTags.HOME_WEATHER)) { SkyWords(now, best) } } } },
        bar = {
            Spacer(Modifier.weight(1f))
            NoticesBell(onOpenNotices)
        },
        refreshing = a.syncing && a.activities.isNotEmpty(), onRefresh = ::refresh,
    ) {
        messagePart(a.message, a.messageIsError, runs::dismissMessage)
        words()
        val latestPart = {
            if (latest == null) part(key = "empty") {
                EmptyState(
                    FitIcons.Activity, stringResource(Res.string.activities_empty_title), stringResource(Res.string.activities_empty_text),
                    action = { FitPrimaryButton(stringResource(Res.string.home_first_run), onRecord) },
                )
            } else {
                part(key = "latest-title", top = if (plan == HomePlan.Unknown) 0.dp else 26.dp) { SectionTitle(stringResource(Res.string.home_latest)) }
                part(key = "latest-run") {
                    ActivityCard(
                        latest, me?.displayName.orEmpty(), photo.photo, a.units, ActivityFormat.feedTime(latest.startAt, latest.utcOffsetS, zone, ServerClock.now()), a.trophies[latest.id],
                        friends = f.friends?.cheers?.firstOrNull { it.id == latest.id }, talk = Talk(f, friends, onOpenPerson, onOpenMe),
                        won = a.taken.firstOrNull { it.runId == latest.id }?.areas.orEmpty(),
                    ) { onOpenActivity(latest.id) }
                }
            }
        }
        // One thing to do first: a run, then a plan.
        val first = a.loaded && latest == null
        if (!a.loaded) loadingPart()
        if (first) latestPart()
        if (plan != HomePlan.Unknown) part(key = "plan-title", top = if (first) 26.dp else 0.dp) { SectionTitle(stringResource(Res.string.home_your_plan)) }
        when (plan) {
            HomePlan.Unknown -> Unit
            HomePlan.None -> part(key = "make-plan") {
                val make = Modifier.fillMaxWidth().testTag(TestTags.HOME_PLAN)
                if (first) FitSecondaryButton(stringResource(Res.string.home_make_plan), onNewPlan, make) else FitPrimaryButton(stringResource(Res.string.home_make_plan), onNewPlan, make)
            }
            is HomePlan.Running -> {
                plan.today.firstOrNull()?.let { w -> part(key = "today") { TodayCard(w, s.today, s.units, night, { onOpenWorkout(w.id) }, onRecord) } }
                part(key = "plan", top = if (plan.today.isEmpty()) 0.dp else CARD_GAP) {
                    val others = plan.today.drop(1) + listOfNotNull(plan.next)
                    RowsCard(
                        others.map<PlannedWorkout, @Composable () -> Unit> { w -> { AlsoRow(w, s.today, s.units) { onOpenWorkout(w.id) } } } + {
                            FitRow(if (plan.runs > 0) pluralStringResource(Res.plurals.home_week_runs, plan.runs, plan.done, plan.runs) else stringResource(Res.string.home_open_plan), Modifier.testTag(TestTags.HOME_PLAN), onClick = onOpenPlan)
                        },
                    )
                }
            }
        }
        if (a.loaded && !first) latestPart()
        if (!locked) part(key = "town", top = 26.dp) { TownCard(s.units, onOpenTown) }
    }
}

/** Your streets on a small picture, and how you stand; a touch opens the town. Nothing until something is known of it. */
@Composable
private fun TownCard(units: UnitSystem, onOpen: () -> Unit) {
    val vm = koinViewModel<TownViewModel>()
    val t by vm.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.look()
        onPauseOrDispose { }
    }
    val town = t.town ?: return
    val (title, line) = when {
        t.shape != null -> heldWords(town, units)
        town.status == StreetsStatus.LOOKING -> stringResource(Res.string.streets_looking_title) to stringResource(Res.string.streets_looking_text)
        else -> stringResource(Res.string.streets_none_title) to stringResource(Res.string.streets_none_text)
    }
    Column {
        SectionTitle(stringResource(Res.string.home_your_town))
        // Named as a whole: with only the picture in sight there would be nothing to read out.
        FitCard(Modifier.fillMaxWidth().testTag(TestTags.HOME_TOWN).semantics { contentDescription = listOfNotNull(title, line).joinToString(". ") }, onClick = onOpen, padding = PaddingValues(0.dp)) {
            t.shape?.let { DrawnTown(it, Modifier.fillMaxWidth().height(150.dp)) }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
            }
        }
    }
}
