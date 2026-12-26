package io.streethold.shared.friends

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.friends.FriendDto
import io.streethold.contracts.api.friends.RunCommentDto
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitTextButton
import io.streethold.designsystem.RoundButton
import io.streethold.domain.ServerClock
import io.streethold.shared.activities.ActivityFormat
import io.streethold.shared.resolve
import io.streethold.shared.resources.Res
import io.streethold.shared.resources.action_cancel
import io.streethold.shared.resources.action_delete
import io.streethold.shared.resources.friends_said_all
import io.streethold.shared.resources.friends_said_less
import io.streethold.shared.resources.friends_say_add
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

/** What is written under [run]: something new, or one's own [comment] in other words. */
data class Writing(val run: String, val text: String, val comment: String? = null)

/** [what] couldn't be sent, and why. */
data class Unsent(val what: Writing, val error: String)

/** What was written under a run, and whether the run is one's [own]. */
internal data class Said(val comments: List<RunCommentDto>, val own: Boolean) {
    /** With what is being sent as if it were there: new words at the end by [me], without an id, or in place of the old ones. */
    fun with(sending: Writing?, me: FriendDto?): List<RunCommentDto> = when {
        sending == null -> comments
        sending.comment == null -> comments + RunCommentDto("", me?.name.orEmpty(), sending.text, you = true, by = me?.id.orEmpty(), photo = me?.photo)
        else -> comments.map { if (it.id == sending.comment) it.copy(text = sending.text) else it }
    }
}

