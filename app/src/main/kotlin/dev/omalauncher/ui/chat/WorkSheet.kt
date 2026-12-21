package dev.omalauncher.ui.chat

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatDoing
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatTask
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.ChatThread
import dev.omalauncher.chat.FileChange
import dev.omalauncher.chat.runDone
import dev.omalauncher.theme.Palette
import dev.omalauncher.voice.Act

/** Fork: the work whose line was pressed: a turn's that's over, or one run of steps, which may still go on. */
internal data class WorkOf(
    val items: List<ChatItem>,
    val took: Long = 0,
    val plan: TurnRow.Plan? = null,
)

internal sealed interface WorkRow {
    val key: String

    /** What Claude said between its steps, or thought. */
    data class Said(
        override val key: String,
        val text: String,
        val thought: Boolean,
    ) : WorkRow

    data class Did(
        override val key: String,
        val step: ChatStep,
        val act: Act,
    ) : WorkRow

    /** What has a look of its own: agents, what ended in the background, notes. */
    data class Other(
        override val key: String,
        val item: ChatItem,
    ) : WorkRow
}

internal fun workRows(items: List<ChatItem>): List<WorkRow> =
    items.flatMap { item ->
        when (item) {
            is ChatItem.Reply -> listOfNotNull(shownWords(item).takeIf { it.isNotEmpty() }?.let { WorkRow.Said("r${item.key}", it, false) })
            is ChatItem.Tools ->
                if (item.ofAgents) {
                    listOf(WorkRow.Other("a${item.key}", item))
                } else {
                    item.steps.mapIndexedNotNull { n, step ->
                        val act = step.act
                        if (act != null) WorkRow.Did("s${item.key}-$n", step, act) else if (step.detail.isNotBlank()) WorkRow.Said("s${item.key}-$n", step.detail.trim(), true) else null
                    }
                }
            else -> listOf(WorkRow.Other("o${item.key}", item))
        }
    }

/** What the work came to, in words. */
@Composable
private fun workTitle(items: List<ChatItem>): String {
    val context = LocalContext.current
    val all = items.filterIsInstance<ChatItem.Tools>().flatMap { it.steps }
    val tools = all.filter { it.act != null }
    val did = remember(tools, context) { doneOf(context, tools) }
    return when {
        did.isNotEmpty() -> did
        tools.isNotEmpty() -> pluralStringResource(R.plurals.chat_steps, tools.size, tools.size)
        all.isNotEmpty() -> stringResource(R.string.chat_thoughts)
        else -> stringResource(R.string.chat_waited)
    }
}

private fun doneOf(
    context: Context,
    tools: List<ChatStep>,
): String {
    val some = tools.filter { it.act?.verb != Act.Verb.Plan }.ifEmpty { tools }
    val parts = some.singleOrNull()?.let { return doneOf(context, it) } ?: runDone(context, some)

    fun told(of: List<Pair<String, String>>) = of.joinToString(", ") { (words, what) -> "$words $what".trim() }
    // It's a title: how much there was is under it, and what, below.
    return if (parts.size > 3) context.getString(R.string.chat_work_and_more, told(parts.take(2))) else told(parts)
}

/** Without the colors that tell what was looked for from the words around it, that's in quotes. */
private fun doneOf(
    context: Context,
    step: ChatStep,
): String {
    val (words, what) = stepShown(context, step)
    val sought = step.act?.verb == Act.Verb.Search || step.act?.verb == Act.Verb.SearchWeb
    return if (what.isEmpty()) words else words + " " + if (sought) context.getString(R.string.chat_sought, what) else what
}

