package dev.omalauncher.ui.chat

import dev.omalauncher.chat.runDone
import dev.omalauncher.chat.stepDone
import android.content.Context
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.chat.ChatTrouble
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.FileChange
import androidx.compose.foundation.combinedClickable
import android.text.format.DateUtils
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatFrom
import dev.omalauncher.chat.ChatQuote
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.ChatThread
import dev.omalauncher.chat.soon
import dev.omalauncher.chat.stepWords
import dev.omalauncher.theme.Palette
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun UserBubble(
    item: ChatItem.User,
    who: ChatWho,
    onQuote: (ChatQuote) -> Unit,
    onHold: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)).background(Palette.accent.copy(alpha = 0.2f)).glow(item.key, inside = true).combinedClickable(interactionSource = null, indication = null, onLongClick = onHold) {}.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item.quote?.let { quote ->
                val open = Modifier.clip(RoundedCornerShape(14.dp)).background(Container).clickable(onClickLabel = stringResource(R.string.chat_quote_open), role = Role.Button) { onQuote(quote) }
                Box(open.padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)) { Quoted(quote, who, 3) }
            }
            if (item.text.isNotEmpty()) {
                val long = item.text.length > 700 || item.text.count { it == '\n' } > 12
                var whole by remember { mutableStateOf(!long) }
                val tap = rememberTap()
                val here = LocalFinding.current?.at?.key == item.key
                LaunchedEffect(here) { if (here) whole = true }
                val glow = rememberGlowText()
                FoundBlock(item.key, 0) { BasicText(withFound(item.text), Modifier.glow(glow), onTextLayout = glow.onLayout, style = Sans, maxLines = if (whole) Int.MAX_VALUE else 10, overflow = TextOverflow.Ellipsis) }
                if (long) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { tap(); whole = !whole }.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        BasicText(stringResource(if (whole) R.string.chat_less else R.string.chat_whole), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Palette.accent))
                    }
                }
            }
            val pictures = item.files.filter(::isImage)
            if (pictures.isNotEmpty()) OwnPictures(pictures)
            for (file in item.files.filterNot(::isImage)) FileCard(file)
        }
        if (item.at > 0) BasicText(clock(item.at), Modifier.padding(end = 6.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
    }
}

/**
 * Fork: what a program said in the user's name (ChatFrom): on the other side, as another's message is, in a plain bubble under
 * the program's name, so it isn't read as the user's own words. Long ones are cut to a few lines.
 */
@Composable
internal fun FromBubble(
    item: ChatItem.User,
    by: String,
    text: String,
    onHold: () -> Unit,
) {
    val about = stringResource(R.string.chat_from_program, by)
    Column(Modifier.fillMaxWidth().padding(end = 40.dp), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp, 24.dp, 24.dp, 8.dp)).background(Container).glow(item.key, inside = true)
                .combinedClickable(interactionSource = null, indication = null, onLongClick = onHold) {}
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(by, Modifier.semantics { contentDescription = about }, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Faint))
            if (text.isNotEmpty()) {
                val long = text.length > 280 || text.count { it == '\n' } > 5
                var whole by remember { mutableStateOf(!long) }
                val tap = rememberTap()
                val here = LocalFinding.current?.at?.key == item.key
                LaunchedEffect(here) { if (here) whole = true }
                val faint = Faint
                val shown =
                    remember(text, faint) {
                        val ref = ChatFrom.refAt(text)
                        if (ref < 0) AnnotatedString(text) else buildAnnotatedString {
                            append(text.substring(0, ref))
                            withStyle(SpanStyle(color = faint, fontSize = 13.sp)) { append(text.substring(ref)) }
                        }
                    }
                FoundBlock(item.key, 0) { BasicText(withFound(shown), style = Sans, maxLines = if (whole) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis) }
                if (long) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { tap(); whole = !whole }.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        BasicText(stringResource(if (whole) R.string.chat_less else R.string.chat_whole), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Palette.accent))
                    }
                }
            }
            val pictures = item.files.filter(::isImage)
            if (pictures.isNotEmpty()) OwnPictures(pictures)
            for (file in item.files.filterNot(::isImage)) FileCard(file)
        }
        if (item.at > 0) BasicText(clock(item.at), Modifier.padding(start = 6.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
    }
}

