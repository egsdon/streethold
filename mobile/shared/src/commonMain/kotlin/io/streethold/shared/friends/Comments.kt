package io.streethold.shared.friends

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.streethold.contracts.api.friends.FriendDto
import io.streethold.contracts.api.friends.PersonRowDto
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
import io.streethold.shared.resources.friends_answer
import io.streethold.shared.resources.friends_answer_to
import io.streethold.shared.resources.friends_answers
import io.streethold.shared.resources.friends_answers_less
import io.streethold.shared.resources.friends_like_comment
import io.streethold.shared.resources.friends_likes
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
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What is written under [run]: something new, there in answer to the comment [to], or one's own [comment] in other words. */
data class Writing(val run: String, val text: String, val comment: String? = null, val to: String? = null)

/** [what] couldn't be sent, and why. */
data class Unsent(val what: Writing, val error: String)

/** What was written under a run, and whether the run is one's [own]. */
internal data class Said(val comments: List<RunCommentDto>, val own: Boolean) {
    /** With what is being sent as if it were there: new words at the end by [me], without an id, or in place of the old ones. */
    fun with(sending: Writing?, me: FriendDto?): List<RunCommentDto> = when {
        sending == null -> comments
        sending.comment == null -> comments + RunCommentDto("", me?.name.orEmpty(), sending.text, you = true, by = me?.id.orEmpty(), photo = me?.photo, to = thread(comments, sending.to))
        else -> comments.map { if (it.id == sending.comment) it.copy(text = sending.text) else it }
    }
}

/** Where an answer to [to] stands: under the comment that began it. */
internal fun thread(comments: List<RunCommentDto>, to: String?): String? = comments.firstOrNull { it.id == to }?.let { it.to ?: it.id }

