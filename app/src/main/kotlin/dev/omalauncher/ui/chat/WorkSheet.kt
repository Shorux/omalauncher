package dev.omalauncher.ui.chat

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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

/** All that was done for an answer, as the Claude app shows it: a line down the steps, and each opens where it stands. */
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
    val steps = items.sumOf { item -> (item as? ChatItem.Tools)?.steps?.count { it.act != null } ?: 0 }
    val count = if (steps > 1) pluralStringResource(R.plurals.chat_steps, steps, steps) else null
    val took = if (work.took > 0) stringResource(if (steps > 0) R.string.chat_worked else R.string.chat_waited_for, duration(work.took)) else null
    Sheet(workTitle(items), onDismiss, half = true, about = listOfNotNull(took, count).joinToString(" · ").ifEmpty { null }) {
        val opened = remember { mutableStateMapOf<String, Boolean>() }
        val list = rememberLazyListState(if (goesOn) (rows.size - 1).coerceAtLeast(0) else 0)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list, contentPadding = PaddingValues(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            if (work.plan != null) item(key = "plan") { Box(Modifier.padding(bottom = 10.dp)) { Checklist(work.plan.lines, false) } }
            itemsIndexed(rows, key = { _, row -> row.key }) { i, row ->
                val before = i > 0 && rows[i - 1] !is WorkRow.Other
                val after = i < rows.lastIndex && rows[i + 1] !is WorkRow.Other
                val open = opened[row.key] == true
                when (row) {
                    is WorkRow.Said -> SaidRow(row, open, before, after) { opened[row.key] = !open }
                    is WorkRow.Did -> DidRow(row, goesOn && session.atWork(row.step), open, before, after) { opened[row.key] = !open }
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
        }
    }
}

@Composable
private fun SaidRow(
    row: WorkRow.Said,
    open: Boolean,
    before: Boolean,
    after: Boolean,
    onClick: () -> Unit,
) {
    // Short words are all there already.
    var more by remember(row.text) { mutableStateOf(false) }
    val words = remember(row.text) { plain(row.text.take(START)).replace(Regex("\\s+"), " ") }
    val whole = more || row.text.length > START
    Stage(
        icon = { Spot(if (row.thought) Tone.thought else Faint, 8) },
        open = open,
        onClick = onClick.takeIf { whole || open },
        before = before,
        after = after,
        words = {
            val style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = if (row.thought) Faint else Palette.foreground)
            if (open) SelectionContainer { Markdown(row.text, style) } else BasicText(words, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { more = it.hasVisualOverflow })
        },
    )
}

@Composable
private fun DidRow(
    row: WorkRow.Did,
    runs: Boolean,
    open: Boolean,
    before: Boolean,
    after: Boolean,
    onClick: () -> Unit,
) {
    val step = row.step
    val bad = step.failed && !step.refused
    val context = LocalContext.current
    val done = step.result != null
    Stage(
        icon = { if (runs) Dots() else Image(iconOf(row.act.verb), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(if (bad) Tone.bad else Palette.foreground)) },
        open = open,
        onClick = onClick,
        before = before,
        after = after,
        words = {
            val words = if (done) remember(step, context) { doneOf(context, step) } else stepLabel(row.act)
            BasicText(words, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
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
        beside = { if (!open && lookedAt(step) != null) asSeen(step)?.let { CompositionLocalProvider(LocalPictures provides remember(it) { Beside(listOf(it)) }) { Mini(it) } } },
        detail = { StepDetail(step) },
    )
}

/** One row down the line: [before] and [after] are whether the line goes on to its neighbours. */
@Composable
private fun Stage(
    icon: @Composable () -> Unit,
    open: Boolean,
    /** Null when there's no more to see. */
    onClick: (() -> Unit)?,
    before: Boolean,
    after: Boolean,
    words: @Composable ColumnScope.() -> Unit,
    beside: @Composable () -> Unit = {},
    detail: (@Composable () -> Unit)? = null,
) {
    val line = Palette.foreground.copy(alpha = 0.18f)
    // As high as the words' first line, whatever their size.
    val first = with(LocalDensity.current) { 23.sp.toDp() }.coerceAtLeast(24.dp)
    val place = remember { BringIntoViewRequester() }
    val grow = LocalGrow.current
    var was by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open == was) return@LaunchedEffect
        was = open
        if (!open) return@LaunchedEffect
        grow()
        // As high as it's going to be.
        repeat(GROWS_FRAMES) { withFrameNanos {} }
        place.bringIntoView()
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(place)) {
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
            if (onClick != null) {
                val turn by animateFloatAsState(if (open) 90f else 0f, spring(stiffness = Spring.StiffnessMediumLow))
                Box(Modifier.size(14.dp, first), contentAlignment = Alignment.Center) { Box(Modifier.rotate(turn)) { Glyph(Mark.Right, Faint, 14) } }
            }
        }
        if (detail != null) AnimatedVisibility(open, enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(), exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()) { detail() }
    }
}

private const val START = 400
private const val GROWS_FRAMES = 18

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
    val Read by lazy { icon("read", "M6,3.5h7.5L18,8v12.5H6zM13.5,3.5V8H18") }
    val Edit by lazy { icon("edit", "M4,20l0.9,-4.2L15.7,5l3.3,3.3L8.2,19.1zM13.4,7.3l3.3,3.3") }
    val Delete by lazy { icon("delete", "M5,7h14M9.5,7V4.5h5V7M7,7l0.8,13h8.4L17,7") }
    val Search by lazy { icon("search", "M10.5,4.5a6,6 0 1,0 0.01,0zM15,15l4.5,4.5") }
    val Web by lazy { icon("web", "M12,3.5a8.5,8.5 0 1,0 0.01,0zM3.5,12h17M12,3.5c4,4.5 4,12.5 0,17M12,3.5c-4,4.5 -4,12.5 0,17") }
    val Agent by lazy { icon("agent", "M12,4.5a3.7,3.7 0 1,0 0.01,0zM5,19.5c0.6,-3.6 3.4,-5 7,-5s6.4,1.4 7,5") }
    val Plan by lazy { icon("plan", "M4,6.5h1.5M9,6.5h11M4,12h1.5M9,12h11M4,17.5h1.5M9,17.5h11") }
    val Tool by lazy { icon("tool", "M4,8.5h16v11H4zM9,8.5V5h6v3.5M4,13h16") }
}
