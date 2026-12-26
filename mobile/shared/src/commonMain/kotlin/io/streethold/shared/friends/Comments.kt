package io.streethold.shared.friends

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.friends.RunCommentDto
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.FitTextButton
import io.streethold.designsystem.FitTextField
import io.streethold.designsystem.RoundButton
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.action_cancel
import io.streethold.shared.resources.action_delete
import io.streethold.shared.resources.friends_said
import io.streethold.shared.resources.friends_said_all
import io.streethold.shared.resources.friends_said_less
import io.streethold.shared.resources.friends_say
import io.streethold.shared.resources.friends_say_edit
import io.streethold.shared.resources.friends_say_send
import io.streethold.shared.resources.run_edit
import io.streethold.shared.resources.run_menu
import io.streethold.shared.resources.safety_open
import io.streethold.shared.safety.Other
import io.streethold.shared.safety.SafetySheet
import io.streethold.shared.ui.TestTags
import org.jetbrains.compose.resources.stringResource

/** The comments of the run that is [open], and how it opens and closes: one run at a time. */
internal class Talk(val open: String?, private val s: FriendsState, private val vm: FriendsViewModel, private val onOpen: (String?) -> Unit) {
    fun toggle(run: String) = onOpen(if (open == run) null else run)

    @Composable
    fun Of(run: String, comments: List<RunCommentDto>, own: Boolean, modifier: Modifier = Modifier) = RunComments(run, comments, own, open == run, { toggle(run) }, s, vm, modifier)
}

/** Under a run: the last comment, and when [open] all of them with room to write. */
@Composable
private fun RunComments(run: String, comments: List<RunCommentDto>, own: Boolean, open: Boolean, onToggle: () -> Unit, s: FriendsState, vm: FriendsViewModel, modifier: Modifier) {
    if (!open && comments.isEmpty()) return
    Column(modifier.fillMaxWidth().animateContentSize()) {
        if (open) {
            // Touching the words doesn't open the run around them.
            Column(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                if (comments.isNotEmpty()) More(stringResource(Res.string.friends_said_less), onToggle)
                Comments(run, comments, own, s, vm)
            }
        } else {
            Column(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(Res.string.friends_say), role = Role.Button, onClick = onToggle).testTag(TestTags.COMMENT + "-last")) {
                if (comments.size > 1) Text(stringResource(Res.string.friends_said_all, comments.size), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
                val last = comments.last()
                Text(stringResource(Res.string.friends_said, last.name, last.text), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun More(text: String, onClick: () -> Unit) =
    Text(
        text, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).testTag(TestTags.COMMENT + "-less"),
        style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted,
    )

/**
 * What was written under a run, each with what can be done about it behind three dots, and room to write.
 * One's own can be changed; under one's [own] run anyone's can be deleted.
 */
@Composable
internal fun Comments(run: String, comments: List<RunCommentDto>, own: Boolean, s: FriendsState, vm: FriendsViewModel) {
    var text by rememberSaveable(run) { mutableStateOf("") }
    /** The one being changed. */
    var editing by rememberSaveable(run) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<RunCommentDto?>(null) }
    var other by remember { mutableStateOf<Other?>(null) }
    val field = remember { FocusRequester() }
    fun stop() {
        editing = null
        text = ""
        vm.saying()
    }
    DisposableEffect(run) { onDispose { vm.saying() } }
    LaunchedEffect(editing) { if (editing != null) field.requestFocus() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        comments.forEach { c ->
            val about = if (c.you || c.by.isEmpty()) null else Other(c.by, c.name, c.id)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.bodyMedium, color = if (c.you) FitColors.Accent else FitColors.Muted)
                    Text(c.text, style = MaterialTheme.typography.bodyLarge)
                }
                if (c.you || own || about != null) RoundButton(
                    FitIcons.More, stringResource(Res.string.run_menu), { if (c.you || own) menu = c else other = about },
                    Modifier.testTag(TestTags.COMMENT + "-menu"), container = Color.Transparent, content = FitColors.Muted,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
        if (editing != null) FitTextButton(stringResource(Res.string.action_cancel), ::stop)
    }
    menu?.let { c ->
        FitSheet(c.name, { menu = null }) { sheet ->
            if (c.you) FitRow(stringResource(Res.string.run_edit), Modifier.testTag(TestTags.COMMENT + "-edit"), icon = FitIcons.Edit, onClick = {
                sheet.close {
                    text = c.text
                    editing = c.id
                }
            })
            FitRow(stringResource(Res.string.action_delete), Modifier.testTag(TestTags.COMMENT + "-delete"), icon = FitIcons.Trash, onClick = {
                sheet.close {
                    if (editing == c.id) stop()
                    vm.unsay(c.id)
                }
            })
            if (!c.you && c.by.isNotEmpty()) FitRow(stringResource(Res.string.safety_open), icon = FitIcons.Lock, onClick = { sheet.close { other = Other(c.by, c.name, c.id) } })
        }
    }
    other?.let { SafetySheet(it, onBlocked = vm::refresh, onDismiss = { other = null }) }
}

/** The same, over a page without the run itself. */
@Composable
internal fun CommentsSheet(run: String, title: String, comments: List<RunCommentDto>, own: Boolean, s: FriendsState, vm: FriendsViewModel, onDismiss: () -> Unit) {
    FitSheet(title, onDismiss) { Comments(run, comments, own, s, vm) }
}