/** A comment and what was answered to it. */
internal data class Thread(val top: RunCommentDto, val answers: List<RunCommentDto>) {
    companion object {
        /** An answer whose comment is gone stands alone. */
        fun of(comments: List<RunCommentDto>): List<Thread> {
            val ids = comments.filter { it.to == null }.mapTo(HashSet()) { it.id }
            val answers = comments.filter { it.to in ids }.groupBy { it.to }
            return comments.filter { it.to !in ids }.map { Thread(it, if (it.to == null) answers[it.id].orEmpty() else emptyList()) }
        }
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

/** Who likes a run, or the [comment] under it: [total], and [people] as far as you may know, once they came. */
data class Likers(val run: String, val comment: String?, val total: Int, val people: List<PersonRowDto>? = null, val error: String? = null)

/** The friends' side of the page a run's card is on: what they said, the way to answer, and the way to their pages and your own. */
internal class Talk(val s: FriendsState, val vm: FriendsViewModel, val onOpenPerson: (String) -> Unit, val onOpenMe: () -> Unit) {
    fun open(id: String, you: Boolean) {
        if (you) onOpenMe() else if (id.isNotEmpty()) onOpenPerson(id)
    }
}

/** How far the comments of a run are open: [all] of them, and the field to write in. */
@Stable
internal class CommentsOpen(all: MutableState<Boolean>, writing: MutableState<Boolean>, threads: MutableState<List<String>>, /** Someone came for the words: no answer is folded away. */ val unfolded: Boolean) {
    var all by all
    var writing by writing

    /** The comments whose answers are open. */
    var threads by threads

    /** The keyboard comes with the touch that asked for it, and not when the card scrolls back into sight. */
    var focus by mutableStateOf(false)

    fun write() {
        all = true
        writing = true
        focus = true
    }
}

@Composable
internal fun rememberCommentsOpen(run: String, all: Boolean = false): CommentsOpen {
    val a = rememberSaveable(run) { mutableStateOf(all) }
    val w = rememberSaveable(run) { mutableStateOf(false) }
    val t = rememberSaveable(run) { mutableStateOf(emptyList<String>()) }
    return remember(run, all) { CommentsOpen(a, w, t, all) }
}

/** On a run's card: a single comment as it is, more of them behind their number, and room to write. It all opens and closes in place. */
@Composable
internal fun RunComments(run: String, said: Said, open: CommentsOpen, talk: Talk, modifier: Modifier = Modifier) {
    val s = talk.s
    val vm = talk.vm
    val me = s.friends?.runners?.firstOrNull { it.you }
    val comments = said.with(s.sending?.takeIf { it.run == run }, me)
    var field by rememberSaveable(run, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    /** The one being changed. */
    var editing by rememberSaveable(run) { mutableStateOf<String?>(null) }
    /** The one being answered. */
    var answering by rememberSaveable(run) { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf<Other?>(null) }
    fun fill(text: String) { field = TextFieldValue(text, TextRange(text.length)) }
    fun stop() {
        editing = null
        answering = null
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
            answering = unsent.what.to
            open.writing = true
        }
    }
    if (comments.isEmpty() && !open.writing) return
    val threads = Thread.of(comments)
    val answered = comments.firstOrNull { it.id == answering }
    // Touching the words doesn't open the run around them.
    Column(modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.animateContentSize()) {
        val row: @Composable (RunCommentDto) -> Unit = { c ->
            CommentRow(
                c, if (c.id.isEmpty()) emptyList() else CommentDoing.of(c, said.own), s.busy, onWho = { talk.open(c.by, c.you) }, onLike = { vm.cheer(c) }, onLikers = { vm.likers(run, c.likes, c.id) },
                onAnswer = {
                    // What was being changed is left as it was.
                    if (editing != null) fill("")
                    editing = null
                    answering = c.id
                    open.write()
                },
            ) {
                when (it) {
                    CommentDoing.EDIT -> {
                        fill(c.text)
                        answering = null
                        editing = c.id
                        open.write()
                    }
                    CommentDoing.DELETE -> {
                        if (editing == c.id || thread(comments, answering) == c.id || answering == c.id) stop()
                        vm.unsay(c.id)
                    }
                    CommentDoing.REPORT -> other = Other(c.by, c.name, c.id)
                }
            }
        }
        // The number stays where it was touched, above what it opens.
        val folded = comments.size > 1
        if (folded) FoldText(
            if (open.all) stringResource(Res.string.friends_said_less) else stringResource(Res.string.friends_said_all, comments.size), Modifier.testTag(TestTags.COMMENT + "-all"),
        ) { open.all = !open.all }
        if (open.all || !folded) threads.forEach { t ->
            key(t.top.id) {
                row(t.top)
                if (t.answers.isNotEmpty()) Column(Modifier.padding(start = 48.dp)) {
                    // A single answer takes no more room than the words that would fold it away.
                    val folds = t.answers.size > 1 && !open.unfolded
                    val unfolded = t.top.id in open.threads
                    if (!folds || unfolded) t.answers.forEach { a -> key(a.id) { row(a) } }
                    if (folds) FoldText(
                        if (unfolded) stringResource(Res.string.friends_answers_less) else pluralStringResource(Res.plurals.friends_answers, t.answers.size, t.answers.size),
                        Modifier.testTag(TestTags.COMMENT + "-answers"),
                    ) { open.threads = if (unfolded) open.threads - t.top.id else open.threads + t.top.id }
                }
            }
        }
        if (open.writing) WriteField(
            field, { field = it; if (unsent != null) vm.saying() },
            when {
                editing != null -> stringResource(Res.string.friends_say_edit)
                answered != null -> stringResource(Res.string.friends_answer_to, answered.name)
                else -> stringResource(Res.string.friends_say_add)
            },
            onCancel = if (editing != null || answered != null) ::stop else null, unsent?.error, ready = field.text.isNotBlank() && !s.busy, open,
            onSend = {
                // The answer shows where it stands, with those before it.
                val to = answering?.takeIf { editing == null }
                if (vm.say(run, field.text, editing, to)) {
                    open.all = true
                    thread(comments, to)?.let { if (it !in open.threads) open.threads += it }
                    editing = null
                    answering = null
                    fill("")
                    open.writing = false
                }
            },
            onLeft = {
                answering = null
                open.writing = false
            },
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

/** One slim line that grows with the words. */
@Composable
private fun WriteField(value: TextFieldValue, onValue: (TextFieldValue) -> Unit, hint: String, onCancel: (() -> Unit)?, error: String?, ready: Boolean, open: CommentsOpen, onSend: () -> Unit, onLeft: () -> Unit) {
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
                    if (had && !it.isFocused && value.text.isEmpty()) onLeft()
                    had = it.isFocused
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = FitColors.White), cursorBrush = SolidColor(FitColors.Accent), maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (ready) onSend() }),
                decorationBox = { inner ->
                    Box(Modifier.heightIn(min = 48.dp).padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = FitColors.Muted)
                        inner()
                    }
                },
            )
            RoundButton(FitIcons.Send, stringResource(Res.string.friends_say_send), onSend, Modifier.testTag(TestTags.COMMENT + "-send"), container = Color.Transparent, content = if (ready) FitColors.Accent else FitColors.Muted, enabled = ready)
        }
        if (error != null) Text(error, Modifier.padding(start = 18.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (onCancel != null) FitTextButton(stringResource(Res.string.action_cancel), onCancel)
    }
}

