package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import dev.omalauncher.chat.ended
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatEnded
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatTask
import dev.omalauncher.chat.behind
import dev.omalauncher.chat.endOf
import dev.omalauncher.chat.lastWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fork: why Claude went on by itself; seen only in its opened work. */
@Composable
internal fun WokeLine(
    item: ChatItem.Woke,
    onTask: (ChatTask) -> Unit,
) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (item.ended.any { it.said.isNotEmpty() }) 8.dp else 0.dp)) {
    for (ended in item.ended) {
        val bad = ended.how == ChatEnded.How.Failed
        if (ended.said.isNotEmpty()) {
            Report(ended, item.at) { onTask(ChatTask(ended.id, ended.about)) }
            continue
        }
        val words =
            when (ended.how) {
                ChatEnded.How.Done -> R.string.chat_behind_done
                ChatEnded.How.Failed -> R.string.chat_behind_failed
                ChatEnded.How.Stopped -> R.string.chat_behind_stopped
                ChatEnded.How.Told -> R.string.chat_behind_told
                ChatEnded.How.Lost -> if (ended.about.isEmpty()) R.string.chat_behind_unfinished_one else R.string.chat_behind_unfinished_of
            }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onTask(ChatTask(ended.id, ended.about)) }.heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(if (bad || ended.how == ChatEnded.How.Stopped || ended.how == ChatEnded.How.Lost) Mark.Close else Mark.Check, if (bad) Tone.bad else Faint, 12)
            BasicText(stringResource(words, ended.about), Modifier.weight(1f), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (bad) Tone.bad else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.at > 0) BasicText(clock(item.at), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
        }
    }
}

/** Of this chat: what's still at it in the background and what has ended, which the talk isn't filled with. */
@Composable
internal fun BehindSheet(
    session: ChatSession,
    onTask: (ChatTask) -> Unit,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_behind_all), onDismiss) {
    LaunchedEffect(session) { if (session.hasEarlier) session.loadAll() }
    val ended = remember(session.items.size, session.tasks.size) { ended(session.items.toList()) }
    for (task in session.tasks.toList()) {
        Behind(task.about, if (task.at > 0) runsFor(task.at) else null, R.string.chat_behind_runs, Tone.working, { Spot(Tone.working, 8) }) { onTask(task) }
    }
    for ((one, at) in ended) {
        val bad = one.how == ChatEnded.How.Failed
        val how =
            when (one.how) {
                ChatEnded.How.Done -> R.string.chat_behind_ok
                ChatEnded.How.Failed -> R.string.chat_behind_bad
                ChatEnded.How.Stopped -> R.string.chat_behind_halted
                ChatEnded.How.Lost -> R.string.chat_behind_unfinished
                ChatEnded.How.Told -> R.string.chat_behind_over
            }
        Behind(one.about, if (at > 0) clock(at) else null, how, if (bad) Tone.bad else Faint, { Glyph(if (one.how == ChatEnded.How.Done) Mark.Check else Mark.Close, if (bad) Tone.bad else Faint, 12) }) { onTask(ChatTask(one.id, one.about)) }
    }
    if (session.hasEarlier) Meaning(stringResource(R.string.chat_loading_earlier)) else if (session.tasks.isEmpty() && ended.isEmpty()) Meaning(stringResource(R.string.chat_behind_none))
}

@Composable
private fun Behind(
    about: String,
    time: String?,
    how: Int,
    color: Color,
    mark: @Composable () -> Unit,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) { mark() }
    Column(Modifier.weight(1f)) {
        BasicText(about.ifEmpty { stringResource(R.string.chat_behind_one) }, style = Sans, maxLines = 2, overflow = TextOverflow.Ellipsis)
        BasicText(listOfNotNull(stringResource(how), time).joinToString(" · "), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = color))
    }
}

