package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatDoing
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatLimit
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.ui.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun Conversation(
    store: ChatStore,
    session: ChatSession,
) {
    var options by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    LaunchedEffect(session) {
        while (true) {
            if (store.shown) session.follow()
            delay(2000)
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground) { store.show(null) }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { details = true }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    BasicText(session.title.ifEmpty { stringResource(R.string.chat_new) }, style = Sans.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val full = if (session.context100 >= 0) " · " + stringResource(R.string.chat_context_short, session.context100) else ""
                    BasicText(
                        if (session.busy) doing(session) else if (session.busyElsewhere) stringResource(R.string.chat_elsewhere) else folderName(session.cwd) + full,
                        style = Sans.copy(fontSize = 13.sp, lineHeight = 17.sp, color = if (session.busy || session.busyElsewhere) Palette.accent else Faint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RoundButton(Mark.Plus, stringResource(R.string.chat_new), Palette.foreground) { store.openNew() }
                RoundButton(Mark.More, stringResource(R.string.chat_details), Palette.foreground) { details = true }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { Transcript(store, session) }
            val ask = session.asks.firstOrNull()
            if (ask != null) key(ask.id) { if (ask.questions.isEmpty()) Permission(session, ask) else Questions(session, ask) } else Composer(store, session) { options = true }
        }
        if (options) Options(store, session) { options = false }
        if (details) Details(store, session) { details = false }
    }
}

@Composable
private fun Transcript(
    store: ChatStore,
    session: ChatSession,
) {
    val shown = session.items.asReversed().toList()
    if (shown.isEmpty()) {
        if (session.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BasicText(stringResource(R.string.chat_loading), style = Sans.copy(color = Faint)) }
        } else {
            Welcome(store, session)
        }
        return
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(session.said) { if (session.said > 0) list.scrollToItem(0) }
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 1 } }
    Box(Modifier.fillMaxSize()) {
        // From the bottom, so it stays at the newest words while they come, and where the user scrolled to otherwise.
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            if (session.busy) item(key = "working") { Working(session) }
            itemsIndexed(shown, key = { _, item -> item.key }) { i, item ->
                when (item) {
                    is ChatItem.User -> UserBubble(item)
                    is ChatItem.Reply -> Reply(item, answer = if (i == 0) !session.busy else shown[i - 1] is ChatItem.User)
                    is ChatItem.Tools -> WorkRun(item, live = i == 0 && session.busy, openThoughts = store.openThoughts)
                    is ChatItem.Note -> Note(item, if (item.canContinue && i == 0 && !session.busy) session::goOn else null)
                }
            }
            if (session.hasEarlier && !session.busy && !session.running) {
                item(key = "earlier") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Chip(stringResource(if (session.loading) R.string.chat_loading else R.string.chat_show_earlier)) { session.loadEarlier() } } }
            }
        }
        if (away) {
            Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(Container.compositeOver(Palette.background))) {
                RoundButton(Mark.Down, stringResource(R.string.chat_to_end), Palette.foreground) { scope.launch { list.scrollToItem(0) } }
            }
        }
    }
}

@Composable
private fun Welcome(
    store: ChatStore,
    session: ChatSession,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BasicText(stringResource(R.string.chat_hello), style = Sans.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold))
        for (idea in listOf(R.string.chat_idea_phone, R.string.chat_idea_widget, R.string.chat_idea_files)) {
            val text = stringResource(idea)
            BasicText(
                text,
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Container)
                    .clickable {
                        session.draft.edit {
                            replace(0, length, text)
                            placeCursorAtEnd()
                        }
                    }.padding(16.dp),
                style = Sans,
            )
        }
        if (session.id == null) {
            BasicText(stringResource(R.string.chat_folder), Modifier.padding(top = 8.dp), style = Sans.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (folder in store.folders.take(8)) Chip(folderName(folder), session.cwd == folder) { session.cwd = folder }
            }
        }
    }
}

@Composable
private fun doing(session: ChatSession): String {
    val act = (session.items.lastOrNull() as? ChatItem.Tools)?.steps?.lastOrNull()?.act
    return when {
        session.stopping -> stringResource(R.string.chat_stopping)
        session.asks.isNotEmpty() -> stringResource(R.string.chat_waits)
        session.retrying -> stringResource(R.string.chat_retrying)
        session.doing == ChatDoing.Tool && act != null -> stepLabel(act)
        session.doing == ChatDoing.Thinking -> stringResource(R.string.chat_thinking)
        session.doing == ChatDoing.Compacting -> stringResource(R.string.chat_compacting)
        session.doing == ChatDoing.Writing -> stringResource(R.string.chat_writing)
        else -> stringResource(R.string.chat_waiting)
    }
}

