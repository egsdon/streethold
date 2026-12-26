package io.streethold.shared.friends

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.friends.CheeredRunDto
import io.streethold.contracts.api.friends.FriendRunDto
import io.streethold.contracts.api.profile.UnitSystem
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitChip
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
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
import io.streethold.shared.resources.friends_cheered
import io.streethold.shared.resources.friends_race
import io.streethold.shared.resources.friends_say
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource

/** A friend's run in the feed: who, when, its numbers, and what friends say to it. [own]: it is yours, seen on your own page. */
@Composable
internal fun FriendRunCard(run: FriendRunDto, units: UnitSystem, over: UiText, talk: Talk, own: Boolean = false, talking: Boolean = false, onWho: (() -> Unit)? = null) {
    val open = rememberCommentsOpen(run.id, talking)
    val busy = talk.s.busy
    // Once something was said here, the friends know of it before the page does.
    val comments = remember(run, talk.s.friends) { talk.s.friends?.runs?.firstOrNull { it.id == run.id }?.comments ?: run.comments }
    val route = rememberRoute(run.line)
    FitCard(Modifier.fillMaxWidth().testTag(TestTags.FRIEND_RUN), padding = PaddingValues(0.dp), color = FitColors.Top) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp)) {
            FeedWho(run.name, personPhoto(run.by, run.photo), over, if (onWho == null) Modifier else Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onWho).testTag(TestTags.FRIEND_RUN + "-who"))
            val meters = run.distanceM?.takeIf { it > 0 }
            val seconds = run.movingS?.takeIf { it > 0 }
            StatGrid(
                listOfNotNull(
                    ActivityFormat.distanceRound(meters, units)?.let { StatValue(it.resolve(), stringResource(Res.string.detail_distance)) },
                    ActivityFormat.duration(seconds)?.let { StatValue(it, stringResource(Res.string.detail_time)) },
                    if (meters == null || seconds == null) null
                    else ActivityFormat.paceOrSpeedNumber(Sport.RUNNING, meters / seconds, units)?.let { StatValue(it.resolve(), ActivityFormat.paceOrSpeedUnit(Sport.RUNNING, units).resolve()) },
                ),
                Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleLarge,
            )
        }
        if (route != null) RunMap(route, Modifier.padding(top = 16.dp).fillMaxWidth().height(180.dp), whole = false)
        // The icons stand under the text above them; what can be touched is larger.
        Row(Modifier.fillMaxWidth().padding(start = 7.dp, end = 18.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCount(
                if (run.cheered) FitIcons.HeartFull else FitIcons.Heart, stringResource(Res.string.friends_cheer), run.cheers, { talk.vm.cheer(run) },
                Modifier.semantics { selected = run.cheered }.testTag(TestTags.CHEER), tint = if (run.cheered) FitColors.Accent else FitColors.White, enabled = !busy,
            )
            IconCount(FitIcons.Comment, stringResource(Res.string.friends_say), comments.size, open::write, Modifier.testTag(TestTags.COMMENT))
            Spacer(Modifier.weight(1f))
            if (run.canRace) FitChip(stringResource(Res.string.friends_race), false, { talk.vm.race(run) }, Modifier.testTag(TestTags.RACE_FRIEND), enabled = !busy)
        }
        RunComments(run.id, Said(comments, own), open, talk, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp))
    }
}

/** An icon to touch with how many there are, once there are any. */
@Composable
internal fun IconCount(icon: ImageVector, name: String, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = FitColors.White, enabled: Boolean = true, small: Boolean = false) {
    val said = if (count == 0) name else "$name, $count"
    Row(
        modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).widthIn(min = 48.dp).padding(horizontal = 11.dp).semantics(mergeDescendants = true) { contentDescription = said },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (small) Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, Modifier.size(if (small) 18.dp else 26.dp), tint = tint)
        if (count > 0) Text("$count", Modifier.clearAndSetSemantics { }, style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleMedium, color = tint)
    }
}

/** Under one's own run: who cheered, and what they wrote. */
@Composable
internal fun FriendsUnderRun(r: CheeredRunDto, talk: Talk, talking: Boolean = false) {
    Column(Modifier.padding(top = 12.dp, bottom = 10.dp)) {
        if (r.names.isNotEmpty()) Text(stringResource(Res.string.friends_cheered, r.names.joinToString()), Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.bodyMedium, color = FitColors.Accent)
        RunComments(r.id, Said(r.comments, own = true), rememberCommentsOpen(r.id, talking), talk, Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp))
    }
}
