package dev.omalauncher.ui.chat

import android.os.SystemClock
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.unit.Dp
import dev.omalauncher.chat.ChatMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatAsk
import dev.omalauncher.chat.RAW
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.telegramAct
import dev.omalauncher.ui.Palette

/** Fork: for a moment it takes no touches: one meant for what was here before would agree to something unseen. */
@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    val came = remember { SystemClock.uptimeMillis() }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Container)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var early = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.changedToDownIgnoreConsumed() }) early = SystemClock.uptimeMillis() - came < UNSEEN_MS
                        if (early) event.changes.forEach { it.consume() }
                    }
                }
            }.verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

private const val UNSEEN_MS = 500L

/** What's asked, how many more wait, and a way out of it all: the field with its button is under the card. */
@Composable
private fun Head(
    session: ChatSession,
    title: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // TalkBack says that it has come: the field it took the place of may have been written in.
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            title()
            if (session.asks.size > 1) BasicText(stringResource(R.string.chat_asks_more, session.asks.size - 1), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
        }
        if (session.busy) RoundButton(Mark.Stop, stringResource(R.string.chat_stop), Palette.foreground, background = Container) { session.stop() }
    }
}

/** A long one is cut at first, softly, and opens by a tap with the buttons after it. */
@Composable
private fun Whole(
    text: String,
    max: Dp,
    content: @Composable (String) -> Unit,
) {
    val long = text.length > LONG || text.count { it == '\n' } >= LONG_LINES
    var open by rememberSaveable { mutableStateOf(false) }
    if (!long || open) return content(text)
    Column {
        Box(Modifier.heightIn(max = max).clipToBounds().fadeOut()) { content(text.take(LONG * 4)) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { open = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            BasicText(stringResource(R.string.chat_whole), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))
        }
    }
}

private const val LONG = 700
private const val LONG_LINES = 12

/** Wrapped, so that none of it is off the screen's edge. */
@Composable
private fun Command(text: String) =
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f)).padding(14.dp)) { SelectionContainer { BasicText(text, style = CodeStyle) } }

@Composable
internal fun Permission(
    session: ChatSession,
    ask: ChatAsk,
) {
    Card {
        val plan = ask.tool == "ExitPlanMode"
        Head(session) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!plan) Spot(Tone.waiting, 10)
                BasicText(wordsOf(session.who, if (plan) R.string.chat_ask_plan else R.string.chat_ask), style = if (plan) Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Tone.thought) else Sans.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold))
            }
        }
        val telegram = telegramAct(ask.tool) != null
        if (ask.agent != null) BasicText(stringResource(R.string.chat_agent_one, ask.agent), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val what = telegramTitle(ask) ?: stepLabel(ask.act)
        // A command Claude said nothing about is its own title: once is enough.
        if (!plan && !ask.act.what.startsWith(RAW) && !ask.detail.startsWith(what.removeSuffix("…"), ignoreCase = true)) BasicText(what, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint))
        if (ask.detail.isNotEmpty()) {
            when {
                plan -> Whole(ask.detail, 380.dp) { Markdown(it, Sans) }
                telegram -> Box(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) { TelegramFields(ask) }
                ask.tool == "Edit" || ask.tool == "Write" -> Whole(ask.detail, 220.dp) { Change(it) }
                else -> Whole(ask.detail, 220.dp) { Command(it) }
            }
        }
        if (ask.more > 0) BasicText(stringResource(R.string.chat_ask_unseen, ask.more), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Tone.waiting))
        val instead = ask.instead
        Field(instead, stringResource(if (plan) R.string.chat_plan_change else R.string.chat_instead), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(horizontal = 16.dp, vertical = 13.dp), lines = 4)
        val told = instead.text.isNotBlank()
        if (plan) {
            if (told) {
                Pill(stringResource(R.string.chat_plan_send_back), Modifier.fillMaxWidth(), filled = true) { session.deny(ask, instead.text.toString()) }
            } else {
                Pill(stringResource(R.string.chat_plan_edits), Modifier.fillMaxWidth(), filled = true) { session.begin(ask, ChatMode.Edits) }
                Pill(stringResource(R.string.chat_plan_asking), Modifier.fillMaxWidth()) { session.begin(ask, ChatMode.Ask) }
            }
            return@Card
        }
        if (told) {
            Pill(stringResource(R.string.chat_deny_and_say), Modifier.fillMaxWidth(), filled = true) { session.deny(ask, instead.text.toString()) }
            return@Card
        }
        Pills {
            Pill(stringResource(R.string.chat_deny)) { session.deny(ask) }
            Pill(stringResource(R.string.chat_allow), filled = true) { session.allow(ask, always = false) }
        }
        if (ask.offersAlways) Pill(stringResource(R.string.chat_allow_always), Modifier.fillMaxWidth()) { session.allow(ask, always = true) }
    }
}

