package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatAgentWork
import dev.omalauncher.chat.ChatEnded
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.agentWork
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fork: the agents Claude gave work to at once, each with what it's at. */
@Composable
internal fun AgentRun(
    session: ChatSession,
    item: ChatItem.Tools,
    onAgent: (String) -> Unit,
) {
    var all by remember { mutableStateOf(false) }
    val tap = rememberTap()
    Column(Modifier.fillMaxWidth().outlined()) {
        if (item.steps.size > 1) BasicText(agentsDone(session, item), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
        val some = if (all || item.steps.size <= SHOWN + 1) item.steps else item.steps.take(SHOWN)
        some.forEachIndexed { i, step -> Box(Modifier.lineAbove(i > 0 || item.steps.size > 1)) { AgentRow(session, step) { onAgent(step.id) } } }
        if (some.size < item.steps.size) {
            Box(Modifier.fillMaxWidth().clickable { tap(); all = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                BasicText(stringResource(R.string.chat_agents_more, item.steps.size - some.size), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = Palette.accent))
            }
        }
    }
}

/** Its end goes out softly, so a line cut in half doesn't look like a fault. */
internal fun Modifier.fadeOut() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val from = size.height - 56.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), from, size.height), blendMode = BlendMode.DstIn)
}

private const val SHOWN = 5

/** One thinks for a minute or two, and it runs long commands. */
private const val SILENT_MS = 3 * 60_000L
private const val LONG = 900
private const val LONG_LINES = 14

@Composable
internal fun agentsDone(
    session: ChatSession,
    item: ChatItem.Tools,
): String {
    val working = item.steps.count { session.atWork(it) }
    return if (working == 0) stringResource(R.string.chat_agents, item.steps.size) else stringResource(R.string.chat_agents_done, item.steps.size - working, item.steps.size)
}