/** All that was done for an answer, as the Claude app shows it: a line down the steps, and each opens as a page of the same sheet. */
@Composable
internal fun WorkSheet(
    store: ChatStore,
    session: ChatSession,
    work: WorkOf,
    onTask: (ChatTask) -> Unit,
    onAgent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // It may go on while it's looked at.
    val now = session.items.toList().associateBy { it.key }
    val goesOn = session.busy && work.items.any { it.key == session.items.lastOrNull()?.key }
    val items = work.items.map { now[it.key] ?: it }.let { if (store.thoughts == ChatThoughts.Never) withoutThoughts(it, false) else it }
    val rows = workRows(items)
    val thinks = goesOn && session.doing == ChatDoing.Thinking
    val steps = items.sumOf { item -> (item as? ChatItem.Tools)?.steps?.count { it.act != null } ?: 0 }
    val count = if (steps > 1) pluralStringResource(R.plurals.chat_steps, steps, steps) else null
    val took = if (work.took > 0) stringResource(if (steps > 0) R.string.chat_worked else R.string.chat_waited_for, duration(work.took)) else null

    fun runs(row: WorkRow.Did) = goesOn && (session.atWork(row.step) || row.step.result == null && row == rows.last())
    // One goes before the other comes: two texts through each other can't be read.
    var asked by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<String?>(null) }
    val there = remember { Animatable(1f) }
    LaunchedEffect(asked) {
        if (asked != page) there.animateTo(0f, tween(90))
        page = asked
        there.animateTo(1f, tween(170))
    }
    val open = page?.let { key -> rows.firstOrNull { it.key == key } }
    val list = rememberLazyListState(if (goesOn) (rows.size - 1).coerceAtLeast(0) else 0)
    val faded = Modifier.graphicsLayer { alpha = there.value }
    Sheet(
        if (open != null) titleOf(open, open is WorkRow.Did && runs(open)) else workTitle(items),
        onDismiss,
        half = true,
        about = if (open != null) (open as? WorkRow.Did)?.let { stateOf(it.step, runs(it)) } else listOfNotNull(took, count).joinToString(" · ").ifEmpty { null },
        onBack = if (open != null) ({ asked = null }) else null,
        shown = { there.value },
    ) {
        val bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        if (open != null) {
            val grow = LocalGrow.current
            val scroll = rememberScrollState()
            LaunchedEffect(open.key) {
                // Once it's known how much there is.
                repeat(2) { withFrameNanos {} }
                if (scroll.maxValue > 0) grow()
            }
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).then(faded).verticalScroll(scroll).padding(top = 4.dp, bottom = bottom)) {
                when (open) {
                    is WorkRow.Said -> SelectionContainer(Modifier.padding(horizontal = 8.dp)) { Markdown(open.text, Sans.copy(fontSize = 15.sp, lineHeight = 22.sp)) }
                    is WorkRow.Did -> StepDetail(open.step)
                    is WorkRow.Other -> Unit
                }
            }
            return@Sheet
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).then(faded), state = list, contentPadding = PaddingValues(bottom = bottom)) {
            if (work.plan != null) item(key = "plan") { Box(Modifier.padding(bottom = 10.dp)) { Checklist(work.plan.lines, false) } }
            itemsIndexed(rows, key = { _, row -> row.key }) { i, row ->
                val before = i > 0 && rows[i - 1] !is WorkRow.Other
                val after = if (i < rows.lastIndex) rows[i + 1] !is WorkRow.Other else thinks
                when (row) {
                    is WorkRow.Said -> SaidRow(row, before, after) { asked = row.key }
                    is WorkRow.Did -> DidRow(row, runs(row), before, after) { asked = row.key }
                    is WorkRow.Other ->
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            when (val item = row.item) {
                                is ChatItem.Tools -> AgentRun(session, item, onAgent)
                                // Its marks on the line of all the others.
                                is ChatItem.Woke -> Box(Modifier.padding(start = if (item.ended.all { it.said.isEmpty() }) 18.dp else 0.dp, end = 8.dp)) { WokeLine(item, onTask) }
                                is ChatItem.Note -> Note(item, null, null) { session.undoBack(item) }
                                else -> Unit
                            }
                        }
                }
            }
            if (thinks) {
                item(key = "thinks") {
                    Stage({ Spot(Palette.accent, 8) }, null, rows.isNotEmpty() && rows.last() !is WorkRow.Other, false, { BasicText(stringResource(R.string.chat_thinking), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint)) })
                }
            }
        }
    }
}

@Composable
private fun titleOf(
    row: WorkRow,
    runs: Boolean,
): String =
    when (row) {
        is WorkRow.Said -> stringResource(if (row.thought) R.string.chat_thoughts else R.string.chat_work_said)
        is WorkRow.Did -> labelOf(row, runs)
        is WorkRow.Other -> ""
    }

@Composable
private fun labelOf(
    row: WorkRow.Did,
    runs: Boolean,
): String {
    val context = LocalContext.current
    return if (row.step.result != null || !runs) remember(row.step, context) { doneOf(context, row.step) } else stepLabel(row.act)
}

/** How it ended, or how long it's at it. */
@Composable
private fun stateOf(
    step: ChatStep,
    runs: Boolean,
): String =
    when {
        step.refused -> stringResource(R.string.chat_step_refused)
        step.failed -> stringResource(R.string.chat_step_failed)
        !runs -> stringResource(R.string.chat_step_done)
        step.at > 0 -> lasts(step.at)
        else -> stringResource(R.string.chat_step_goes)
    }.replaceFirstChar(Char::uppercase)

@Composable
private fun SaidRow(
    row: WorkRow.Said,
    before: Boolean,
    after: Boolean,
    onClick: () -> Unit,
) {
    // Short words are all there already.
    var more by remember(row.text) { mutableStateOf(false) }
    val words = remember(row.text) { plain(row.text.take(START)).replace(Regex("\\s+"), " ") }
    Stage(
        icon = { Spot(if (row.thought) Tone.thought else Faint, 8) },
        onClick = onClick.takeIf { more || row.text.length > START },
        before = before,
        after = after,
        words = { BasicText(words, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = if (row.thought) Faint else Palette.foreground), maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { more = it.hasVisualOverflow }) },
    )
}