/** With the day, unless it's today. */
@Composable
internal fun clock(at: Long): String {
    val context = LocalContext.current
    return remember(at) { DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME or if (dayOf(at) == R.string.chat_today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR) }
}

@Composable
internal fun duration(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.chat_seconds, (ms / 1000).toInt().coerceAtLeast(1))
        minutes < 60 -> stringResource(R.string.chat_minutes, minutes)
        else -> stringResource(R.string.chat_hours, minutes / 60, minutes % 60)
    }
}

/** A finished turn's work, put away behind its answer as Orca does. */
@Composable
internal fun WorkFold(
    fold: TurnRow.Fold,
    open: Boolean,
    onClick: () -> Unit,
) {
    val steps = fold.items.sumOf { item -> (item as? ChatItem.Tools)?.steps?.count { it.act != null } ?: 0 }
    val count = if (steps > 0) pluralStringResource(R.plurals.chat_steps, steps, steps) else stringResource(R.string.chat_thoughts)
    if (fold.items.none { it is ChatItem.Tools }) {
        val waited = if (fold.took > 0) stringResource(R.string.chat_waited_for, duration(fold.took)) else stringResource(R.string.chat_waited)
        return WorkLine(open, onClick) { OneLine(AnnotatedString(waited), it, Work) }
    }
    WorkLine(open, onClick) { OneLine(AnnotatedString(if (fold.took > 0) stringResource(R.string.chat_worked, duration(fold.took)) + " · " + count else count), it, Work) }
}

/** What was done, among what was said: no card, only fainter. */
private val Work: TextStyle
    @Composable get() = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint)

@Composable
private fun WorkLine(
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    after: @Composable () -> Unit = {},
    words: @Composable (Modifier) -> Unit,
) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        words(Modifier.weight(1f, fill = false))
        Glyph(if (open) Mark.Down else Mark.Right, Faint, 14)
    }
    after()
}

/** The thing itself stands out from what was done to it. */
@Composable
private fun doneWords(parts: List<Pair<String, String>>): AnnotatedString {
    val bright = SpanStyle(color = Palette.foreground)
    return buildAnnotatedString {
        parts.forEachIndexed { i, (words, what) ->
            if (i > 0) append(", ")
            append(words)
            if (what.isNotEmpty()) {
                append(" ")
                withStyle(bright) { append(what) }
            }
        }
    }
}

internal fun lookedAt(step: ChatStep) = step.detail.takeIf { step.act?.verb == Act.Verb.Read && !step.failed && isImage(it) }

@Composable
internal fun SmallPicture(path: String) {
    val store = LocalStore.current
    val image by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { store.file(path)?.let { pictureOf(it, 160, 8L * 1024 * 1024) } } }
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Container)) { image?.let { Image(it, shownName(path), Modifier.size(64.dp), contentScale = ContentScale.Crop) } }
}

/** Without the time [ChatSession] puts in front, which keeps two photos of the same name apart. */
internal fun shownName(path: String) = path.substringAfterLast('/').replace(Regex("^\\d{13}-"), "")