@Composable
private fun AgentRow(
    session: ChatSession,
    step: ChatStep,
    onClick: () -> Unit,
) {
    val agent = step.agent ?: return
    val working = session.atWork(step)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentMark(step, working)
        Column(Modifier.weight(1f)) {
            BasicText(agent.about, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val act = agent.act
            val words = if (!working) agent.said.replace('\n', ' ').takeIf { it.isNotEmpty() && agent.how == ChatEnded.How.Done } ?: (stateOf(step, false) + steps(agent.tools)) else if (act == null) stringResource(R.string.chat_agent_begins) else stepLabel(act)
            BasicText(words, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (bad(step, working)) Tone.bad else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val took = agent.ended - agent.began
        if (agent.began > 0 && (working || took > 0)) BasicText(if (working) runsFor(agent.began) else duration(took), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
    }
}

@Composable
private fun steps(tools: Int) = if (tools == 0) "" else " · " + pluralStringResource(R.plurals.chat_steps, tools, tools)

/** One that Claude Code never told the end of went with it. */
private fun bad(
    step: ChatStep,
    working: Boolean,
) = !working && (step.agent?.how == null || step.agent.how == ChatEnded.How.Failed)

@Composable
private fun AgentMark(
    step: ChatStep,
    working: Boolean,
) = Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
    if (working) Pulse() else if (step.agent?.how == ChatEnded.How.Done) Glyph(Mark.Check, Faint, 13) else Glyph(Mark.Close, if (bad(step, false)) Tone.bad else Faint, 12)
}

@Composable
private fun stateOf(
    step: ChatStep,
    working: Boolean,
): String =
    stringResource(
        when {
            working -> R.string.chat_working
            step.agent?.how == ChatEnded.How.Failed -> R.string.chat_agent_failed
            step.agent?.how == ChatEnded.How.Stopped -> R.string.chat_agent_stopped
            step.agent?.how == null -> R.string.chat_agent_cut
            else -> R.string.chat_agent_done
        },
    )

/** What one of them was given, did and came to. */
@Composable
internal fun AgentSheet(
    store: ChatStore,
    session: ChatSession,
    call: String,
    onAgent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val step = session.agentStep(call) ?: return
    val agent = step.agent ?: return
    val beside = session.items.firstNotNullOfOrNull { item -> (item as? ChatItem.Tools)?.steps?.takeIf { steps -> steps.any { it.id == step.id } } }.orEmpty()
    val working = session.atWork(step)
    val stopped = LocalContext.current.getString(R.string.chat_stopped)
    // Null is not read yet, and no file is the same as nothing done.
    var wrote by remember(step.id) { mutableLongStateOf(0L) }
    val work by produceState<ChatAgentWork?>(null, step.id, agent.id, working) {
        var read = -1L
        while (true) {
            val began = System.currentTimeMillis()
            val found =
                withContext(Dispatchers.IO) {
                    val file = store.agentFile(session.id, agent.id, step.id)
                    wrote = file?.lastModified() ?: 0L
                    val size = file?.length() ?: 0
                    if (size == read) null else runCatching { if (file == null) ChatAgentWork(emptyList(), null) else agentWork(file, stopped) }.getOrNull()?.also { read = size }
                }
            if (found != null) value = found
            if (!working) break
            // A long record is read less often.
            delay(maxOf(1500L, (System.currentTimeMillis() - began) * 5))
        }
    }
    Sheet(agent.about, onDismiss) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AgentMark(step, working)
            val took = agent.ended - agent.began
            val time = if (agent.began == 0L) null else if (working) runsFor(agent.began) else if (took > 0) duration(took) else null
            BasicText(
                listOfNotNull(stateOf(step, working), time).joinToString(" · ") + steps(agent.tools),
                Modifier.weight(1f),
                style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (working) Tone.working else if (bad(step, false)) Tone.bad else Faint),
            )
            if (working && agent.id.isNotEmpty() && !session.busyElsewhere) Chip(stringResource(R.string.chat_stop)) { session.stopAgent(agent) }
        }
        if (working) Silence(R.string.chat_agent_quiet, wrote, SILENT_MS)
        if (beside.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in beside) Chip(one.agent?.about.orEmpty(), one.id == step.id) { onAgent(one.id) }
            }
        }
        val report = if (working) null else work?.report
        if (report != null) {
            SheetHeading(stringResource(R.string.chat_agent_report))
            // What it did is under it: a long one is opened to be read.
            val long = report.length > LONG || report.count { it == '\n' } > LONG_LINES
            var whole by remember(step.id) { mutableStateOf(false) }
            val cut = long && !whole
            Box(Modifier.padding(horizontal = 14.dp).then(if (cut) Modifier.heightIn(max = 320.dp).clipToBounds().fadeOut().clickable { whole = true } else Modifier)) { SelectionContainer { Markdown(report, Sans) } }
            if (cut) Action(stringResource(R.string.chat_agent_whole), Palette.accent) { whole = true }
        }
        Did(store, step.id, work, working)
        if (step.detail.isNotBlank()) {
            var whole by remember(step.id) { mutableStateOf(false) }
            SheetHeading(stringResource(R.string.chat_agent_told))
            BasicText(
                step.detail,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).clickable { whole = !whole }.padding(14.dp),
                style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp),
                maxLines = if (whole) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The latest first: that's what it's at. */
@Composable
private fun Did(
    store: ChatStore,
    key: String,
    work: ChatAgentWork?,
    working: Boolean,
) {
    val words = if (working) listOfNotNull(work?.report) else emptyList()
    val did = (words + work?.did.orEmpty()).filter { it !is ChatStep || it.act != null || store.thoughts != ChatThoughts.Never }
    SheetHeading(stringResource(if (did.size > 1) R.string.chat_agent_did_latest else R.string.chat_agent_did))
    if (did.isEmpty()) {
        val nothing = if (work == null) R.string.chat_loading else if (working) R.string.chat_agent_begins else R.string.chat_agent_gone
        return BasicText(stringResource(nothing), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
    }
    var all by remember(key) { mutableStateOf(false) }
    val opened = remember(key) { mutableStateMapOf<String, Boolean>() }
    val some = if (all) did else did.take(MANY)
    Column(Modifier.fillMaxWidth().outlined()) {
        some.forEachIndexed { i, one ->
            Column(Modifier.lineAbove(i > 0)) {
                val act = (one as? ChatStep)?.act
                if (one !is ChatStep) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) { SelectionContainer { Markdown(one.toString(), Sans.copy(fontSize = 15.sp, lineHeight = 21.sp)) } }
                } else if (act == null) {
                    Thought(one.detail, Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp))
                } else {
                    StepRow(one, act, opened[one.id] == true) { opened[one.id] = opened[one.id] != true }
                }
            }
        }
        if (some.size < did.size) {
            Box(Modifier.fillMaxWidth().clickable { all = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                BasicText(stringResource(R.string.chat_agents_more, did.size - some.size), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = Palette.accent))
            }
        }
    }
}

private const val MANY = 30