@Composable
internal fun Questions(
    session: ChatSession,
    ask: ChatAsk,
) {
    val at = ask.at
    val q = ask.questions[at]
    val picked = ask.picks[at].orEmpty()
    val other = ask.own[at]

    fun answer(i: Int) = (ask.picks[i].orEmpty() + ask.own[i].text.toString().trim()).filter { it.isNotEmpty() }.joinToString(", ")
    Card {
        Head(session) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Spot(Tone.waiting, 10)
                BasicText(
                    if (ask.questions.size > 1) stringResource(R.string.chat_notify_of, at + 1, ask.questions.size) else wordsOf(session.who, R.string.chat_question),
                    style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint),
                )
            }
        }
        // In big letters the card is moved as one, with no second moving part in it.
        val apart = if (LocalDensity.current.fontScale > 1.3f) Modifier else Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())
        Column(apart, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(q.question, style = Sans.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold))
            if (q.many) BasicText(stringResource(R.string.chat_question_many), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
            for ((label, about) in q.options) {
                val on = label in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (on) Palette.accent.copy(alpha = 0.28f) else Container)
                        .selectable(on, role = if (q.many) Role.Checkbox else Role.RadioButton) {
                            ask.picks[at] = if (q.many) (if (on) picked - label else picked + label) else listOf(label)
                            if (!q.many) other.edit { replace(0, length, "") }
                        }.heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(label, style = Sans.copy(fontWeight = FontWeight.Medium))
                        if (label in q.advised) BasicText(stringResource(R.string.chat_question_advised), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = if (on) Palette.foreground else Palette.accent))
                        if (about.isNotEmpty() && about != label) BasicText(about, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (on) Palette.foreground.copy(alpha = 0.9f) else Faint))
                    }
                    // Its place is kept, so the words don't move.
                    if (q.many) {
                        val box = RoundedCornerShape(6.dp)
                        Box(Modifier.size(22.dp).clip(box).then(if (on) Modifier.background(Palette.accent) else Modifier.border(2.dp, Faint, box)), contentAlignment = Alignment.Center) { if (on) Glyph(Mark.Check, Palette.background, 14) }
                    } else {
                        Box(Modifier.size(18.dp)) { if (on) Glyph(Mark.Check, Palette.foreground, 18) }
                    }
                }
            }
            key(at) { Field(other, stringResource(R.string.chat_other), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(horizontal = 16.dp, vertical = 14.dp)) }
        }
        // One choice of several: own words take its place.
        LaunchedEffect(other.text.isEmpty(), at) { if (!q.many && other.text.isNotEmpty()) ask.picks.remove(at) }
        Pills {
            if (at > 0) Pill(stringResource(R.string.chat_back)) { ask.at-- } else Pill(stringResource(R.string.chat_skip)) { session.deny(ask) }
            val last = at == ask.questions.lastIndex
            Pill(stringResource(if (last) R.string.chat_answer else R.string.chat_next), filled = true, enabled = answer(at).isNotEmpty()) {
                if (last) session.answer(ask, ask.questions.mapIndexed { i, x -> x.question to answer(i) }.toMap()) else ask.at++
            }
        }
    }
}