/** A quiet line that opens or closes what is folded away. */
@Composable
private fun FoldText(text: String, modifier: Modifier, onClick: () -> Unit) = Text(
    text, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).then(modifier).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
    style = MaterialTheme.typography.bodyMedium, color = FitColors.Muted,
)

@Composable
private fun CommentRow(c: RunCommentDto, doings: List<CommentDoing>, busy: Boolean, onWho: () -> Unit, onLike: () -> Unit, onLikers: () -> Unit, onAnswer: () -> Unit, onDo: (CommentDoing) -> Unit) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val time = c.at?.let { ActivityFormat.feedTime(it, null, zone, ServerClock.now()).resolve() }
    val sent = c.id.isNotEmpty()
    // Lighter until it has arrived.
    Row(Modifier.fillMaxWidth().alpha(if (sent) 1f else 0.6f)) {
        Box(Modifier.clickable(role = Role.Button, onClick = onWho).testTag(TestTags.COMMENT + "-who").semantics { contentDescription = c.name }.size(48.dp).padding(top = 6.dp)) {
            PersonAvatar(c.by, c.name, c.photo, 28.dp, Modifier.clearAndSetSemantics { }, you = c.you)
        }
        Column(Modifier.weight(1f)) {
            val small = MaterialTheme.typography.bodySmall
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val open by rememberUpdatedState(onWho)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(c.name) }
                    append(" ")
                    append(c.text)
                    if (time != null) withStyle(SpanStyle(color = FitColors.Muted, fontSize = small.fontSize)) { append("  $time") }
                },
                // The name opens their page like the picture; the words beside it don't.
                Modifier.padding(top = 10.dp).pointerInput(c.name) { detectTapGestures { at -> if ((layout?.getOffsetForPosition(at) ?: Int.MAX_VALUE) < c.name.length) open() } },
                style = MaterialTheme.typography.bodyMedium, onTextLayout = { layout = it },
            )
            if (sent) Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(Res.string.friends_answer),
                        Modifier.clickable(role = Role.Button, onClick = onAnswer).testTag(TestTags.COMMENT + "-answer").heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
                        style = MaterialTheme.typography.labelMedium, color = FitColors.Muted, maxLines = 1,
                    )
                    if (c.likes > 0) Text(
                        pluralStringResource(Res.plurals.friends_likes, c.likes, c.likes),
                        Modifier.clickable(role = Role.Button, onClick = onLikers).testTag(TestTags.COMMENT + "-likes").heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
                        style = MaterialTheme.typography.labelMedium, color = FitColors.Muted, maxLines = 1,
                    )
                }
                IconTouch(
                    if (c.liked) FitIcons.HeartFull else FitIcons.Heart, stringResource(Res.string.friends_like_comment), onLike,
                    Modifier.semantics { selected = c.liked }.testTag(TestTags.COMMENT + "-like"), tint = if (c.liked) FitColors.Accent else FitColors.Muted, enabled = !busy, size = 18.dp,
                )
                if (doings.isNotEmpty()) CommentMenu(doings, onDo)
            }
        }
    }
}

@Composable
private fun CommentMenu(doings: List<CommentDoing>, onDo: (CommentDoing) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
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
