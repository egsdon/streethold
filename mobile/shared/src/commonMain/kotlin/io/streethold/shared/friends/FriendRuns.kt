package io.streethold.shared.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import io.streethold.shared.activities.RunBests
import io.streethold.shared.activities.PaceColor
import io.streethold.contracts.api.friends.LikerDto
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.friends.CheeredRunDto
import io.streethold.contracts.api.friends.FriendRunDto
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitChip
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.SmallNote
import io.streethold.designsystem.StatGrid
import io.streethold.designsystem.StatValue
import io.streethold.shared.UiText
import io.streethold.shared.activities.ActivityFormat
import io.streethold.shared.activities.FeedWho
import io.streethold.shared.activities.RunMap
import io.streethold.shared.activities.rememberRoute
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.detail_distance
import io.streethold.shared.resources.detail_time
import io.streethold.shared.resources.friends_cheer
import io.streethold.shared.resources.friends_likes
import io.streethold.shared.resources.friends_likes_rest
import io.streethold.shared.resources.friends_race
import io.streethold.shared.resources.friends_say
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A friend's run in the feed: who, when, its numbers, and what friends say to it. [own]: it is yours, seen on your own page. */
@Composable
internal fun FriendRunCard(run: FriendRunDto, units: UnitSystem, over: UiText, talk: Talk, own: Boolean = false, talking: Boolean = false, onWho: (() -> Unit)? = null) {
    val open = rememberCommentsOpen(run.id, talking)
    val busy = talk.s.busy
    // Once something was said here, the friends know of it before the page does.
    val comments = remember(run, talk.s.friends) { talk.s.friends?.runs?.firstOrNull { it.id == run.id }?.comments ?: run.comments }
    val route = rememberRoute(run.line)
    val meters = run.distanceM?.takeIf { it > 0 }
    val seconds = run.movingS?.takeIf { it > 0 }
    val pace = (if (meters == null || seconds == null) null else PaceColor.of(Sport.RUNNING, meters / seconds)) ?: FitColors.Accent
    FitCard(Modifier.fillMaxWidth().testTag(TestTags.FRIEND_RUN), padding = PaddingValues(0.dp), color = FitColors.Top) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp)) {
            FeedWho(run.name, personPhoto(run.by, run.photo), over, onWho)
            RunBests(run.bests, units, Modifier.padding(top = 12.dp))
            StatGrid(
                listOfNotNull(
                    ActivityFormat.ran(meters, units)?.let { StatValue(it.resolve(), stringResource(Res.string.detail_distance)) },
                    ActivityFormat.duration(seconds)?.let { StatValue(it, stringResource(Res.string.detail_time)) },
                    if (meters == null || seconds == null) null
                    else ActivityFormat.paceOrSpeedNumber(Sport.RUNNING, meters / seconds, units)?.let { StatValue(it.resolve(), ActivityFormat.paceOrSpeedUnit(Sport.RUNNING, units).resolve(), color = pace) },
                ),
                Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleLarge,
            )
        }
        if (route != null) RunMap(route, Modifier.padding(top = 16.dp).fillMaxWidth().height(180.dp), whole = false, color = pace)
        // The icons stand under the text above them; what can be touched is larger.
        Row(Modifier.fillMaxWidth().padding(start = 7.dp, end = 18.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTouch(
                if (run.cheered) FitIcons.HeartFull else FitIcons.Heart, stringResource(Res.string.friends_cheer), { talk.vm.cheer(run) },
                Modifier.semantics { selected = run.cheered }.testTag(TestTags.CHEER), tint = if (run.cheered) FitColors.Accent else FitColors.White, enabled = !busy,
            )
            // The heart is yours; the pictures and the number tell whose the others are.
            if (run.cheers > 0) Likes(run.cheers, run.likers, { talk.vm.likers(run.id, run.cheers) }, Modifier.padding(end = 6.dp))
            IconTouch(FitIcons.Comment, stringResource(Res.string.friends_say), open::write, Modifier.testTag(TestTags.COMMENT))
            Spacer(Modifier.weight(1f))
            if (run.canRace) FitChip(stringResource(Res.string.friends_race), false, { talk.vm.race(run) }, Modifier.testTag(TestTags.RACE_FRIEND), enabled = !busy)
        }
        RunComments(run.id, Said(comments, own), open, talk, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp))
    }
    LikersSheet(run.id, talk)
}

/** The pictures of some who like a run, one over the next, and how many do. A touch opens all of them. */
@Composable
private fun Likes(total: Int, likers: List<LikerDto>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val words = pluralStringResource(Res.plurals.friends_likes, total, total)
    Row(
        modifier.clickable(role = Role.Button, onClick = onOpen).testTag(TestTags.CHEER + "-count").semantics { contentDescription = words }.heightIn(min = 48.dp).widthIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (likers.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
            likers.forEach { l -> PersonAvatar(l.id, l.name, l.photo, 28.dp, Modifier.background(FitColors.Top, CircleShape).padding(2.dp), you = l.you) }
        }
        Text("$total", style = MaterialTheme.typography.titleMedium)
    }
}

/** An icon to touch. */
@Composable
internal fun IconTouch(icon: ImageVector, name: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = FitColors.White, enabled: Boolean = true, size: Dp = 26.dp) = Box(
    modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).size(48.dp).semantics { contentDescription = name },
    contentAlignment = Alignment.Center,
) { Icon(icon, null, Modifier.size(size), tint = tint) }

/** Under one's own run: who cheered, and what they wrote. */
@Composable
internal fun FriendsUnderRun(r: CheeredRunDto, talk: Talk, talking: Boolean = false) {
    Column(Modifier.padding(top = 4.dp, bottom = 10.dp)) {
        val likes = r.names.size
        if (likes > 0) Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(FitIcons.HeartFull, null, Modifier.size(26.dp), tint = FitColors.Accent)
            Likes(likes, r.likers, { talk.vm.likers(r.id, likes) })
        }
        RunComments(r.id, Said(r.comments, own = true), rememberCommentsOpen(r.id, talking), talk, Modifier.padding(start = 18.dp, end = 18.dp))
    }
    LikersSheet(r.id, talk)
}

/** Who likes this run or a comment under it: their pages open with a touch. */
@Composable
private fun LikersSheet(run: String, talk: Talk) {
    val l = talk.s.likers?.takeIf { it.run == run } ?: return
    FitSheet(pluralStringResource(Res.plurals.friends_likes, l.total, l.total), onDismiss = talk.vm::likersSeen) { sheet ->
        Column(Modifier.fillMaxWidth().testTag(TestTags.LIKERS)) {
            val people = l.people
            if (l.error != null) Text(l.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            else if (people == null) CircularProgressIndicator(Modifier.padding(vertical = 12.dp).align(Alignment.CenterHorizontally), color = FitColors.Accent)
            else {
                people.forEach { p -> PersonRow(p, busy = false, onOpen = { id -> sheet.close { talk.open(id, p.you) } }, onFollow = null) }
                // Only counted: they are strangers to you.
                val rest = l.total - people.size
                if (rest > 0) SmallNote(pluralStringResource(Res.plurals.friends_likes_rest, rest, rest), Modifier.padding(top = 8.dp))
            }
        }
    }
}
