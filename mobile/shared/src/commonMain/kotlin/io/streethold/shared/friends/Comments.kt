package io.streethold.shared.friends

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.friends.FriendRunDto
import io.streethold.contracts.api.friends.FriendsDto
import io.streethold.contracts.api.friends.RunCommentDto
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.FitTextButton
import io.streethold.designsystem.FitTextField
import io.streethold.designsystem.RoundButton
import io.streethold.domain.ServerClock
import io.streethold.shared.activities.ActivityFormat
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.action_cancel
import io.streethold.shared.resources.action_delete
import io.streethold.shared.resources.friends_comments
import io.streethold.shared.resources.friends_said
import io.streethold.shared.resources.friends_said_all
import io.streethold.shared.resources.friends_say
import io.streethold.shared.resources.friends_say_edit
import io.streethold.shared.resources.friends_say_send
import io.streethold.shared.resources.run_edit
import io.streethold.shared.resources.run_menu
import io.streethold.shared.resources.safety_open
import io.streethold.shared.safety.Other
import io.streethold.shared.safety.SafetySheet
import io.streethold.shared.ui.TestTags
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What was written under a run, and whether the run is one's [own]. */
internal data class Said(val comments: List<RunCommentDto>, val own: Boolean) {
    companion object {
        /** [theirs]: the runs of others on the page. Any other run is one's own. */
        fun under(run: String, theirs: List<FriendRunDto>, friends: FriendsDto?): Said =
            theirs.firstOrNull { it.id == run }?.let { Said(it.comments, own = false) }
                ?: Said(friends?.cheers?.firstOrNull { it.id == run }?.comments.orEmpty(), own = true)
    }
}

/** What can be done with a comment. */
internal enum class CommentDoing(val key: String, val title: StringResource, val icon: ImageVector) {
    EDIT("edit", Res.string.run_edit, FitIcons.Edit),
    DELETE("delete", Res.string.action_delete, FitIcons.Trash),
    REPORT("report", Res.string.safety_open, FitIcons.Lock);

    companion object {
        /** One's own words can be changed; under one's [own] run anyone's can be deleted. */
        fun of(c: RunCommentDto, own: Boolean): List<CommentDoing> = listOfNotNull(
            EDIT.takeIf { c.you },
            DELETE.takeIf { c.you || own },
            REPORT.takeIf { !c.you && c.by.isNotEmpty() },
        )
    }
}

/** On a run's card: the newest comment, and how many there are. A touch opens them all. */
@Composable
internal fun LastComment(comments: List<RunCommentDto>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val last = comments.lastOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(Res.string.friends_comments), role = Role.Button, onClick = onOpen).testTag(TestTags.COMMENT + "-last").then(modifier).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PersonAvatar(last.by, last.name, last.photo, 28.dp, you = last.you)
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.friends_said, last.name, last.text), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (comments.size > 1) Text(stringResource(Res.string.friends_said_all, comments.size), style = MaterialTheme.typography.bodySmall, color = FitColors.Muted)
        }
    }
}

/** All that was written under [run], the newest at the bottom, over room to write that stays above the keyboard. */
@Composable
internal fun CommentsSheet(run: String, said: Said, s: FriendsState, vm: FriendsViewModel, onDismiss: () -> Unit) {
    var text by rememberSaveable(run) { mutableStateOf("") }
    /** The one being changed. */
    var editing by rememberSaveable(run) { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf<Other?>(null) }
    val field = remember { FocusRequester() }
    val scroll = rememberScrollState()
    fun stop() {
        editing = null
        text = ""
        vm.saying()
    }
    DisposableEffect(run) { onDispose { vm.saying() } }
    FitSheet(
        stringResource(Res.string.friends_comments), onDismiss, scroll = scroll,
        buttons = {
            // Nothing to read yet: straight to writing.
            LaunchedEffect(editing) { if (editing != null || said.comments.isEmpty()) field.requestFocus() }
            Column(Modifier.weight(1f)) {
                if (editing != null) FitTextButton(stringResource(Res.string.action_cancel), ::stop)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FitTextField(
                        text, { text = it.take(RunCommentDto.MAX_LENGTH) }, stringResource(if (editing == null) Res.string.friends_say else Res.string.friends_say_edit),
                        Modifier.weight(1f).focusRequester(field).testTag(TestTags.COMMENT + "-field"), error = s.sayError, container = FitColors.Field, maxLines = 3,
                    )
                    val ready = text.isNotBlank() && !s.busy
                    RoundButton(
                        FitIcons.Send, stringResource(Res.string.friends_say_send), { vm.say(run, text, editing, ::stop) }, Modifier.testTag(TestTags.COMMENT + "-send"),
                        container = if (ready) FitColors.Accent else FitColors.Lifted, content = if (ready) FitColors.OnAccent else FitColors.Muted, enabled = ready,
                    )
                }
            }
        },
    ) {
        // The newest stays in sight: when it opens, when one is written, and over the keyboard.
        LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            said.comments.forEach { c ->
                CommentRow(c, CommentDoing.of(c, said.own)) {
                    when (it) {
                        CommentDoing.EDIT -> {
                            text = c.text
                            editing = c.id
                        }
                        CommentDoing.DELETE -> {
                            if (editing == c.id) stop()
                            vm.unsay(c.id)
                        }
                        CommentDoing.REPORT -> other = Other(c.by, c.name, c.id)
                    }
                }
            }
        }
    }
    other?.let { SafetySheet(it, onBlocked = vm::refresh, onDismiss = { other = null }) }
}

@Composable
private fun CommentRow(c: RunCommentDto, doings: List<CommentDoing>, onDo: (CommentDoing) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val zone = remember { TimeZone.currentSystemDefault() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonAvatar(c.by, c.name, c.photo, 40.dp, you = c.you)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.name, Modifier.weight(1f, fill = false).alignByBaseline(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                c.at?.let { Text(ActivityFormat.feedTime(it, null, zone, ServerClock.now()).resolve(), Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall, color = FitColors.Muted, maxLines = 1) }
            }
            Text(c.text, style = MaterialTheme.typography.bodyLarge)
        }
        if (doings.isNotEmpty()) Box {
            RoundButton(FitIcons.More, stringResource(Res.string.run_menu), { menu = true }, Modifier.testTag(TestTags.COMMENT + "-menu"), container = Color.Transparent, content = FitColors.Muted)
            DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium, containerColor = FitColors.Lifted) {
                doings.forEach { d ->
                    DropdownMenuItem(
                        { Text(stringResource(d.title), style = MaterialTheme.typography.bodyLarge) },
                        {
                            menu = false
                            onDo(d)
                        },
                        Modifier.testTag(TestTags.COMMENT + "-" + d.key), leadingIcon = { Icon(d.icon, null, tint = FitColors.White) },
                    )
                }
            }
        }
    }
}
