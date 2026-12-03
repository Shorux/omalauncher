package dev.omalauncher.ui.chat

import androidx.compose.foundation.layout.FlowRow
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.FileChange
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.style.TextAlign
import android.text.format.DateUtils
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatConnector
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.soon
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.decodeSampled
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun UserBubble(
    item: ChatItem.User,
    onHold: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)).background(Palette.accent.copy(alpha = 0.2f)).combinedClickable(interactionSource = null, indication = null, onLongClick = onHold) {}.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.text.isNotEmpty()) {
                val long = item.text.length > 700 || item.text.count { it == '\n' } > 12
                var whole by remember { mutableStateOf(!long) }
                val here = LocalFinding.current?.at?.key == item.key
                LaunchedEffect(here) { if (here) whole = true }
                FoundBlock(item.key, 0) { BasicText(withFound(item.text), style = Sans, maxLines = if (whole) Int.MAX_VALUE else 10, overflow = TextOverflow.Ellipsis) }
                if (long) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { whole = !whole }.padding(vertical = 6.dp)) {
                        BasicText(stringResource(if (whole) R.string.chat_less else R.string.chat_whole), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Palette.accent))
                    }
                }
            }
            for (file in item.files.filter(::isImage)) Thumbnail(file)
            for (file in item.files.filterNot(::isImage)) FileCard(file)
        }
        if (item.at > 0) BasicText(clock(item.at), Modifier.padding(end = 6.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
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
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(if (fold.took > 0) stringResource(R.string.chat_worked, duration(fold.took)) + " · " + count else count, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
        Glyph(if (open) Mark.Up else Mark.Down, Faint, 14)
        Box(Modifier.weight(1f).height(1.dp).background(Palette.foreground.copy(alpha = 0.12f)))
    }
}

@Composable
internal fun SmallPicture(path: String) {
    val store = LocalStore.current
    val image by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { store.file(path)?.let { f -> runCatching { decodeSampled(f, 160, maxBytes = 8L * 1024 * 1024) }.getOrNull()?.asImageBitmap() } } }
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Container)) { image?.let { Image(it, shownName(path), Modifier.size(64.dp), contentScale = ContentScale.Crop) } }
}

/** Without the time [ChatSession] puts in front, which keeps two photos of the same name apart. */
internal fun shownName(path: String) = path.substringAfterLast('/').replace(Regex("^\\d{13}-"), "")

@Composable
internal fun Thumbnail(path: String) {
    val store = LocalStore.current
    val openFile = LocalOpenFile.current
    var read by remember(path) { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { store.file(path)?.let { f -> runCatching { decodeSampled(f, 400, maxBytes = 16L * 1024 * 1024) }.getOrNull()?.asImageBitmap() } }
        read = true
    }
    image?.let { Image(it, shownName(path), Modifier.widthIn(max = 220.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).clickable { openFile(path) }, contentScale = ContentScale.Fit) }
        ?: if (read) FileCard(path) else Box(Modifier.size(52.dp))
}

@Composable
internal fun Reply(
    item: ChatItem.Reply,
    /** The turn's last words, the answer: what's said between steps has nothing to copy. */
    answer: Boolean,
    changes: List<FileChange>,
    /** Files for the user. */
    given: List<String>,
    onChanges: () -> Unit,
    onMore: () -> Unit,
) {
    val words = shownWords(item)
    if (words.isEmpty()) return
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        SelectionContainer { Markdown(words, Sans, item.key) }
        Given(given, words)
        if (changes.isNotEmpty()) Changed(changes, onChanges)
        if (answer) {
            FlowRow(Modifier.padding(top = 2.dp), itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Small(stringResource(R.string.chat_copy)) { copyText(context, words) }
                Small(stringResource(R.string.chat_more), onClick = onMore)
                val reader = LocalStore.current.reader
                if (reader.reading == words) Small(stringResource(R.string.chat_aloud_stop), Palette.accent, reader::stop)
                if (item.at > 0) BasicText(clock(item.at), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
            }
        }
    }
}