@Composable
private fun DidRow(
    row: WorkRow.Did,
    runs: Boolean,
    before: Boolean,
    after: Boolean,
    onClick: () -> Unit,
) {
    val step = row.step
    val bad = step.failed && !step.refused
    Stage(
        icon = { if (runs) Dots() else Image(iconOf(row.act.verb), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(if (bad) Tone.bad else Palette.foreground)) },
        onClick = onClick.takeIf { step.detail.isNotEmpty() || !step.result.isNullOrEmpty() },
        before = before,
        after = after,
        words = {
            BasicText(labelOf(row, runs), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val small = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint)
            if (step.failed) {
                BasicText(stringResource(if (bad) R.string.chat_step_failed else R.string.chat_step_refused), style = if (bad) small.copy(color = Tone.bad) else small)
            } else if (runs && step.at > 0) {
                BasicText(lasts(step.at), style = small)
            } else if (changes(row.act) && !step.detail.endsWith(ChatThread.CUT)) {
                val change = remember(step.detail) { FileChange("", listOf(step.detail)) }
                if (change.added + change.removed > 0) BasicText(counts(change.added, change.removed), style = small)
            }
        },
        beside = { if (lookedAt(step) != null) asSeen(step)?.let { CompositionLocalProvider(LocalPictures provides remember(it) { Beside(listOf(it)) }) { Mini(it) } } },
    )
}

/** One row down the line: [before] and [after] are whether the line goes on to its neighbours. */
@Composable
private fun Stage(
    icon: @Composable () -> Unit,
    /** Null when there's no more to see. */
    onClick: (() -> Unit)?,
    before: Boolean,
    after: Boolean,
    words: @Composable ColumnScope.() -> Unit,
    beside: @Composable () -> Unit = {},
) {
    val line = Palette.foreground.copy(alpha = 0.18f)
    // As high as the words' first line, whatever their size.
    val first = with(LocalDensity.current) { 23.sp.toDp() }.coerceAtLeast(24.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = 24.dp.toPx()
                val middle = (11.dp + first / 2).toPx()
                val gap = 15.dp.toPx()
                if (before) drawLine(line, Offset(x, 0f), Offset(x, middle - gap), 1.dp.toPx())
                if (after) drawLine(line, Offset(x, middle + gap), Offset(x, size.height), 1.dp.toPx())
            }.clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(24.dp, first), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f).padding(top = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp), content = words)
        beside()
        // What can't be opened ends where the others do.
        Box(Modifier.size(14.dp, first), contentAlignment = Alignment.Center) { if (onClick != null) Glyph(Mark.Right, Faint, 14) }
    }
}

private const val START = 400

private fun iconOf(verb: Act.Verb): ImageVector =
    when (verb) {
        Act.Verb.Run -> StepIcons.Run
        Act.Verb.Read -> StepIcons.Read
        Act.Verb.Write, Act.Verb.Edit -> StepIcons.Edit
        Act.Verb.Delete -> StepIcons.Delete
        Act.Verb.Search -> StepIcons.Search
        Act.Verb.SearchWeb -> StepIcons.Web
        Act.Verb.Subtask -> StepIcons.Agent
        Act.Verb.Plan -> StepIcons.Plan
        Act.Verb.Tool -> StepIcons.Tool
    }

/** Drawn in lines, all of one width, so none is heavier than the words beside it. */
private object StepIcons {
    private fun icon(
        name: String,
        path: String,
    ) = ImageVector
        .Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

    val Run by lazy { icon("run", "M4,6.5l5.5,5.5L4,17.5M12.5,18H20") }
    val Read by lazy { icon("read", "M12,7C10.4,5.6 8,5 3.5,5v13c4.5,0 6.9,0.6 8.5,2c1.6,-1.4 4,-2 8.5,-2V5C16,5 13.6,5.6 12,7zM12,7v13") }
    val Edit by lazy { icon("edit", "M4,20l0.9,-4.2L15.7,5l3.3,3.3L8.2,19.1zM13.4,7.3l3.3,3.3") }
    val Delete by lazy { icon("delete", "M5,7h14M9.5,7V4.5h5V7M7,7l0.8,13h8.4L17,7") }
    val Search by lazy { icon("search", "M10.5,4.5a6,6 0 1,0 0.01,0zM15,15l4.5,4.5") }
    val Web by lazy { icon("web", "M12,3.5a8.5,8.5 0 1,0 0.01,0zM3.5,12h17M12,3.5c4,4.5 4,12.5 0,17M12,3.5c-4,4.5 -4,12.5 0,17") }
    val Agent by lazy { icon("agent", "M12,4.5a3.7,3.7 0 1,0 0.01,0zM5,19.5c0.6,-3.6 3.4,-5 7,-5s6.4,1.4 7,5") }
    val Plan by lazy { icon("plan", "M4,6.5h1.5M9,6.5h11M4,12h1.5M9,12h11M4,17.5h1.5M9,17.5h11") }
    val Tool by lazy { icon("tool", "M4,8.5h16v11H4zM9,8.5V5h6v3.5M4,13h16") }
}