@Composable
internal fun Reply(
    item: ChatItem.Reply,
    /** The turn's last words, the answer: what's said between steps has nothing to copy. */
    answer: Boolean,
    /** It's being written. */
    live: Boolean,
    changes: List<FileChange>,
    /** Files for the user. */
    given: List<String>,
    onChanges: () -> Unit,
    onReply: (ChatQuote) -> Unit,
    /** Of one that's longer than the screen. */
    onStart: (() -> Unit)?,
    onMore: () -> Unit,
) {
    val words = shownWords(item)
    if (words.isEmpty()) return
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        val pictures = remember(words, given) { ((if ("![" in words) blocks(words).mapNotNull { (it as? Block.Picture)?.path } else emptyList()) + given.filter(::isImage)).distinct() }
        CompositionLocalProvider(LocalPictures provides remember(pictures) { Beside(pictures) }) {
            Selectable({ some, around -> ChatQuote.of(some, own = false, part = true, at = item.at, around = around)?.let(onReply) }, Modifier.fillMaxWidth().glow(item.key)) { Markdown(if (live) remember(words) { settled(words) } else words, Sans, item.key) }
            Given(given, words)
        }
        if (!answer) {
            if (changes.isNotEmpty()) Changed(changes, onClick = onChanges)
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // The first mark, not its place to be touched, is under the words' edge.
            Row(Modifier.layout { it, limits -> it.measure(limits).let { drawn -> layout(drawn.width - 11.dp.roundToPx(), drawn.height) { drawn.place(-11.dp.roundToPx(), 0) } } }, verticalAlignment = Alignment.CenterVertically) {
                var copied by remember { mutableIntStateOf(0) }
                LaunchedEffect(copied) {
                    if (copied == 0) return@LaunchedEffect
                    delay(1500)
                    copied = 0
                }
                Small(if (copied > 0) ChatIcons.Done else ChatIcons.Copy, stringResource(R.string.chat_copy)) {
                    copyText(context, words)
                    copied++
                }
                Small(ChatIcons.Reply, stringResource(R.string.chat_reply)) { quoteOf(item)?.let(onReply) }
                Small(ChatIcons.More, stringResource(R.string.chat_more), onClick = onMore)
                if (onStart != null) Small(ChatIcons.ToStart, stringResource(R.string.chat_to_start), onClick = onStart)
                val reader = LocalStore.current.reader
                if (reader.reading == words) Small(ChatIcons.Sound, stringResource(R.string.chat_aloud_stop), Palette.accent, reader::stop)
            }
            if (changes.isNotEmpty()) Changed(changes, Modifier.weight(1f, fill = false), onChanges)
            if (item.at > 0) BasicText(clock(item.at), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
internal fun AnswerMenu(
    item: ChatItem.Reply,
    onBranch: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(wordsOf(LocalStore.current.current?.who ?: ChatWho.Claude, R.string.chat_answer_menu), onDismiss) {
    val context = LocalContext.current
    val words = shownWords(item)
    Action(stringResource(R.string.chat_branch), icon = ChatIcons.Branch, about = wordsOf(LocalStore.current.current?.who ?: ChatWho.Claude, R.string.chat_branch_about), onClick = onBranch)
    val reader = LocalStore.current.reader
    val reading = reader.reading == words
    Action(stringResource(if (reading) R.string.chat_aloud_stop else R.string.chat_aloud), icon = ChatIcons.Sound) {
        onDismiss()
        if (reading) reader.stop() else reader.read(words)
    }
    Action(stringResource(R.string.chat_share), icon = ChatIcons.Share) {
        onDismiss()
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words), null))
    }
}

/** Compose takes touches for it from 48 dp around. */
@Composable
private fun Small(
    icon: ImageVector,
    about: String,
    color: Color = Faint,
    onClick: () -> Unit,
) = Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) { Image(icon, null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(color)) }

@Composable
internal fun stepLabel(act: Act): String = stepWords(LocalContext.current, act)