/** An agent's, as it came: the whole of it and how it got there are a tap away. */
@Composable
private fun Report(
    ended: ChatEnded,
    at: Long,
    onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val bad = ended.how == ChatEnded.How.Failed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(if (bad) Mark.Close else Mark.Check, if (bad) Tone.bad else Faint, 12)
        BasicText(
            stringResource(if (bad) R.string.chat_agent_report_bad else R.string.chat_agent_report_of, ended.about),
            Modifier.weight(1f),
            style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (bad) Tone.bad else Faint),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (at > 0) BasicText(clock(at), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
    }
    BasicText(ended.said, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** For how long it has run: to the second at first, and once that's hours, in words. */
@Composable
internal fun runsFor(at: Long): String {
    val ago = laterThan(at)
    return if (ago >= 3_600_000L) duration(ago) else lasts(at)
}

/** How long ago [at] was, looked at again every so often. */
@Composable
private fun laterThan(at: Long): Long {
    val ago by produceState((System.currentTimeMillis() - at).coerceAtLeast(0), at) {
        while (true) {
            value = (System.currentTimeMillis() - at).coerceAtLeast(0)
            delay(20_000L)
        }
    }
    return ago
}

/** "In the background for 12 min: …": the time goes first, as a long name is cut off. */
@Composable
internal fun behindFor(task: ChatTask): String {
    val ago = if (task.at > 0) laterThan(task.at) else 0
    return if (ago < 60_000L) stringResource(R.string.chat_background_one, task.about) else stringResource(R.string.chat_background_for, duration(ago), task.about)
}

/** That nothing has come for long; nothing while that says nothing. */
@Composable
internal fun Silence(
    words: Int,
    last: Long,
    from: Long,
) {
    val ago = if (last > 0) laterThan(last) else 0
    if (ago >= from) BasicText(stringResource(words, duration(ago)), Modifier.padding(horizontal = 14.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
}

private const val SILENT_MS = 60_000L

/** What something in the background has said so far, and what it is. */
@Composable
internal fun TaskSheet(
    store: ChatStore,
    session: ChatSession,
    task: ChatTask,
    onDismiss: () -> Unit,
) = Sheet(task.about.ifEmpty { stringResource(R.string.chat_behind_one) }, onDismiss) {
    val now = session.tasks.firstOrNull { it.id == task.id }
    val running = now != null
    val known = remember(task, running) { behind(session.items.toList(), task.id) }
    val end = if (running) null else remember(task, session.items.size) { endOf(session.items.toList(), task.id) }
    // Empty is nothing yet, null is that there's none to be seen.
    val said by produceState<Pair<String?, Long>>("" to 0L, known, running) {
        while (true) {
            value = withContext(Dispatchers.IO) { known?.output?.let(store::file)?.let { file -> runCatching { lastWords(file) to file.lastModified() }.getOrNull() } ?: (null to 0L) }
            if (!running) break
            delay(1000)
        }
    }
    val words = said.first
    Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val how = end?.first?.how
        val bad = how == ChatEnded.How.Failed
        when {
            running -> Spot(Tone.working, 8)
            how == ChatEnded.How.Done -> Glyph(Mark.Check, Faint, 12)
            how != null -> Glyph(Mark.Close, if (bad) Tone.bad else Faint, 12)
        }
        val state =
            stringResource(
                when (how) {
                    null -> if (running) R.string.chat_behind_runs else R.string.chat_behind_over
                    ChatEnded.How.Done -> R.string.chat_behind_ok
                    ChatEnded.How.Failed -> R.string.chat_behind_bad
                    ChatEnded.How.Stopped -> R.string.chat_behind_halted
                    ChatEnded.How.Lost -> R.string.chat_behind_unfinished
                    ChatEnded.How.Told -> R.string.chat_behind_over
                },
            )
        val began = now?.at?.takeIf { it > 0 } ?: known?.began ?: 0
        val time = if (running && began > 0) runsFor(began) else end?.second?.takeIf { it > 0 }?.let { clock(it) }
        BasicText(listOfNotNull(state, time).joinToString(" · "), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (running) Tone.working else if (bad) Tone.bad else Faint))
    }
    // Whether it still moves. Of one that has said nothing at all it's said below.
    if (running && !words.isNullOrEmpty()) Silence(R.string.chat_behind_quiet, said.second, SILENT_MS)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            words == null -> if (!running || known?.output != null) BasicText(stringResource(R.string.chat_behind_gone), Modifier.padding(horizontal = 14.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
            words.isEmpty() -> BasicText(stringResource(if (running) R.string.chat_behind_silent else R.string.chat_behind_said_nothing), Modifier.padding(horizontal = 14.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
            else -> CodeCard(stringResource(R.string.chat_behind_said), words)
        }
        if (known != null && known.command.isNotEmpty()) CodeCard(stringResource(R.string.chat_behind_command), known.command, language = "sh")
        if (running) {
            Pill(stringResource(R.string.chat_stop), Modifier.fillMaxWidth().padding(top = 4.dp)) {
                session.stopTask(task)
                onDismiss()
            }
        }
    }
}