@Composable
internal fun AnswerMenu(
    item: ChatItem.Reply,
    onBranch: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_answer_menu), onDismiss) {
    val context = LocalContext.current
    val words = shownWords(item)
    Action(stringResource(R.string.chat_branch), icon = ChatIcons.Branch, about = stringResource(R.string.chat_branch_about), onClick = onBranch)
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

@Composable
private fun Small(
    text: String,
    color: Color = Faint,
    onClick: () -> Unit,
) = Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 12.dp)) { BasicText(text, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = color)) }

@Composable
internal fun stepLabel(act: Act): String {
    ChatConnector.of(act.what)?.let { connector ->
        val does =
            when (connector.does) {
                ChatConnector.Does.Find -> stringResource(R.string.chat_does_find)
                ChatConnector.Does.Look -> stringResource(R.string.chat_does_look)
                ChatConnector.Does.Create -> stringResource(R.string.chat_does_create)
                ChatConnector.Does.Save -> stringResource(R.string.chat_does_save)
                ChatConnector.Does.Edit -> stringResource(R.string.chat_does_edit)
                ChatConnector.Does.Delete -> stringResource(R.string.chat_does_delete)
                ChatConnector.Does.Send -> stringResource(R.string.chat_does_send)
                null -> connector.tool
            }
        return connector.name + ": " + does + if (connector.about.isEmpty()) "" else " " + stringResource(R.string.chat_quoted, connector.about)
    }
    val own =
        when (act.what) {
            "AskUserQuestion" -> R.string.chat_step_question
            "ExitPlanMode", "EnterPlanMode" -> R.string.chat_step_plan_ready
            "ToolSearch" -> R.string.chat_step_tools
            "Monitor", "TaskOutput" -> R.string.chat_step_watch
            "TaskStop" -> R.string.chat_step_task_stop
            "SendMessage" -> R.string.chat_step_message
            SEND_FILE -> R.string.chat_step_file
            else -> null
        }.takeIf { act.verb == Act.Verb.Tool }
    val verb =
        stringResource(
            when (act.verb) {
                Act.Verb.Run -> R.string.chat_step_run
                Act.Verb.Read -> R.string.chat_step_read
                Act.Verb.Write -> R.string.chat_step_write
                Act.Verb.Edit -> R.string.chat_step_edit
                Act.Verb.Delete -> R.string.chat_step_delete
                Act.Verb.Search -> R.string.chat_step_search
                Act.Verb.SearchWeb -> R.string.chat_step_web
                Act.Verb.Subtask -> R.string.chat_step_subtask
                Act.Verb.Plan -> R.string.chat_step_plan
                Act.Verb.Tool -> own ?: R.string.chat_step_tool
            },
        )
    // What a command is run for says it all.
    return if (act.what.isEmpty() || own != null) verb else if (act.verb == Act.Verb.Run) act.what.replaceFirstChar { it.uppercase() } else "$verb: ${act.what}"
}

