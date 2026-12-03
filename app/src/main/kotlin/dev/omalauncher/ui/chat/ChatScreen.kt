package dev.omalauncher.ui.chat

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.delay
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import dev.omalauncher.voice.isImage
import dev.omalauncher.ui.decodeSampled
import dev.omalauncher.ui.ZoomableImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.produceState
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.chat.ChatName
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.ui.Palette

internal val LocalStore = staticCompositionLocalOf<ChatStore> { error("no chats") }

/** Opens a file of Linux's: a picture here, text in the editor, anything else in the app the phone has for it. */
internal val LocalOpenFile = staticCompositionLocalOf<(String) -> Unit> { {} }

internal val LocalOpenFolder = staticCompositionLocalOf<(String) -> Unit> { {} }

internal val LocalLogin = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Fork: chats with Claude Code. What it looks like follows Orca's mobile chat (MIT): replies on the page itself, the
 * user's words in a bubble, thoughts and tool calls folded into a card, and what Claude asks in place of the message field.
 */
@Composable
fun ChatScreen(
    store: ChatStore,
    onEdit: (String) -> Unit,
    onFolder: (String) -> Unit,
    onLogin: () -> Unit,
    onExit: () -> Unit,
) {
    var picture by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openFile: (String) -> Unit =
        remember(onEdit, onFolder) {
            { path ->
                scope.launch {
                    val file = withContext(Dispatchers.IO) { store.place(path) }
                    when (withContext(Dispatchers.IO) { fileKind(file, path.substringAfterLast('/')) }) {
                        FileKind.Gone -> toast(context, R.string.chat_file_gone)
                        FileKind.Folder -> onFolder(path)
                        FileKind.Text -> onEdit(path)
                        FileKind.Other -> if (isImage(path)) picture = path else handOver(context, file, share = false)
                    }
                }
            }
        }
    val wanted = store.wanted
    LaunchedEffect(wanted) {
        wanted ?: return@LaunchedEffect
        store.wanted = null
        if (wanted.share) handOver(context, withContext(Dispatchers.IO) { store.file(wanted.path) }, share = true) else openFile(wanted.path)
    }
    // Here, so the list is as it was left when a chat is closed.
    val search = rememberTextFieldState()
    val list = rememberLazyListState()
    val folder = remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val session = store.current
    var plans by remember { mutableStateOf(false) }
    BackHandler { if (session != null) store.show(null) else if (plans) plans = false else onExit() }
    CompositionLocalProvider(LocalStore provides store, LocalOpenFile provides openFile, LocalLogin provides onLogin, LocalOpenFolder provides onFolder, LocalDensity provides Density(density.density, density.fontScale * store.textScale)) {
        Box(Modifier.fillMaxSize().background(Palette.background)) {
            AnimatedContent(
                session ?: if (plans) Plans else null,
                transitionSpec = {
                    val on = if (targetState != null && initialState !is ChatSession) 1 else -1
                    (slideInHorizontally(tween(300)) { on * it / 8 } + fadeIn(tween(220, delayMillis = 60))) togetherWith (slideOutHorizontally(tween(300)) { -on * it / 8 } + fadeOut(tween(120)))
                },
            ) { shown ->
                when (shown) {
                    is ChatSession -> key(shown) { Conversation(store, shown) }
                    Plans -> PlanList(store) { plans = false }
                    else -> ChatList(store, search, list, folder) { plans = true }
                }
            }
            picture?.let { Picture(it) { picture = null } }
            store.shared?.let { key(it) { ShareTo(store, it) } }
        }
    }
}

/** The screen of what Claude does by itself. */
private object Plans

@Composable
private fun Picture(
    path: String,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val store = LocalStore.current
    val image by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { store.file(path)?.let { f -> runCatching { decodeSampled(f, 1400, maxBytes = 64L * 1024 * 1024) }.getOrNull()?.asImageBitmap() } } }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(interactionSource = null, indication = null) {}, contentAlignment = Alignment.Center) {
        image?.let { ZoomableImage(it, shownName(path), Modifier.fillMaxSize()) }
        val context = LocalContext.current
        Row(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareButton(Color.White, Color.White.copy(alpha = 0.2f)) { handOver(context, store.file(path), share = true) }
            RoundButton(Mark.Close, stringResource(R.string.chat_back), Color.White, background = Color.White.copy(alpha = 0.2f), onClick = onDismiss)
        }
    }
}