/** Thoughts and tool calls, as they come while Claude works and folded to a line after. */
@Composable
internal fun WorkRun(
    item: ChatItem.Tools,
    live: Boolean,
    showThoughts: ChatThoughts,
) {
    var open by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    var all by remember { mutableStateOf(false) }
    val tap = rememberTap()
    val tools = item.steps.filter { it.act != null }
    val thoughts = item.steps.filter { it.act == null && it.detail.isNotBlank() }
    val latest = item.steps.last()
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        val act = latest.act
        val words =
            when {
                live && act == null -> AnnotatedString(stringResource(R.string.chat_thinking))
                live && latest.result != null -> AnnotatedString(stringResource(R.string.chat_waiting))
                live && act != null -> AnnotatedString(stepLabel(act))
                tools.isEmpty() -> AnnotatedString(stringResource(R.string.chat_thoughts))
                // The plan is shown over the work by itself.
                else -> doneWords(remember(tools, context) { tools.filter { it.act?.verb != Act.Verb.Plan }.ifEmpty { tools }.let { some -> some.singleOrNull()?.let { listOf(stepShown(context, it)) } ?: runDone(context, some) } })
            }
        // One that isn't the last was gone on from: it's told, not shouted.
        val failed = tools.count { it.failed && !it.refused }
        val pictures = if (open || largeText) emptyList() else tools.filter { lookedAt(it) != null }.distinctBy { it.detail }.takeLast(2).mapNotNull { key(it.id) { asSeen(it) } }
        WorkLine(open, { tap(); open = !open }, after = { if (pictures.isNotEmpty()) CompositionLocalProvider(LocalPictures provides remember(pictures) { Beside(pictures) }) { for (one in pictures) Mini(one) } }) { room ->
            if (live) Dots()
            OneLine(words, room, Work)
            if (live && latest.at > 0 && latest.result == null) BasicText(lasts(latest.at), style = Work, maxLines = 1, softWrap = false)
            if (tools.size == 1 && tools[0].refused) BasicText(stringResource(R.string.chat_step_refused), style = Work.copy(fontSize = 13.sp), maxLines = 1, softWrap = false)
            if (failed > 0) BasicText(if (tools.size == 1) stringResource(R.string.chat_step_failed) else stringResource(R.string.chat_steps_failed, failed), style = Work.copy(fontSize = 13.sp, color = Tone.bad), maxLines = 1, softWrap = false)
        }
        when {
            open -> Opened { Column(Modifier.padding(top = 6.dp).fillMaxWidth().outlined()) {
                // Hundreds at once would take a while to draw, and it's the latest that are looked for.
                val some = if (all || item.steps.size <= MANY + 5) item.steps else item.steps.takeLast(MANY)
                if (some.size < item.steps.size) {
                    Box(Modifier.fillMaxWidth().clickable { all = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        BasicText(stringResource(R.string.chat_steps_before, item.steps.size - some.size), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = Palette.accent))
                    }
                }
                some.forEachIndexed { i, step ->
                    Column(Modifier.lineAbove(i > 0 || some.size < item.steps.size)) {
                        if (step.act == null) {
                            if (step.detail.isNotBlank()) Thought(step.detail, Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp))
                        } else if (item.steps.size == 1) {
                            // The only one is named above.
                            Box(Modifier.padding(top = 8.dp)) { StepDetail(step) }
                        } else {
                            StepRow(step, step.act, opened[step.id] == true) {
                                tap()
                                opened[step.id] = opened[step.id] != true
                            }
                        }
                    }
                }
            } }
            // What it has in mind stays in sight while it acts on it.
            live -> thoughts.lastOrNull()?.let { Thought(it.detail, Modifier.padding(top = 6.dp)) }
            showThoughts == ChatThoughts.Always -> thoughts.forEach { Thought(it.detail, Modifier.padding(top = 6.dp)) }
        }
    }
}

/** One that went wrong didn't do it. */
private fun stepShown(
    context: Context,
    step: ChatStep,
) = if (step.failed) stepWords(context, step.act!!) to "" else stepDone(context, step.act!!)

private const val MANY = 40

/** What was done, how it ended if not well, and what of it there's to see. */
@Composable
internal fun StepRow(
    step: ChatStep,
    act: Act,
    open: Boolean,
    onClick: () -> Unit,
) {
    val bad = step.failed && !step.refused
    val context = LocalContext.current
    val done = step.result != null
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OneLine(if (done) doneWords(listOf(remember(step, context) { stepShown(context, step) })) else AnnotatedString(stepLabel(act)), Modifier.weight(1f, fill = false), Work)
            if (step.failed) {
                BasicText(stringResource(if (bad) R.string.chat_step_failed else R.string.chat_step_refused), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (bad) Tone.bad else Faint), maxLines = 1)
            } else if (changes(act) && !step.detail.endsWith(ChatThread.CUT)) {
                val change = remember(step.detail) { FileChange("", listOf(step.detail)) }
                BasicText(counts(change.added, change.removed), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp), maxLines = 1)
            }
            Glyph(if (open) Mark.Down else Mark.Right, Faint, 14)
        }
        if (!open && lookedAt(step) != null) asSeen(step)?.let { Mini(it) }
    }
    if (open) Opened { StepDetail(step) }
}

private fun changes(act: Act?) = act?.verb == Act.Verb.Edit || act?.verb == Act.Verb.Write

