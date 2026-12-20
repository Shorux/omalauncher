package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatHeld
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private const val WEEK = 7

/** Fork: which chats took most of the plan, and when Claude compacts them, which is most of what there is to do about it. */
@Composable
internal fun Spent(
    store: ChatStore,
    onChat: (SavedChat) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var spent by remember { mutableStateOf<List<List<ChatStore.Spender>>?>(null) }
    var period by remember { mutableIntStateOf(1) }
    LaunchedEffect(store) {
        val day = { ago: Int -> LocalDate.now().minusDays(ago.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        spent = withContext(Dispatchers.IO) { store.spenders(day(0), day(WEEK - 1)) }
    }
    Group {
        Picks(stringResource(R.string.chat_spent_by), listOf(0 to stringResource(R.string.chat_spent_today), 1 to stringResource(R.string.chat_set_days_7)), period, stringResource(R.string.chat_spent_about)) { period = it }
        val shown = spent?.get(period)
        when {
            shown == null ->
                Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pulse()
                    BasicText(stringResource(R.string.chat_spent_counting), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
                }
            shown.isEmpty() -> Meaning(stringResource(R.string.chat_spent_none))
            else -> for (one in shown) Spender(one, onChat)
        }
    }
    Meaning(stringResource(R.string.chat_spent_why))
    SheetHeading(stringResource(R.string.chat_window))
    // Unknown until it's read, then none of them or one.
    var window by remember { mutableStateOf<Int?>(null) }
    var read by remember { mutableStateOf(false) }
    LaunchedEffect(store) {
        window = withContext(Dispatchers.IO) { store.claudeHas.window() }
        read = true
    }
    Group {
        val some = listOf(ChatHeld.SOONER to (R.string.chat_window_sooner to R.string.chat_window_sooner_about), null to (R.string.chat_window_usual to R.string.chat_window_usual_about), ChatHeld.LATER to (R.string.chat_window_later to R.string.chat_window_later_about))
        val pick = { tokens: Int? ->
            val before = window
            window = tokens
            scope.launch {
                if (withContext(Dispatchers.IO) { store.claudeHas.window(tokens) }) return@launch store.windowChanged()
                window = before
                toast(context, R.string.chat_set_failed)
            }
        }
        for ((tokens, words) in some) Choice(stringResource(words.first), stringResource(words.second), read && window == tokens, one = true) { if (window != tokens) pick(tokens) }
        // One written there by hand, or said in a terminal.
        val own = window
        if (own != null && some.none { it.first == own }) Choice(stringResource(R.string.chat_window_own, own / 1000), stringResource(R.string.chat_window_own_about), true, one = true) {}
    }
}

@Composable
private fun Spender(
    one: ChatStore.Spender,
    onChat: (SavedChat) -> Unit,
) {
    val chat = one.chat
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).then(if (chat != null) Modifier.clickable(role = Role.Button) { onChat(chat) } else Modifier.semantics(mergeDescendants = true) {}).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(chat?.title ?: stringResource(R.string.chat_spent_rest), Modifier.weight(1f), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, color = if (chat == null) Faint else Palette.foreground), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(stringResource(R.string.chat_percent, one.percent), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold))
        }
        // How much of all it is, not how near an end: no warning in its colour.
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.foreground.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(one.percent / 100f).fillMaxHeight().clip(CircleShape).background(if (chat == null) Faint else Palette.accent))
        }
    }
}