@Composable
private fun ChatList(
    store: ChatStore,
    search: TextFieldState,
    list: LazyListState,
    chosen: MutableState<String?>,
    onPlans: () -> Unit,
) {
    var folder by chosen
    var menu by remember { mutableStateOf<SavedChat?>(null) }
    var renaming by remember { mutableStateOf<SavedChat?>(null) }
    var deleting by remember { mutableStateOf<SavedChat?>(null) }
    var binned by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            if (store.shown) store.refresh()
            delay(5000)
        }
    }
    LifecycleResumeEffect(store) {
        store.name.look()
        onPauseOrDispose {}
    }
    val word = search.text.toString().trim()
    val past = store.schedule.past
    val found = store.saved.filter { (word.isNotEmpty() || it.id !in past) && (folder == null || it.cwd == folder) && (word.isEmpty() || it.title.contains(word, ignoreCase = true) || it.last.contains(word, ignoreCase = true) || it.id in store.hits || it.cwd.contains(word, ignoreCase = true)) }
    LaunchedEffect(word) {
        delay(400)
        store.search(word)
    }
    val (pinned, others) = found.partition { it.id in store.pins }
    // Not in the list of saved ones yet, so they're put where they'll be in it.
    val fresh = if (word.isEmpty()) store.open.filter { s -> (s.running || s.busy || s.unsent) && (folder == null || s.cwd == folder) && store.saved.none { it.id == s.id } } else emptyList()
    val (begun, quiet) = fresh.partition { it.busy || it.asks.isNotEmpty() || it.tasks.isNotEmpty() }
    val busy = store.open.filter { it.busy || it.asks.isNotEmpty() || it.tasks.isNotEmpty() }.mapNotNull { it.id } + store.elsewhere
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.ime)), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 128.dp)) {
            item(key = "title") {
                Row(Modifier.padding(start = 12.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(stringResource(R.string.chat_title), Modifier.weight(1f), style = Sans.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold))
                    val about = stringResource(R.string.chat_plans)
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onPlans).semantics { contentDescription = about }, contentAlignment = Alignment.Center) { Image(ChatIcons.Clock, null, Modifier.size(26.dp), colorFilter = ColorFilter.tint(Palette.foreground)) }
                }
            }
            item(key = "search") {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Container).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(Mark.Search, Faint, 18)
                    Field(search, stringResource(R.string.chat_search), Modifier.weight(1f).padding(vertical = 16.dp), lines = 1)
                    if (word.isNotEmpty()) Box(Modifier.clip(CircleShape).clickable { search.edit { replace(0, length, "") } }.padding(10.dp)) { Glyph(Mark.Close, Faint, 14) }
                }
            }
            if (word.isEmpty() && store.name.offered) item(key = "name") { NameOffer(store.name) }
            val folders = store.saved.map { it.cwd }.distinct()
            if (folders.size > 1) {
                item(key = "folders") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(stringResource(R.string.chat_all), folder == null) { folder = null }
                        for (f in folders) Chip(if (f == "/root") stringResource(R.string.chat_home) else f.substringAfterLast('/'), folder == f) { folder = f }
                    }
                }
            }
            if (store.searching) item(key = "searching") { BasicText(stringResource(R.string.chat_searching), Modifier.padding(12.dp), style = Sans.copy(fontSize = 14.sp, color = Faint)) }
            if (store.listed && !store.searching && found.isEmpty() && fresh.isEmpty()) item(key = "none") { BasicText(stringResource(if (store.saved.isEmpty()) R.string.chat_none else R.string.chat_not_found), Modifier.padding(12.dp), style = Sans.copy(color = Faint)) }
            if (pinned.isNotEmpty()) item(key = "pinned") { Heading(stringResource(R.string.chat_pinned)) }
            items(pinned, key = { it.id }) { chat -> ChatRow(store, chat.id, chat.title, chat.last, chat.at, store.open.firstOrNull { it.id == chat.id }, { menu = chat }) { store.openSaved(chat, word.takeIf { chat.id in store.hits }) } }
            val (working, rest) = others.partition { it.id in busy }
            if (begun.isNotEmpty() || working.isNotEmpty()) item(key = "working") { Heading(stringResource(R.string.chat_now)) }
            items(begun) { s -> ChatRow(store, null, s.title, "", null, s, null) { store.show(s) } }
            items(working, key = { it.id }) { chat -> ChatRow(store, chat.id, chat.title, chat.last, chat.at, store.open.firstOrNull { it.id == chat.id }, { menu = chat }) { store.openSaved(chat, word.takeIf { chat.id in store.hits }) } }
            val days = rest.groupBy { dayOf(it.at) }
            for ((day, chats) in if (quiet.isEmpty()) days else mapOf(R.string.chat_today to emptyList<SavedChat>()) + days) {
                item(key = "day$day") { Heading(stringResource(day)) }
                if (day == R.string.chat_today) items(quiet) { s -> ChatRow(store, null, s.title, "", null, s, null) { store.show(s) } }
                items(chats, key = { it.id }) { chat -> ChatRow(store, chat.id, chat.title, chat.last, chat.at, store.open.firstOrNull { it.id == chat.id }, { menu = chat }) { store.openSaved(chat, word.takeIf { chat.id in store.hits }) } }
            }
            if (store.deleted.isNotEmpty() && word.isEmpty()) {
                item(key = "deleted") { Action(stringResource(R.string.chat_deleted) + " · " + store.deleted.size, Faint) { binned = true } }
            }
        }
        if (binned) {
            Sheet(stringResource(R.string.chat_deleted), { binned = false }) {
                BasicText(stringResource(R.string.chat_deleted_about), Modifier.padding(start = 8.dp, bottom = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
                for (chat in store.deleted) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            BasicText(chat.title, style = Sans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            BasicText(chat.last, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Pill(stringResource(R.string.chat_restore)) { store.restore(chat) }
                    }
                }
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
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Mark.Plus, Palette.background, 20)
            // Scrolled, it makes room for the chats under it.
            val atTop by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40 } }
            AnimatedVisibility(atTop, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                BasicText(stringResource(R.string.chat_new), Modifier.padding(start = 10.dp), style = Sans.copy(color = Palette.background, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
            }
        }
        menu?.let { chat ->
            val held = chat.id in store.pins
            Sheet(chat.title, { menu = null }) {
                Action(stringResource(if (held) R.string.chat_unpin else R.string.chat_pin), icon = ChatIcons.Pin) {
                    store.pin(chat.id, !held)
                    menu = null
                }
                Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit) {
                    renaming = chat
                    menu = null
                }
                Action(stringResource(R.string.chat_delete), Palette.red, ChatIcons.Delete) {
                    deleting = chat
                    menu = null
                }
            }
        }
        renaming?.let { Rename(store, it) { renaming = null } }
        deleting?.let { Delete(store, it) { deleting = null } }
    }
}

