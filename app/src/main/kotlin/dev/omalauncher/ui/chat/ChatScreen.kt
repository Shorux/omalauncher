package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.ui.Palette

internal val LocalStore = staticCompositionLocalOf<ChatStore> { error("no chats") }

/**
 * Fork: chats with Claude Code. What it looks like follows Orca's mobile chat (MIT): replies on the page itself, the
 * user's words in a bubble, thoughts and tool calls folded into a card, and what Claude asks in place of the message field.
 */
@Composable
fun ChatScreen(
    store: ChatStore,
    onExit: () -> Unit,
) {
    val session = store.current
    BackHandler { if (session != null) store.show(null) else onExit() }
    CompositionLocalProvider(LocalStore provides store) {
        Box(Modifier.fillMaxSize().background(Palette.background).windowInsetsPadding(WindowInsets.statusBars)) {
            if (session == null) ChatList(store) else key(session) { Conversation(store, session) }
        }
    }
}

@Composable
private fun ChatList(store: ChatStore) {
    val search = rememberTextFieldState()
    var folder by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<SavedChat?>(null) }
    var renaming by remember { mutableStateOf<SavedChat?>(null) }
    var deleting by remember { mutableStateOf<SavedChat?>(null) }
    LaunchedEffect(Unit) { store.refresh() }
    val word = search.text.toString().trim()
    val found = store.saved.filter { (folder == null || it.cwd == folder) && (word.isEmpty() || it.title.contains(word, ignoreCase = true) || it.cwd.contains(word, ignoreCase = true)) }
    val (pinned, others) = found.partition { it.id in store.pins }
    val fresh = if (word.isEmpty() && folder == null) store.open.filter { s -> s.running && store.saved.none { it.id == s.id } } else emptyList()
    val busy = store.open.filter { it.busy || it.asks.isNotEmpty() }.mapNotNull { it.id }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 128.dp)) {
            item(key = "title") {
                BasicText(stringResource(R.string.chat_title), Modifier.padding(start = 12.dp, top = 16.dp, bottom = 12.dp), style = Sans.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold))
            }
            item(key = "search") {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Container).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(Mark.Search, Faint, 18)
                    Field(search, stringResource(R.string.chat_search), Modifier.weight(1f).padding(vertical = 16.dp), lines = 1)
                    if (word.isNotEmpty()) Box(Modifier.clip(CircleShape).clickable { search.edit { replace(0, length, "") } }.padding(10.dp)) { Glyph(Mark.Close, Faint, 14) }
                }
            }
            val folders = store.saved.map { it.cwd }.distinct()
            if (folders.size > 1) {
                item(key = "folders") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(stringResource(R.string.chat_all), folder == null) { folder = null }
                        for (f in folders) Chip(if (f == "/root") "~" else f.substringAfterLast('/'), folder == f) { folder = f }
                    }
                }
            }
            if (store.listed && found.isEmpty() && fresh.isEmpty()) item(key = "none") { BasicText(stringResource(if (store.saved.isEmpty()) R.string.chat_none else R.string.chat_not_found), Modifier.padding(12.dp), style = Sans.copy(color = Faint)) }
            items(fresh) { s -> ChatRow(s.title, s.cwd, null, s, null) { store.show(s) } }
            if (pinned.isNotEmpty()) item(key = "pinned") { Heading(stringResource(R.string.chat_pinned)) }
            items(pinned, key = { it.id }) { chat -> ChatRow(chat.title, chat.cwd, chat.at, store.open.firstOrNull { it.id == chat.id }, { menu = chat }) { store.openSaved(chat) } }
            val (working, rest) = others.partition { it.id in busy }
            if (working.isNotEmpty()) item(key = "working") { Heading(stringResource(R.string.chat_now)) }
            items(working, key = { it.id }) { chat -> ChatRow(chat.title, chat.cwd, chat.at, store.open.firstOrNull { it.id == chat.id }, { menu = chat }) { store.openSaved(chat) } }
            for ((day, chats) in rest.groupBy { dayOf(it.at) }) {
                item(key = "day$day") { Heading(stringResource(day)) }
                items(chats, key = { it.id }) { chat -> ChatRow(chat.title, chat.cwd, chat.at, null, { menu = chat }) { store.openSaved(chat) } }
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(20.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.accent)
                .clickable { store.openNew() }
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Glyph(Mark.Plus, Palette.background, 20)
            BasicText(stringResource(R.string.chat_new), style = Sans.copy(color = Palette.background, fontWeight = FontWeight.SemiBold))
        }
        menu?.let { chat ->
            val held = chat.id in store.pins
            Sheet(chat.title, { menu = null }) {
                Action(stringResource(if (held) R.string.chat_unpin else R.string.chat_pin)) {
                    store.pin(chat.id, !held)
                    menu = null
                }
                Action(stringResource(R.string.chat_rename)) {
                    renaming = chat
                    menu = null
                }
                Action(stringResource(R.string.chat_delete), Palette.red) {
                    deleting = chat
                    menu = null
                }
            }
        }
        renaming?.let { Rename(store, it) { renaming = null } }
        deleting?.let { Delete(store, it) { deleting = null } }
    }
}

private fun dayOf(at: Long): Int {
    val days = java.time.temporal.ChronoUnit.DAYS.between(
        java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate(),
        java.time.LocalDate.now(),
    )
    return when {
        days <= 0 -> R.string.chat_today
        days == 1L -> R.string.chat_yesterday
        days < 7 -> R.string.chat_week
        else -> R.string.chat_earlier
    }
}

@Composable
private fun Heading(text: String) = BasicText(text, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))

@Composable
private fun ChatRow(
    title: String,
    cwd: String,
    at: Long?,
    session: ChatSession?,
    onMenu: (() -> Unit)?,
    onOpen: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onOpen, onLongClick = onMenu).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(title.ifEmpty { stringResource(R.string.chat_new) }, style = Sans.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val state =
            when {
                session == null -> null
                session.asks.isNotEmpty() -> stringResource(R.string.chat_waits)
                session.busy -> stringResource(R.string.chat_working)
                else -> null
            }
        val ago = at?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() }
        BasicText(
            state ?: listOfNotNull(ago, folderName(cwd)).joinToString(" · "),
            style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (state != null) Palette.accent else Faint),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