@Composable
internal fun Thought(
    text: String,
    modifier: Modifier = Modifier.padding(horizontal = 16.dp),
) = Box(modifier.fillMaxWidth().padding(bottom = 12.dp).bar(Tone.thought.copy(alpha = 0.7f))) {
        Box(Modifier.padding(start = 15.dp)) { SelectionContainer { Markdown(text.trim(), Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontStyle = FontStyle.Italic, color = Palette.foreground.copy(alpha = 0.75f))) } }
    }

@Composable
internal fun StepDetail(step: ChatStep) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val change = changes(step.act)
        val picture = step.act?.verb == Act.Verb.Read && isImage(step.detail)
        if (picture) asSeen(step)?.let { Thumbnail(it) } ?: Box(Modifier.size(96.dp, 120.dp).clip(RoundedCornerShape(16.dp)).background(Container)) else if (step.detail.isNotEmpty()) if (change) Change(step.detail) else CodeCard(if (step.act?.verb == Act.Verb.Run) stringResource(R.string.chat_behind_command) else null, step.detail, wraps = step.act?.verb != Act.Verb.Run || LocalStore.current.wraps, language = if (step.act?.verb == Act.Verb.Run) "sh" else null)
        // Why it was refused the user knows: it was them.
        val result = step.result?.takeIf { it.isNotEmpty() && !step.refused && (!change && !picture || step.failed) }
        if (result != null) {
            val pictured = stringResource(R.string.chat_step_picture)
            val words = remember(result, pictured) { result.replace("[image]", "[$pictured]") }
            CodeCard(stringResource(if (step.failed) R.string.chat_step_error else R.string.chat_step_result), words, wraps = remember(words) { isWords(words) })
        }
    }
}

@Composable
internal fun Note(
    item: ChatItem.Note,
    onContinue: (() -> Unit)?,
    /** Goes on by itself once the limit begins anew; null when it isn't to. */
    later: ChatLater?,
    /** Who isn't out of its limit. */
    others: List<ChatWho> = emptyList(),
    onOther: (ChatWho) -> Unit = {},
    onUndo: () -> Unit,
) {
    if (!item.error) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BasicText(item.text, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
            if (item.undo != null) Chip(stringResource(R.string.chat_undo), onClick = onUndo)
        }
        return
    }
    // It goes on by itself, or will: nothing broke.
    val tone = if (item.until > 0 || !item.canContinue) Tone.waiting else Tone.bad
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectionContainer { BasicText(item.text, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp)) }
        val login = LocalLogin.current
        // Fork: signed in again, it goes on from here.
        val out = ChatTrouble.told(LocalContext.current, item.text) == ChatTrouble.Login
        val who = ChatWho.of(item.text, stringResource(R.string.chat_trouble_login)) ?: ChatWho.Claude
        if (out) Pill(stringResource(R.string.chat_login), filled = true) { login(who) }
        if (ChatTrouble.told(LocalContext.current, item.text) == ChatTrouble.Missing) Pill(stringResource(R.string.chat_install), filled = true, onClick = LocalInstall.current)
        if ((out || ChatTrouble.told(LocalContext.current, item.text) == ChatTrouble.Missing) && onContinue != null) Pill(stringResource(R.string.chat_continue), onClick = onContinue) else if ("/login" in item.text) Pill(stringResource(R.string.chat_login), filled = true) { login(who) } else if (later != null) Later(item.until, later) else if (onContinue != null) Pill(stringResource(R.string.chat_continue), filled = true, onClick = onContinue)
        for (other in others) Pill(stringResource(R.string.chat_go_on_with, other.title)) { onOther(other) }
        if (item.crowded) {
            val context = LocalContext.current
            Pill(stringResource(R.string.chat_developer)) { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) } } }
        }
    }
}

internal class ChatLater(
    val planned: Boolean,
    val plan: () -> Unit,
    val drop: () -> Unit,
)

@Composable
private fun Later(
    until: Long,
    later: ChatLater,
) {
    val time = soon(LocalContext.current, until + 60_000L)
    if (!later.planned) return Pill(stringResource(R.string.chat_go_on_at, time), filled = true, onClick = later.plan)
    BasicText(stringResource(R.string.chat_go_on_planned, time), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium))
    Pill(stringResource(R.string.chat_go_on_drop), onClick = later.drop)
}
