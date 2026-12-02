package dev.omalauncher.ui.chat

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
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.decodeSampled
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun UserBubble(item: ChatItem.User) {
    Box(Modifier.fillMaxWidth().padding(start = 40.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)).background(Palette.accent.copy(alpha = 0.2f)).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.text.isNotEmpty()) SelectionContainer { BasicText(item.text, style = Sans) }
            for (file in item.files.filter(::isImage)) Thumbnail(file)
            val openFile = LocalOpenFile.current
            for (file in item.files.filterNot(::isImage)) BasicText("📎 " + shownName(file), Modifier.clickable { openFile(file) }, style = Sans.copy(fontSize = 14.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Without the time [ChatSession] puts in front, which keeps two photos of the same name apart. */
internal fun shownName(path: String) = path.substringAfterLast('/').replace(Regex("^\\d{13}-"), "")

@Composable
private fun Thumbnail(path: String) {
    val store = LocalStore.current
    val openFile = LocalOpenFile.current
    val image by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { store.file(path)?.let { f -> runCatching { decodeSampled(f, 400, maxBytes = 16L * 1024 * 1024) }.getOrNull()?.asImageBitmap() } } }
    image?.let { Image(it, shownName(path), Modifier.widthIn(max = 220.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).clickable { openFile(path) }, contentScale = ContentScale.Fit) }
        ?: BasicText("📎 " + shownName(path), style = Sans.copy(fontSize = 14.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Reply(
    item: ChatItem.Reply,
    /** The turn's last words, the answer: what's said between steps has nothing to copy. */
    answer: Boolean,
) {
    if (item.text.isBlank()) return
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        SelectionContainer { Markdown(item.text.trim(), Sans) }
        if (answer) {
            Box(Modifier.padding(top = 2.dp).clip(RoundedCornerShape(20.dp)).clickable { copyText(context, item.text.trim()) }.padding(vertical = 10.dp)) {
                BasicText(stringResource(R.string.chat_copy), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            }
        }
    }
}

@Composable
internal fun stepLabel(act: Act): String {
    val own =
        when (act.what) {
            "AskUserQuestion" -> R.string.chat_step_question
            "ExitPlanMode", "EnterPlanMode" -> R.string.chat_step_plan_ready
            "ToolSearch" -> R.string.chat_step_tools
            "Monitor", "TaskOutput" -> R.string.chat_step_watch
            "TaskStop" -> R.string.chat_step_task_stop
            "SendMessage" -> R.string.chat_step_message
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
    return if (act.what.isEmpty() || own != null) verb else "$verb: ${act.what}"
}

/** Thoughts and tool calls, as they come while Claude works and folded to a line after. */
@Composable
internal fun WorkRun(
    item: ChatItem.Tools,
    live: Boolean,
    openThoughts: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val tools = item.steps.filter { it.act != null }
    val thoughts = item.steps.filter { it.act == null && it.detail.isNotBlank() }
    val latest = item.steps.last()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val act = latest.act
            val label =
                when {
                    live && act == null -> stringResource(R.string.chat_thinking)
                    live && act != null -> stepLabel(act)
                    tools.isEmpty() -> stringResource(R.string.chat_thoughts)
                    tools.size == 1 -> stepLabel(tools[0].act!!)
                    else -> pluralStringResource(R.plurals.chat_steps, tools.size, tools.size)
                }
            BasicText(label, Modifier.weight(1f), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = if (live) Palette.foreground else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tools.any { it.failed }) Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.red))
            Glyph(if (open) Mark.Up else Mark.Down, Faint, 16)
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
                        Modifier.fillMaxWidth().clickable { opened[step.id] = !shown }.padding(horizontal = 16.dp, vertical = 11.dp),
                        style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (step.failed) Palette.red else Palette.foreground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (shown) StepDetail(step)
                }
            // What it has in mind stays in sight while it acts on it.
            live -> thoughts.lastOrNull()?.let { Thought(it.detail) }
            openThoughts -> thoughts.forEach { Thought(it.detail) }
        }
    }
}

@Composable
private fun Thought(text: String) =
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(Palette.accent.copy(alpha = 0.5f)))
        Box(Modifier.padding(start = 12.dp)) { SelectionContainer { Markdown(text.trim(), Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontStyle = FontStyle.Italic, color = Palette.foreground.copy(alpha = 0.75f))) } }
    }

@Composable
private fun StepDetail(step: ChatStep) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val change = step.act?.verb == Act.Verb.Edit || step.act?.verb == Act.Verb.Write
        val picture = step.act?.verb == Act.Verb.Read && isImage(step.detail)
        if (picture) Thumbnail(step.detail) else if (step.detail.isNotEmpty()) if (change) Change(step.detail) else CodeCard("", step.detail)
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
        Column(Modifier.horizontalScroll(rememberScrollState()).width(androidx.compose.foundation.layout.IntrinsicSize.Max).padding(bottom = 10.dp)) {
            for (line in lines.drop(1).take(200)) {
                val tint = if (line.startsWith("+")) Palette.green else if (line.startsWith("-")) Palette.red else Color.Transparent
                BasicText(line, Modifier.fillMaxWidth().background(tint.copy(alpha = if (tint == Color.Transparent) 0f else 0.16f)).padding(horizontal = 14.dp, vertical = 1.dp), style = CodeStyle, softWrap = false)
            }
        }
    }
}

@Composable
internal fun Note(
    item: ChatItem.Note,
    onContinue: (() -> Unit)?,
) {
    if (!item.error) {
        BasicText(item.text, style = Sans.copy(fontSize = 14.sp, color = Faint))
        return
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.red.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectionContainer { BasicText(item.text, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp)) }
        val login = LocalLogin.current
        if ("/login" in item.text) Pill(stringResource(R.string.chat_login), filled = true, onClick = login) else if (onContinue != null) Pill(stringResource(R.string.chat_continue), filled = true, onClick = onContinue)
    }
}
