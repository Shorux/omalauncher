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
import dev.omalauncher.chat.lastWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fork: why Claude goes on by itself, between its answer before and the next. */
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
            }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onTask(ChatTask(ended.id, ended.about)) }.heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Glyph(if (bad || ended.how == ChatEnded.How.Stopped) Mark.Close else Mark.Check, if (bad) Tone.bad else Faint, 12)
            BasicText(stringResource(words, ended.about), Modifier.weight(1f), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (bad) Tone.bad else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.at > 0) BasicText(clock(item.at), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
        }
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

/** What something in the background has said so far, and what it is. */
@Composable
internal fun TaskSheet(
    store: ChatStore,
    session: ChatSession,
    task: ChatTask,
    onDismiss: () -> Unit,
) = Sheet(task.about, onDismiss) {
    val running = session.tasks.any { it.id == task.id }
    val known = remember(task, running) { behind(session.items.toList(), task.id) }
    Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (running) Spot(Tone.working, 8)
        val state = stringResource(if (running) R.string.chat_behind_runs else R.string.chat_behind_over)
        BasicText(if (running && known != null && known.began > 0) state + " · " + since(known.began) else state, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (running) Tone.working else Faint))
    }
    // Empty is nothing yet, null is that there's none to be seen.
    val said by produceState<String?>("", known, running) {
        while (true) {
            value = withContext(Dispatchers.IO) { known?.output?.let(store::file)?.let { runCatching { lastWords(it) }.getOrNull() } }
            if (!running) break
            delay(1000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val words = said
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