/** What it's at this moment and for how long, so a long step doesn't look like nothing. */
@Composable
private fun Working(session: ChatSession) {
    val pulse by rememberInfiniteTransition().animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse))
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    fun since(at: Long) = ((now - at) / 1000).coerceAtLeast(0).let { "%d:%02d".format(it / 60, it % 60) }
    val step = (session.items.lastOrNull() as? ChatItem.Tools)?.steps?.lastOrNull()?.takeIf { session.doing == ChatDoing.Tool && it.at > 0 }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).alpha(pulse).clip(CircleShape).background(Palette.accent))
        BasicText(doing(session) + (step?.let { " · " + since(it.at) } ?: ""), Modifier.weight(1f), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 2, overflow = TextOverflow.Ellipsis)
        BasicText(stringResource(R.string.chat_total, since(session.startedAt)), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
    }
}

@Composable
private fun Details(
    store: ChatStore,
    session: ChatSession,
    onDismiss: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val chat = store.saved.firstOrNull { it.id == session.id }
    LaunchedEffect(session) { session.measure() }
    if (renaming && chat != null) return Rename(store, chat) { renaming = false }
    if (deleting && chat != null) return Delete(store, chat) { deleting = false }
    Sheet(session.title.ifEmpty { stringResource(R.string.chat_new) }, onDismiss) {
        BasicText(folderName(session.cwd), Modifier.padding(start = 8.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
        if (session.context100 >= 0) Meter(stringResource(R.string.chat_context), stringResource(R.string.chat_context_value, session.contextTokens / 1000, session.context100), session.context100)
        for (limit: ChatLimit in store.limits) {
            val reset = if (limit.resetsAt > 0) DateUtils.getRelativeTimeSpanString(limit.resetsAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else ""
            Meter(stringResource(limit.label), stringResource(R.string.chat_limit_value, limit.percent, reset), limit.percent)
        }
        if (session.context100 < 0 && store.limits.isEmpty()) BasicText(stringResource(R.string.chat_context_later), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
        Switch(stringResource(R.string.chat_open_thoughts), store.openThoughts) { store.openThoughts = it }
        if (chat != null) {
            val pinned = chat.id in store.pins
            if (!session.busy) {
                Action(stringResource(R.string.chat_compact)) {
                    onDismiss()
                    session.compact()
                }
            }
            Action(stringResource(if (pinned) R.string.chat_unpin else R.string.chat_pin)) { store.pin(chat.id, !pinned) }
            Action(stringResource(R.string.chat_rename)) { renaming = true }
            Action(stringResource(R.string.chat_delete), Palette.red) { deleting = true }
        }
    }
}

@Composable
internal fun Action(
    text: String,
    color: Color = Color.Unspecified,
    onClick: () -> Unit,
) = Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
    BasicText(text, style = if (color == Color.Unspecified) Sans else Sans.copy(color = color))
}

@Composable
internal fun Rename(
    store: ChatStore,
    chat: SavedChat,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_rename), onDismiss) {
    val name = rememberTextFieldState(chat.title)
    Field(name, stringResource(R.string.chat_name_hint), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp), lines = 1)
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(R.string.chat_cancel), Modifier.weight(1f), onClick = onDismiss)
        Pill(stringResource(R.string.chat_save), Modifier.weight(1f), filled = true, enabled = name.text.isNotBlank()) {
            store.rename(chat, name.text.toString())
            onDismiss()
        }
    }
}

@Composable
internal fun Delete(
    store: ChatStore,
    chat: SavedChat,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_delete_ask), onDismiss) {
    BasicText(chat.title + "\n" + stringResource(R.string.chat_delete_about), Modifier.padding(horizontal = 8.dp), style = Sans.copy(color = Faint))
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(R.string.chat_cancel), Modifier.weight(1f), onClick = onDismiss)
        Pill(stringResource(R.string.chat_delete), Modifier.weight(1f), filled = true) {
            onDismiss()
            store.delete(chat)
        }
    }
}
