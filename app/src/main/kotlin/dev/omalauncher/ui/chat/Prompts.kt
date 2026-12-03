package dev.omalauncher.ui.chat

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalDensity
import dev.omalauncher.chat.ChatMode
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatAsk
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.labels
import dev.omalauncher.chat.telegramAct
import dev.omalauncher.ui.Palette

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(28.dp)).background(Container).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )

@Composable
internal fun Permission(
    session: ChatSession,
    ask: ChatAsk,
) {
    Card {
        val plan = ask.tool == "ExitPlanMode"
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!plan) Spot(Tone.waiting, 10)
            BasicText(stringResource(if (plan) R.string.chat_ask_plan else R.string.chat_ask), style = if (plan) Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Tone.thought) else Sans.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
        }
        val telegram = telegramAct(ask.tool) != null
        if (ask.agent != null) BasicText(stringResource(R.string.chat_agent_one, ask.agent), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!plan) BasicText(telegramTitle(ask) ?: stepLabel(ask.act), style = Sans.copy(fontSize = 15.sp, color = Faint))
        if (ask.detail.isNotEmpty()) {
            Box(Modifier.heightIn(max = if (plan || telegram) 380.dp else 220.dp).verticalScroll(rememberScrollState())) {
                when {
                    plan -> Markdown(ask.detail, Sans)
                    telegram -> TelegramFields(ask)
                    ask.tool == "Edit" || ask.tool == "Write" -> Change(ask.detail)
                    else -> CodeCard(null, ask.detail)
                }
            }
        }
        val instead = rememberTextFieldState()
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
    // Some may have been answered in the notification.
    val told = remember { ask.told.mapIndexed { i, said -> i to ask.questions[i].labels(said) } }
    val picks = remember { mutableStateMapOf<Int, List<String>>().apply { for ((i, labels) in told) if (labels != null) put(i, labels) } }
    var at by remember { mutableStateOf(told.size.coerceAtMost(ask.questions.lastIndex)) }
    val others = ask.questions.mapIndexed { i, _ -> rememberTextFieldState(if (told.getOrNull(i)?.second == null) ask.told.getOrNull(i).orEmpty() else "") }
    val q = ask.questions[at]
    val picked = picks[at].orEmpty()
    val other = others[at]
    fun answer(i: Int) = (picks[i].orEmpty() + others[i].text.toString().trim()).filter { it.isNotEmpty() }.joinToString(", ")
    Card {
        if (ask.questions.size > 1) BasicText("${at + 1} / ${ask.questions.size}", style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Palette.accent))
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // As high as the first line, whatever the text's size.
                Box(Modifier.height(with(LocalDensity.current) { 24.sp.toDp() }), contentAlignment = Alignment.Center) { Spot(Tone.waiting, 10) }
                BasicText(q.question, style = Sans.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold))
            }
            for ((label, about) in q.options) {
                val on = label in picked
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (on) Palette.accent.copy(alpha = 0.28f) else Container)
                        .clickable {
                            picks[at] = if (q.many) (if (on) picked - label else picked + label) else listOf(label)
                            if (!q.many) other.edit { replace(0, length, "") }
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    BasicText(label, style = Sans.copy(fontWeight = FontWeight.Medium))
                    if (about.isNotEmpty() && about != label) BasicText(about, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
                }
            }
            key(at) { Field(other, stringResource(R.string.chat_other), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(horizontal = 16.dp, vertical = 14.dp)) }
        }
        // One choice of several: own words take its place.
        LaunchedEffect(other.text.isEmpty(), at) { if (!q.many && other.text.isNotEmpty()) picks.remove(at) }
        Pills {
            if (at > 0) Pill(stringResource(R.string.chat_back)) { at-- } else Pill(stringResource(R.string.chat_skip)) { session.deny(ask) }
            val last = at == ask.questions.lastIndex
            Pill(stringResource(if (last) R.string.chat_answer else R.string.chat_next), filled = true, enabled = answer(at).isNotEmpty()) {
                if (last) session.answer(ask, ask.questions.mapIndexed { i, x -> x.question to answer(i) }.toMap()) else at++
            }
        }
    }
}