/** The app the notifications could be from: its name and icon instead of the launcher's. */
@Composable
private fun NameOffer(name: ChatName) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.accent.copy(alpha = 0.16f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val silent = name.state == ChatName.State.Silent
        BasicText(stringResource(R.string.chat_from), style = Sans.copy(fontWeight = FontWeight.SemiBold))
        BasicText(stringResource(if (silent) R.string.chat_from_silent else R.string.chat_from_about), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp))
        name.failed?.let { BasicText(stringResource(R.string.chat_from_failed, it), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Palette.red)) }
        Pills(Modifier.padding(top = 8.dp)) {
            Pill(stringResource(R.string.chat_from_no)) { name.refuse() }
            Pill(stringResource(if (silent) R.string.chat_allow else if (name.installing) R.string.chat_from_installing else R.string.chat_from_install), filled = true, enabled = !name.installing) { name.goOn() }
        }
    }
}

internal fun dayOf(at: Long): Int {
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
    store: ChatStore,
    id: String?,
    title: String,
    last: String,
    at: Long?,
    session: ChatSession?,
    onMenu: (() -> Unit)?,
    onOpen: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onOpen, onLongClick = onMenu).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (id != null && store.schedule.kept.values.any { id in it.chats }) ClockMark()
            val unread = id in store.unread
            // What waits for an answer isn't done.
            val news = if (session != null && session.asks.isNotEmpty()) Tone.waiting else Tone.good
            BasicText(title.ifEmpty { stringResource(R.string.chat_new) }, Modifier.weight(1f), style = Sans.copy(fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (at != null) {
                val shown =
                    when (dayOf(at)) {
                        R.string.chat_today, R.string.chat_yesterday -> DateUtils.FORMAT_SHOW_TIME
                        R.string.chat_week -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                        else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
                    }
                BasicText(DateUtils.formatDateTime(LocalContext.current, at, shown), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (unread) news else Faint))
            }
            if (unread) Box(Modifier.size(10.dp).clip(CircleShape).background(news))
        }
        val state =
            when {
                id in store.cut -> stringResource(R.string.chat_cut_short) to Tone.bad
                session != null && session.asks.isNotEmpty() -> stringResource(R.string.chat_waits) to Tone.waiting
                session != null && session.busy -> doing(session) to Tone.working
                id in store.elsewhere -> stringResource(R.string.chat_elsewhere) to Tone.working
                session != null && session.tasks.isNotEmpty() -> (if (session.tasks.size == 1) stringResource(R.string.chat_background_one, session.tasks[0].about) else stringResource(R.string.chat_background, session.tasks.size)) to Faint
                session != null && session.draft.text.isNotBlank() -> stringResource(R.string.chat_draft, session.draft.text.toString().replace('\n', ' ').take(120)) to Palette.accent
                else -> null
            }
        val found = store.hits[id]
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (found == null) {
                when {
                    id in store.cut -> Spot(Tone.bad)
                    session != null && session.asks.isNotEmpty() -> Spot(Tone.waiting)
                    session != null && session.busy || id in store.elsewhere -> Pulse(size = 8)
                    session != null && session.tasks.isNotEmpty() -> Spot(Tone.working)
                }
            }
            BasicText(
                found ?: state?.first ?: last,
                style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (found == null) state?.second ?: Faint else Faint),
                maxLines = if (found != null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