/** What the field holds after a change, and whether that was the Return key, which sends. A comment is one paragraph: lines pasted in are joined. */
internal fun typed(before: String, after: String): Pair<String, Boolean> = when {
    '\n' !in after -> after to false
    after.length == before.length + 1 && after.count { it == '\n' } == 1 -> before to true
    else -> after.split('\n').map(String::trim).filter { it.isNotEmpty() }.joinToString(" ") to false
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

/** The friends' side of the page a run's card is on: what they said, and the way to answer. */
internal class Talk(val s: FriendsState, val vm: FriendsViewModel)

/** How far the comments of a run are open: [all] of them, and the field to write in. */
@Stable
internal class CommentsOpen(all: MutableState<Boolean>, writing: MutableState<Boolean>) {
    var all by all
    var writing by writing

    /** The keyboard comes with the touch that asked for it, and not when the card scrolls back into sight. */
    var focus by mutableStateOf(false)

    fun write() {
        writing = true
        focus = true
    }
}

@Composable
internal fun rememberCommentsOpen(run: String, all: Boolean = false): CommentsOpen {
    val a = rememberSaveable(run) { mutableStateOf(all) }
    val w = rememberSaveable(run) { mutableStateOf(false) }
    return remember(run) { CommentsOpen(a, w) }
}

/** On a run's card: the newest comments, the others with a touch, and room to write. It all opens and closes in place. */
@Composable
internal fun RunComments(run: String, said: Said, open: CommentsOpen, talk: Talk, modifier: Modifier = Modifier) {
    val s = talk.s
    val vm = talk.vm
    val me = s.friends?.runners?.firstOrNull { it.you }
    val comments = said.with(s.sending?.takeIf { it.run == run }, me)
    var field by rememberSaveable(run, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    /** The one being changed. */
    var editing by rememberSaveable(run) { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf<Other?>(null) }
    fun fill(text: String) { field = TextFieldValue(text, TextRange(text.length)) }
    fun stop() {
        editing = null
        fill("")
        open.writing = false
        vm.saying()
    }
    // Back where it was written, to be sent again.
    val unsent = s.unsent?.takeIf { it.what.run == run }
    LaunchedEffect(unsent) {
        if (unsent != null && field.text.isEmpty()) {
            fill(unsent.what.text)
            editing = unsent.what.comment
            open.writing = true
        }
    }
    if (comments.isEmpty() && !open.writing) return
    // Touching the words doesn't open the run around them.
    Column(modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.animateContentSize()) {
        (if (open.all) comments else comments.takeLast(SHOWN)).forEach { c ->
            key(c.id) {
                CommentRow(c, if (c.id.isEmpty()) emptyList() else CommentDoing.of(c, said.own)) {
                    when (it) {
                        CommentDoing.EDIT -> {
                            fill(c.text)
                            editing = c.id
                            open.write()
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
        if (comments.size > SHOWN) Text(
            if (open.all) stringResource(Res.string.friends_said_less) else stringResource(Res.string.friends_said_all, comments.size),
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open.all = !open.all }.testTag(TestTags.COMMENT + "-all").heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
            style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted,
        )
        if (open.writing) WriteField(
            field, { field = it; if (unsent != null) vm.saying() }, editing != null, unsent?.error, ready = field.text.isNotBlank() && !s.busy, open,
            onSend = {
                if (vm.say(run, field.text, editing)) {
                    editing = null
                    fill("")
                    open.writing = false
                }
            },
            onCancel = ::stop,
        )
        else Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open::write).testTag(TestTags.COMMENT + "-add").heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PersonAvatar(me?.id.orEmpty(), me?.name.orEmpty(), me?.photo, 28.dp, you = true)
            Text(stringResource(Res.string.friends_say_add), style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted)
        }
    }
    other?.let { SafetySheet(it, onBlocked = vm::refresh, onDismiss = { other = null }) }
}

/** How many comments show before a touch opens the rest. */
private const val SHOWN = 2

/** One slim line that grows with the words. */
@Composable
private fun WriteField(value: TextFieldValue, onValue: (TextFieldValue) -> Unit, editing: Boolean, error: String?, ready: Boolean, open: CommentsOpen, onSend: () -> Unit, onCancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    LaunchedEffect(open.focus) {
        if (open.focus) {
            focus.requestFocus()
            open.focus = false
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth().background(FitColors.Field, RoundedCornerShape(24.dp)), verticalAlignment = Alignment.Bottom) {
            BasicTextField(
                value,
                { new ->
                    val (text, send) = typed(value.text, new.text)
                    if (send) { if (ready) onSend() }
                    else onValue(if (text == new.text && text.length <= RunCommentDto.MAX_LENGTH) new else text.take(RunCommentDto.MAX_LENGTH).let { TextFieldValue(it, TextRange(it.length)) })
                },
                Modifier.weight(1f).focusRequester(focus).testTag(TestTags.COMMENT + "-field").onFocusChanged {
                    // Left without a word: the field goes again.
                    if (had && !it.isFocused && value.text.isEmpty()) open.writing = false
                    had = it.isFocused
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = FitColors.White), cursorBrush = SolidColor(FitColors.Accent), maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (ready) onSend() }),
                decorationBox = { inner ->
                    Box(Modifier.heightIn(min = 48.dp).padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) Text(stringResource(if (editing) Res.string.friends_say_edit else Res.string.friends_say_add), style = MaterialTheme.typography.bodyLarge, color = FitColors.Muted)
                        inner()
                    }
                },
            )
            RoundButton(FitIcons.Send, stringResource(Res.string.friends_say_send), onSend, Modifier.testTag(TestTags.COMMENT + "-send"), container = Color.Transparent, content = if (ready) FitColors.Accent else FitColors.Muted, enabled = ready)
        }
        if (error != null) Text(error, Modifier.padding(start = 18.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (editing) FitTextButton(stringResource(Res.string.action_cancel), onCancel)
    }
}

@Composable
private fun CommentRow(c: RunCommentDto, doings: List<CommentDoing>, onDo: (CommentDoing) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val zone = remember { TimeZone.currentSystemDefault() }
    // Lighter until it has arrived.
    Row(Modifier.fillMaxWidth().alpha(if (c.id.isEmpty()) 0.6f else 1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PersonAvatar(c.by, c.name, c.photo, 28.dp, Modifier.padding(top = 6.dp), you = c.you)
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(c.name) }
                    append(" ")
                    append(c.text)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            c.at?.let { Text(ActivityFormat.feedTime(it, null, zone, ServerClock.now()).resolve(), style = MaterialTheme.typography.bodySmall, color = FitColors.Muted, maxLines = 1) }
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