/** Thoughts and tool calls, as they come while Claude works and folded to a line after. */
@Composable
internal fun WorkRun(
    item: ChatItem.Tools,
    live: Boolean,
    showThoughts: ChatThoughts,
) {
    var open by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val tools = item.steps.filter { it.act != null }
    val thoughts = item.steps.filter { it.act == null && it.detail.isNotBlank() }
    val latest = item.steps.last()
    // Done and folded, it's as small as a chip: the answers are what's read.
    val small = !live && !open && (showThoughts != ChatThoughts.Always || thoughts.isEmpty())
    val wide = if (small) Modifier else Modifier.fillMaxWidth()
    Column(wide.clip(RoundedCornerShape(if (small) 16.dp else 20.dp)).background(Container)) {
        Row(
            wide.clickable { open = !open }.heightIn(min = if (small) 32.dp else 40.dp).padding(horizontal = 16.dp, vertical = if (small) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (live) Pulse()
            val act = latest.act
            val label =
                when {
                    live && act == null -> stringResource(R.string.chat_thinking)
                    live && latest.result != null -> stringResource(R.string.chat_waiting)
                    live && act != null -> stepLabel(act)
                    tools.isEmpty() -> stringResource(R.string.chat_thoughts)
                    tools.size == 1 -> stepLabel(tools[0].act!!)
                    else -> pluralStringResource(R.plurals.chat_steps, tools.size, tools.size)
                }
            BasicText(label, Modifier.weight(1f, fill = !small), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = if (live) Palette.foreground else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (live && latest.at > 0 && latest.result == null) BasicText(since(latest.at), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            if (tools.any { it.failed }) Box(Modifier.size(8.dp).clip(CircleShape).background(Tone.bad))
            Glyph(if (open) Mark.Up else Mark.Down, Faint, 14)
        }
        when {
            open ->
                for (step in item.steps) {
                    val act = step.act
                    if (act == null) {
                        if (step.detail.isNotBlank()) Thought(step.detail)
                        continue
                    }
                    val shown = opened[step.id] ?: (item.steps.size == 1)
                    BasicText(
                        stepLabel(act),
                        Modifier.fillMaxWidth().clickable { opened[step.id] = !shown }.padding(horizontal = 16.dp, vertical = 9.dp),
                        style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (step.failed) Tone.bad else Palette.foreground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (shown) StepDetail(step)
                }
            // What it has in mind stays in sight while it acts on it.
            live -> thoughts.lastOrNull()?.let { Thought(it.detail) }
            showThoughts == ChatThoughts.Always -> thoughts.forEach { Thought(it.detail) }
        }
    }
}

@Composable
private fun Thought(text: String) =
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(Tone.thought.copy(alpha = 0.7f)))
        Box(Modifier.padding(start = 12.dp)) { SelectionContainer { Markdown(text.trim(), Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontStyle = FontStyle.Italic, color = Palette.foreground.copy(alpha = 0.75f))) } }
    }

@Composable
private fun StepDetail(step: ChatStep) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val change = step.act?.verb == Act.Verb.Edit || step.act?.verb == Act.Verb.Write
        val picture = step.act?.verb == Act.Verb.Read && isImage(step.detail)
        if (picture) Thumbnail(step.detail) else if (step.detail.isNotEmpty()) if (change) Change(step.detail) else CodeCard(null, step.detail)
        step.result?.takeIf { it.isNotEmpty() && (!change && !picture || step.failed) }?.let { CodeCard(stringResource(if (step.failed) R.string.chat_step_error else R.string.chat_step_result), it) }
    }
}

/** A file's path, then its lines taken out and put in. */
@Composable
internal fun Change(detail: String) {
    val lines = remember(detail) { detail.lines() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f))) {
        val openFile = LocalOpenFile.current
        BasicText(folderName(lines.first()), Modifier.fillMaxWidth().clickable { openFile(lines.first()) }.padding(horizontal = 14.dp, vertical = 10.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Faint))
        BoxWithConstraints {
            val whole = maxWidth
            Column(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = whole).width(androidx.compose.foundation.layout.IntrinsicSize.Max).padding(bottom = 10.dp)) {
                for (line in lines.drop(1).take(MAX_LINES)) {
                    val tint = if (line.startsWith("+")) Palette.green else if (line.startsWith("-")) Palette.red else Color.Transparent
                    BasicText(line, Modifier.fillMaxWidth().background(tint.copy(alpha = if (tint == Color.Transparent) 0f else 0.16f)).padding(horizontal = 14.dp, vertical = 1.dp), style = CodeStyle, softWrap = false)
                }
            }
        }
        if (lines.size - 1 > MAX_LINES) BasicText(stringResource(R.string.chat_lines_more, lines.size - 1 - MAX_LINES), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Faint))
    }
}

private const val MAX_LINES = 200

@Composable
internal fun Note(
    item: ChatItem.Note,
    onContinue: (() -> Unit)?,
    /** Goes on by itself once the limit begins anew; null when it isn't to. */
    later: ChatLater?,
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
        if ("/login" in item.text) Pill(stringResource(R.string.chat_login), filled = true, onClick = login) else if (later != null) Later(item.until, later) else if (onContinue != null) Pill(stringResource(R.string.chat_continue), filled = true, onClick = onContinue)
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
