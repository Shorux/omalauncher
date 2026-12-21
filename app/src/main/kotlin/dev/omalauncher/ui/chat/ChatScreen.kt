package dev.omalauncher.ui.chat

import android.widget.Toast
import dev.omalauncher.chat.ChatDevice
import dev.omalauncher.chat.ChatWho
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Stable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import dev.omalauncher.chat.ChatThread
import dev.omalauncher.chat.soon
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.delay
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import dev.omalauncher.voice.isImage
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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
import dev.omalauncher.chat.ChatQuote
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.chat.ChatListView
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.theme.Palette

internal val LocalStore = staticCompositionLocalOf<ChatStore> { error("no chats") }

/** Opens a file of Linux's: a picture here, text in the editor, anything else in the app the phone has for it. */
internal val LocalOpenFile = staticCompositionLocalOf<(String) -> Unit> { {} }

internal val LocalOpenFolder = staticCompositionLocalOf<(String) -> Unit> { {} }

internal val LocalLogin = staticCompositionLocalOf<(ChatWho) -> Unit> { {} }

/** What the chat waits for on a new phone. */
internal val LocalLinux = compositionLocalOf<LinuxState> { LinuxState.Installed }

/** Where Claude Code is installed. */
internal val LocalInstall = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Fork: chats with Claude Code. What it looks like follows Orca's mobile chat (MIT): replies on the page itself, the
 * user's words in a bubble, thoughts and tool calls folded into a card, and what Claude asks in place of the message field.
 */
@Composable
fun ChatScreen(
    store: ChatStore,
    onEdit: (String) -> Unit,
    onFolder: (String) -> Unit,
    onLogin: (ChatWho) -> Unit,
    onExit: () -> Unit,
    onInstall: () -> Unit = {},
    linux: LinuxState = LinuxState.Installed,
) {
    LaunchedEffect(linux == LinuxState.Installed) { store.refresh() }
    var pictures by remember { mutableStateOf<ShownPictures?>(null) }
    val showPictures: (ShownPictures) -> Unit = remember { { pictures = it } }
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
                        FileKind.Other -> if (isImage(path)) pictures = ShownPictures(listOf(path), 0) else handOver(context, file, share = false)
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
    // Fork: the main screens, and what each of them was left at.
    var tab by rememberSaveable { mutableStateOf(Tab.Chats) }
    val searching = rememberSaveable { mutableStateOf(false) }
    val project = rememberSaveable { mutableStateOf<String?>(null) }
    val projects = rememberLazyListState()
    val created = rememberLazyGridState()
    val picturesOnly = rememberSaveable { mutableStateOf<Boolean?>(null) }
    val drawer = rememberDrawer()
    val over = rememberOverBar()
    var viewing by remember { mutableStateOf(false) }
    var computers by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val session = store.current
    var plans by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val openSettings: () -> Unit =
        remember(focus) {
            {
                focus.clearFocus()
                settings = true
            }
        }
    // Fork: what's in «Created» is known before it's opened, so it comes with its page.
    LaunchedEffect(store) {
        delay(3000)
        store.created.look()
    }
    // A page over the main screens goes back by itself (GrowHost).
    val grown = remember { Grown() }
    BackHandler {
        when {
            // Fork: back to the first of the tabs, as Android's own apps go.
            tab != Tab.Chats -> tab = Tab.Chats
            search.text.isNotEmpty() -> {
                search.clearText()
                focus.clearFocus()
            }
            else -> onExit()
        }
    }
    val accent = Palette.accent
    val chosen = remember(accent) { TextSelectionColors(accent, accent.copy(alpha = 0.4f)) }
    CompositionLocalProvider(LocalTextSelectionColors provides chosen, LocalStore provides store, LocalGrown provides grown, LocalOpenFile provides openFile, LocalShowPictures provides showPictures, LocalLogin provides onLogin, LocalInstall provides onInstall, LocalLinux provides linux, LocalOpenSettings provides openSettings, LocalOpenFolder provides onFolder, LocalDensity provides Density(density.density, density.fontScale * store.textScale)) {
        Box(Modifier.fillMaxSize().background(Palette.background)) {
            val main = session == null && !plans
            val onMenu = {
                focus.clearFocus()
                drawer.to(true)
            }
            val waits by remember(store) { derivedStateOf { store.tasks.waiting } }
            val onSearch = {
                tab = Tab.Chats
                searching.value = true
                drawer.to(false)
            }
            DrawerHost(
                drawer,
                enabled = main && over.isEmpty(),
                inside = {
                    DrawerInside(
                        store,
                        out = { drawer.at.value },
                        onChat = {
                            store.openSaved(it)
                            drawer.to(false)
                        },
                        onView = { viewing = true },
                        onPlans = {
                            plans = true
                            drawer.to(false)
                        },
                        onComputers = { computers = true },
                        onSettings = {
                            openSettings()
                            drawer.to(false)
                        },
                        onSearch = onSearch,
                        onNew = {
                            store.openNew()
                            drawer.to(false)
                        },
                    )
                },
            ) {
                GrowHost(
                    grown,
                    session ?: if (plans) Plans else null,
                    keysOf = { if (it is ChatSession) listOf(it.id, it) else emptyList() },
                    onBack = { if (store.current != null) store.show(null) else plans = false },
                    under = {
                        MainScreens(tab, waits, over, {
                            // Pressed again, a tab goes back to its beginning.
                            if (it == tab) {
                                if (it == Tab.Projects) project.value = null
                                scope.launch { if (it == Tab.Created) created.animateScrollToItem(0) else (if (it == Tab.Projects) projects else list).animateScrollToItem(0) }
                            }
                            focus.clearFocus()
                            tab = it
                        }) { one ->
                            when (one) {
                                Tab.Chats -> ChatList(store, search, list, folder, searching, onMenu)
                                Tab.Projects -> ProjectsScreen(store, projects, project, onSearch, onMenu)
                                Tab.Tasks -> TasksTab(store, onMenu)
                                Tab.Created -> CreatedScreen(store, created, picturesOnly, onMenu)
                            }
                        }
                    },
                ) { shown -> if (shown is ChatSession) Conversation(store, shown) else PlanList(store) { plans = false } }
            }
            if (viewing) ViewSheet(store.view, store.saved.map { store.whoOf(it.id) }.distinct().sortedBy { it.ordinal }) { viewing = false }
            if (computers) {
                Computers(store, onChats = {
                    store.view.where(it.ssh)
                    folder.value = null
                    tab = Tab.Chats
                    computers = false
                    drawer.to(false)
                }) { computers = false }
            }
            AnimatedVisibility(settings, enter = slideInHorizontally(tween(300)) { it / 8 } + fadeIn(tween(220)), exit = slideOutHorizontally(tween(300)) { it / 8 } + fadeOut(tween(180))) { SettingsScreen(store) { settings = false } }
            // After those of what's under it.
            if (settings) BackHandler { settings = false }
            pictures?.let { PictureScreen(it) { pictures = null } }
            store.shared?.let { key(it) { ShareTo(store, it) } }
        }
    }
}

/** The screen of what Claude does by itself. */
private object Plans

@Composable
internal fun ChatList(
    store: ChatStore,
    search: TextFieldState,
    list: LazyListState,
    chosen: MutableState<String?>,
    searching: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    onMenu: () -> Unit,
) {
    val menu = remember { ChatMenu() }
    // Fork: how it's laid out (ChatListView), and what's open of the list by projects.
    var viewing by remember { mutableStateOf(false) }
    var project by remember { mutableStateOf<String?>(null) }
    var ordering by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(emptySet<String>()) }
    var naming by remember { mutableStateOf<String?>(null) }
    val view = store.view
    var searchOpen by searching
    val finding = searchOpen || search.text.isNotEmpty()
    BackHandler(finding) {
        search.clearText()
        searchOpen = false
    }
    KeepFresh(store)
    LifecycleResumeEffect(store) {
        store.name.look()
        onPauseOrDispose {}
    }
    val word = search.text.toString().trim()
    val past = store.schedule.past
    // Fork: the quick filter by where chats are: all, this phone, or a computer (ChatListView.where).
    val devices = store.devices.all.filter { it.home.isNotEmpty() }
    val where = view.where?.takeIf { w -> w.isEmpty() || devices.any { it.ssh == w } }?.takeIf { devices.isNotEmpty() }
    val there = { cwd: String -> where == null || (store.devices.of(cwd)?.ssh ?: "") == where }
    val folders = store.saved.filter { it.id !in past && there(it.cwd) }.map { it.cwd }.distinct().sorted()
    // The last chat of the chosen one may be gone, and the chips with it.
    // Fork: a search finds what's there whatever is shown, and lists what it found by time.
    val byProjects = view.byProjects && word.isEmpty()
    val folder = chosen.value?.takeIf { !byProjects && it in folders && folders.size > 1 }
    val shown = { c: SavedChat -> there(c.cwd) && (word.isNotEmpty() || (!view.unreadOnly || c.id in store.unread) && (view.who == null || store.whoOf(c.id) == view.who)) }
    val found = store.saved.filter { (word.isNotEmpty() || it.id !in past) && (folder == null || it.cwd == folder) && shown(it) && (word.isEmpty() || it.title.contains(word, ignoreCase = true) || it.last.contains(word, ignoreCase = true) || it.id in store.hits || it.id in store.devices.hits[word].orEmpty() || it.cwd.contains(word, ignoreCase = true)) }
    LaunchedEffect(word) {
        if (word.isNotEmpty()) delay(400)
        store.search(word)
    }
    val (pinned, others) = found.partition { it.id in store.pins }
    // Not in the list of saved ones yet, so they're put where they'll be in it.
    val fresh = if (word.isEmpty()) store.open.filter { s -> (s.running || s.busy || s.unsent || s.held.isNotEmpty()) && (folder == null || s.cwd == folder) && there(s.cwd) && store.saved.none { it.id == s.id } } else emptyList()
    val (begun, quiet) = fresh.partition { it.busy || it.asks.isNotEmpty() || it.tasks.isNotEmpty() }
    val waits = store.open.filter { it.asks.isNotEmpty() }.mapNotNull { it.id }
    val busy = store.open.filter { it.busy || it.asks.isNotEmpty() || it.tasks.isNotEmpty() }.mapNotNull { it.id } + store.elsewhere
    val row: @Composable (SavedChat) -> Unit = { chat ->
        ChatRow(store, chat.id, chat.title, chat.last, chat.at, store.open.firstOrNull { it.id == chat.id }, store.drafts[chat.id], word, { menu.of = chat }) { store.openSaved(chat, word.takeIf { chat.id in store.hits }) }
    }
    // Fork: the list by projects: each folder's chats, newest first, the projects in the user's order.
    val pathNameOf = folderNamer(store, folders)
    val nameOf = { p: String -> view.names[p] ?: pathNameOf(p) }
    val groups = if (byProjects) others.filter { it.id !in busy }.groupBy { it.cwd }.mapValues { (_, c) -> c.sortedByDescending { it.at } } else emptyMap()
    val latest = groups.mapValues { (_, c) -> c.first().at }
    val order = view.sorted(latest)
    val newIn = { p: String ->
        val device = store.devices.of(p)
        store.openNew(if (device != null) ChatWho.Claude else null).cwd = p
    }
    val find: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(OnDesk).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Here rather than on a line of its own, which would move all that's found.
            val looks = stringResource(R.string.chat_searching)
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { if (store.found(word)) Glyph(Mark.Search, Faint, 18) else Box(Modifier.semantics { contentDescription = looks }) { Pulse(size = 12) } }
            val focus = remember { FocusRequester() }
            Field(search, stringResource(R.string.chat_search), Modifier.weight(1f).padding(vertical = 16.dp).focusRequester(focus), lines = 1)
            LaunchedEffect(Unit) { if (search.text.isEmpty()) runCatching { focus.requestFocus() } }
            // Emptied, it closes.
            CloseSearch {
                search.clearText()
                searchOpen = false
            }
        }
    }
    MainPage(
        stringResource(R.string.chat_title),
        onMenu,
        buttons = {
            IconButton(ChatIcons.Search, stringResource(R.string.chat_search), beside(first = true, last = false), background = OnDesk) { searchOpen = true }
            // Fork: a dot on it while some chats are left out of sight.
            IconButton(ChatIcons.Filter, stringResource(R.string.chat_view) + if (view.filters) ", " + stringResource(if (view.unreadOnly) R.string.chat_unread_only else R.string.chat_view_who) else "", beside(first = false, last = true), dot = view.filters, background = OnDesk) { viewing = true }
        },
        // Fork: the search is a button by the others until it's used, then in the title's place: a row less of the screen.
        instead = find.takeIf { finding },
    ) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 128.dp + TAB_BAR)) {
            if (word.isEmpty() && store.name.offered) item(key = "name") { NameOffer(store.name) }
            if (devices.isNotEmpty()) {
                // One row, not two each with its «All»: where, then the folders there, each a second tap from all of them again.
                item(key = "where") {
                    Row(Modifier.toEdges(12.dp).horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Chip(stringResource(R.string.chat_all), where == null && folder == null) {
                            view.where(null)
                            chosen.value = null
                        }
                        Chip(stringResource(R.string.chat_this_phone), where == "") { view.where(if (where == "") null else "") }
                        for (d in devices) Chip(d.name, where == d.ssh) { view.where(if (where == d.ssh) null else d.ssh) }
                        if (folders.size > 1 && !byProjects) {
                            Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 24.dp).background(Faint.copy(alpha = 0.4f)))
                            for (f in folders) Chip(view.names[f] ?: pathNameOf(f), folder == f) { chosen.value = if (folder == f) null else f }
                        }
                    }
                }
            }
            if (folders.size > 1 && !byProjects && devices.isEmpty()) {
                item(key = "folders") {
                    Row(Modifier.toEdges(12.dp).horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(stringResource(R.string.chat_all), folder == null) { chosen.value = null }
                        for (f in folders) Chip(view.names[f] ?: pathNameOf(f), folder == f) { chosen.value = f }
                    }
                }
            }
            // One begun and left is a tap away, also after the launcher's update.
            val new = if (word.isEmpty() && folder == null) store.drafts[""] else null
            if (!store.listed) {
                item(key = "loading") { Loading() }
            } else if (found.isEmpty() && fresh.isEmpty() && new == null && store.found(word)) {
                item(key = "none") {
                    if (store.saved.isEmpty()) {
                        EmptyNote(stringResource(R.string.chat_none), stringResource(R.string.chat_none_about))
                    } else {
                        Column {
                            EmptyNote(stringResource(if (word.isEmpty() && view.unreadOnly) R.string.chat_no_unread else R.string.chat_not_found), null)
                            if (folder != null) {
                                Pill(stringResource(R.string.chat_search_all), Modifier.padding(start = 12.dp)) { chosen.value = null }
                            } else if (word.isEmpty() && view.filters) {
                                Pill(stringResource(R.string.chat_show_all), Modifier.padding(start = 12.dp)) {
                                    view.unreadOnly(false)
                                    view.who(null)
                                }
                            }
                        }
                    }
                }
            }
            if (pinned.isNotEmpty()) item(key = "pinned") { Heading(stringResource(R.string.chat_pinned)) }
            items(pinned, key = { it.id }) { row(it) }
            // What waits for the user goes first.
            val working = others.filter { it.id in busy }.sortedByDescending { it.id in waits }
            if (begun.isNotEmpty() || working.isNotEmpty()) item(key = "working") { Heading(stringResource(R.string.chat_now)) }
            items(begun) { s -> ChatRow(store, null, s.title, "", null, s, null, word, null) { store.show(s) } }
            items(working, key = { it.id }) { row(it) }
            if (byProjects) {
                // Fork: what's begun and not saved yet has no project to be in: it's of now.
                if (quiet.isNotEmpty() || new != null) {
                    if (begun.isEmpty() && working.isEmpty()) item(key = "working") { Heading(stringResource(R.string.chat_now)) }
                    if (new != null) item(key = "new") { ChatRow(store, null, "", "", null, null, new, word, null) { store.openNew() } }
                    items(quiet) { s -> ChatRow(store, null, s.title, "", null, s, null, word, null) { store.show(s) } }
                }
                for (p in order) {
                    val chats = groups.getValue(p)
                    val folded = p in view.folded
                    item(key = "project$p") {
                        ProjectHeader(nameOf(p), store.devices.of(p), chats.size, folded, p == order.first(), p == order.last(), { view.fold(p, !folded) }, { project = p }, { newIn(p) }) { view.move(latest, p, it) }
                    }
                    if (!folded) {
                        val all = p in whole || chats.size <= ChatListView.SHOWN + 1
                        items(if (all) chats else chats.take(ChatListView.SHOWN), key = { it.id }) { row(it) }
                        if (chats.size > ChatListView.SHOWN + 1) item(key = "more$p") { MoreOf(if (all) 0 else chats.size - ChatListView.SHOWN) { whole = if (all) whole - p else whole + p } }
                    }
                }
            } else {
                val days = LinkedHashMap<Any, List<SavedChat>>()
                if (quiet.isNotEmpty() || new != null) days[R.string.chat_today] = emptyList()
                days += others.filter { it.id !in busy }.groupBy { sectionOf(it.at) }
                for ((day, chats) in days) {
                    item(key = "day$day") { Heading(if (day is YearMonth) monthName(day) else stringResource(day as Int)) }
                    if (day == R.string.chat_today) {
                        if (new != null) item(key = "new") { ChatRow(store, null, "", "", null, null, new, word, null) { store.openNew() } }
                        items(quiet) { s -> ChatRow(store, null, s.title, "", null, s, null, word, null) { store.show(s) } }
                    }
                    items(chats, key = { it.id }) { row(it) }
                }
            }
            if (store.hasOlder) {
                item(key = "older") { Older(store) }
            } else if (folder == null && store.found(word) && (word.length >= 3 || word.isEmpty() && !view.filters)) {
                // Fork: only the newest of another computer's chats are here; the older come when asked, or those with the words sought.
                for (d in devices.filter { where == null || where == it.ssh }) {
                    val looked = word.isNotEmpty() && word in store.devices.hits
                    val more = word.isEmpty() && (d.total == 0 || d.have < d.total)
                    if (d.ssh !in store.devices.asking && !more && word.isEmpty()) continue
                    item(key = "device-" + d.ssh) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val note = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint)
                            when {
                                d.ssh in store.devices.asking ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Pulse(size = 10)
                                        BasicText(stringResource(R.string.chat_device_bringing, d.name), style = note)
                                    }
                                looked && store.devices.hits[word].isNullOrEmpty() -> BasicText(stringResource(R.string.chat_device_none, d.name), style = note)
                                looked -> {}
                                word.isNotEmpty() -> Pill(stringResource(R.string.chat_device_find, d.name)) { store.devices.bring(d, word) }
                                else -> Pill(stringResource(R.string.chat_device_more, d.name)) { store.devices.bring(d) }
                            }
                            if (d.ssh in store.devices.missed && d.ssh !in store.devices.asking) {
                                BasicText(stringResource(if (d.vpn.isNotEmpty()) R.string.chat_device_unreached_vpn else R.string.chat_device_unreached, d.name), style = note)
                            }
                        }
                    }
                }
            }
        }
        var asksWho by remember { mutableStateOf(false) }
        val begin = stringResource(R.string.chat_new)
        // Scrolled, it makes room for the chats under it. Fork: held, it asks with whom.
        val atTop by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40 } }
        BeginButton(begin, atTop, if (store.there.size > 1) ({ asksWho = true }) else null) { store.openNew() }
        val allFolded = order.isNotEmpty() && order.all { it in view.folded }
        val foldAll = { view.foldAll(if (allFolded) view.folded - order.toSet() else view.folded + order) }
        // Over the bar with the tabs, and there only while one of them is: the drawer waits for them to go.
        if (asksWho || menu.any || viewing || project?.let { it in order } == true || naming != null || ordering) {
            OverBar {
                if (asksWho) {
                    Sheet(begin, { asksWho = false }) {
                        for (who in store.there) {
                            WhoAction(who) {
                                asksWho = false
                                store.openNew(who)
                            }
                        }
                    }
                }
                ChatMenuSheets(store, menu, pathNameOf)
                if (viewing) ViewSheet(view, store.saved.map { store.whoOf(it.id) }.distinct().sortedBy { it.ordinal }) { viewing = false }
                project?.takeIf { it in order }?.let { p ->
                    ProjectSheet(
                        nameOf(p),
                        order.indexOf(p),
                        order.size,
                        allFolded,
                        onMove = {
                            view.move(latest, p, it)
                            project = null
                        },
                        onTop = {
                            view.toTop(latest, p)
                            project = null
                        },
                        onOrder = {
                            project = null
                            ordering = true
                        },
                        onFoldAll = {
                            foldAll()
                            project = null
                        },
                        onRename = {
                            project = null
                            naming = p
                        },
                    ) { project = null }
                }
                naming?.let { p -> RenameFolder(view, p, pathNameOf(p)) { naming = null } }
                if (ordering) {
                    OrderSheet(order, nameOf, store.devices::of, view.order.isNotEmpty(), allFolded, view::keep, { view.keep(emptyList()) }, foldAll) { ordering = false }
                }
            }
        }
    }
}

/** What's done with a chat of a list, held: its menu, and what that leads to. */
@Stable
internal class ChatMenu {
    var of by mutableStateOf<SavedChat?>(null)
    var renaming by mutableStateOf<SavedChat?>(null)
    var deleting by mutableStateOf<SavedChat?>(null)

    /** Fork: a chat to go on elsewhere, and where: a computer, or this phone (null). */
    var moving by mutableStateOf<Pair<SavedChat, ChatDevice?>?>(null)
    val any get() = of != null || renaming != null || deleting != null || moving != null
}

@Composable
internal fun ChatMenuSheets(
    store: ChatStore,
    menu: ChatMenu,
    nameOf: (String) -> String,
) {
    val context = LocalContext.current
    val openFolder = LocalOpenFolder.current
    menu.of?.let { chat ->
        val held = chat.id in store.pins
        Sheet(chat.title, { menu.of = null }) {
            Action(stringResource(if (held) R.string.chat_unpin else R.string.chat_pin), icon = ChatIcons.Pin) {
                store.pin(chat.id, !held)
                menu.of = null
            }
            val unread = chat.id in store.unread
            Action(stringResource(if (unread) R.string.chat_mark_read else R.string.chat_mark_unread), icon = ChatIcons.Chat) {
                store.mark(chat.id, unread)
                menu.of = null
            }
            Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit) {
                menu.renaming = chat
                menu.of = null
            }
            // Fork: to go on with it in a terminal, here or on the computer it's on, as Orca's history offers.
            if (store.whoOf(chat.id) == ChatWho.Claude) {
                Action(stringResource(R.string.chat_copy_resume), icon = ChatIcons.Copy) {
                    copyText(context, resumeCommand(chat))
                    menu.of = null
                }
            }
            // Fork: all of it goes on elsewhere, the phone or a computer, by one tap and the folder there.
            if (store.whoOf(chat.id) == ChatWho.Claude && chat.id !in store.elsewhere) {
                if (store.devices.of(chat.cwd) != null) {
                    Action(stringResource(R.string.chat_move_here), icon = ChatIcons.Laptop) {
                        menu.moving = chat to null
                        menu.of = null
                    }
                } else {
                    for (d in store.devices.all.filter { it.home.isNotEmpty() }) {
                        Action(stringResource(R.string.chat_move_to, d.name), icon = ChatIcons.Laptop) {
                            menu.moving = chat to d
                            menu.of = null
                        }
                    }
                }
            }
            if (store.devices.of(chat.cwd) == null) {
                Action(stringResource(R.string.chat_open_folder), icon = ChatIcons.Folder) {
                    openFolder(chat.cwd)
                    menu.of = null
                }
            }
            Action(stringResource(R.string.chat_delete), Palette.red, ChatIcons.Delete) {
                menu.deleting = chat
                menu.of = null
            }
        }
    }
    menu.renaming?.let { Rename(store, it) { menu.renaming = null } }
    menu.moving?.let { (chat, to) -> MoveChat(store, chat, to, nameOf) { menu.moving = null } }
    menu.deleting?.let { Delete(store, it) { menu.deleting = null } }
}

/** The list stays as the chats are while it's in sight. */
@Composable
internal fun KeepFresh(store: ChatStore) =
    LaunchedEffect(Unit) {
        while (true) {
            if (store.shown) store.refresh { store.tasks.look() }
            delay(5000)
        }
    }

/** What a folder is called by its path, among [folders]. */
@Composable
internal fun folderNamer(
    store: ChatStore,
    folders: List<String>,
): (String) -> String {
    val home = stringResource(R.string.chat_home)
    val names = remember(folders) { folderNames(folders) }
    val loose = stringResource(R.string.chat_no_folder)
    return { p ->
        when {
            p == Proot.GUEST_HOME || store.devices.of(p)?.home == p -> home
            // Fork: the Claude app's chats begun without a folder (chat-device.py puts them all in this one).
            p.endsWith("/Claude/scratch-workspaces") -> loose
            else -> names[p] ?: p.substringAfterLast('/')
        }
    }
}

/** Over the bar, at the end: what's begun on this screen. Its [words] go away as the list is scrolled. */
@Composable
internal fun BoxScope.BeginButton(
    about: String,
    words: Boolean,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val seed = rememberSeed(BEGIN, 28.dp, Palette.accent)
    Row(
        Modifier
            .align(Alignment.BottomEnd)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(end = 20.dp, bottom = TAB_BAR + 22.dp)
            .then(seed.modifier)
            .clip(RoundedCornerShape(28.dp))
            .background(Palette.accent)
            .combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.chat_who).takeIf { onHold != null }, onLongClick = onHold, onClick = {
                seed.press()
                onClick()
            })
            .semantics { contentDescription = about }
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Mark.Plus, Palette.background, 20)
        AnimatedVisibility(words, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            BasicText(about, Modifier.padding(start = 10.dp), style = Sans.copy(color = Palette.background, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

/** What a page is said to grow from where it has no chat yet: its row, or the button. */
private const val NEW = "new"
private const val BEGIN = "begin"

/** At a list's end while there are chats before those listed: more come as long as it's in sight. */
@Composable
internal fun Older(store: ChatStore) {
    var read by remember { mutableIntStateOf(0) }
    LaunchedEffect(read) { store.older { read++ } }
    BasicText(stringResource(R.string.chat_loading_earlier), Modifier.padding(12.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
}

/** Fork: what goes on with [chat] in a terminal, where it is. */
internal fun resumeCommand(chat: SavedChat) = "cd ${shellQuote(chat.cwd)} && claude --resume ${chat.id}"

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

/** What a chat is under: one of the last days, or its month. */
internal fun sectionOf(at: Long): Any = dayOf(at).let { if (it == R.string.chat_earlier) YearMonth.from(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())) else it }

/** With the year, unless it's this one. */
internal fun monthName(month: YearMonth): String = month.format(DateTimeFormatter.ofPattern(if (month.year == YearMonth.now().year) "LLLL" else "LLLL yyyy", Locale.getDefault())).replaceFirstChar { it.uppercase() }

/** By their last part, or two where that's the same. */
internal fun folderNames(folders: List<String>): Map<String, String> {
    val short = folders.groupingBy { it.substringAfterLast('/') }.eachCount()
    return folders.associateWith { f -> f.substringAfterLast('/').let { if (short[it] == 1) it else f.split('/').takeLast(2).joinToString("/") } }
}

/** As wide as the screen though its list has margins: what scrolls sideways goes on to the edge. */
private fun Modifier.toEdges(margin: Dp) =
    layout { it, limits ->
        val more = margin.roundToPx()
        val wide = it.measure(limits.copy(minWidth = limits.maxWidth + more * 2, maxWidth = limits.maxWidth + more * 2))
        layout(limits.maxWidth, wide.height) { wide.place(-more, 0) }
    }

/** Where chats will be, if they take long enough to be seen missing. */
@Composable
private fun Loading() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        slow = true
    }
    if (!slow) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(30.dp)) {
        for (wide in listOf(0.6f, 0.45f, 0.7f, 0.5f)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(wide).height(16.dp).clip(CircleShape).background(Container))
                Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(Container))
            }
        }
    }
}

@Composable
internal fun EmptyNote(
    title: String,
    about: String?,
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(title, style = Sans.copy(fontWeight = FontWeight.Medium))
        if (about != null) BasicText(about, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint))
    }
}

/** With the words looked for marked, as they are in the chat. */
@Composable
internal fun lit(
    text: String,
    word: String,
): AnnotatedString {
    val style = SpanStyle(background = Palette.accent.copy(alpha = 0.35f), color = Palette.foreground)
    return remember(text, word, style) {
        buildAnnotatedString {
            append(text)
            var at = if (word.isEmpty()) -1 else text.indexOf(word, ignoreCase = true)
            while (at >= 0) {
                addStyle(style, at, at + word.length)
                at = text.indexOf(word, at + word.length, ignoreCase = true)
            }
        }
    }
}

@Composable
private fun CloseSearch(onClick: () -> Unit) {
    val about = stringResource(R.string.chat_search_clear)
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) { Glyph(Mark.Close, Faint, 14) }
}

@Composable
internal fun ClearSearch(search: TextFieldState) {
    val about = stringResource(R.string.chat_search_clear)
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { search.clearText() }.semantics { contentDescription = about }, contentAlignment = Alignment.Center) { Glyph(Mark.Close, Faint, 14) }
}

/** A draft in one line: its words, or the files it has. */
internal fun draftWords(
    text: String,
    files: List<String>,
) = text.replace('\n', ' ').trim().take(120).ifEmpty { files.joinToString { shownName(it) } }

/** As [ChatStore.drafts] keeps it. */
internal fun draftWords(kept: String?) = kept?.split(ChatThread.FILES_MARK, limit = 2)?.let { draftWords(ChatQuote.split(it[0]).second, it.getOrNull(1)?.lines().orEmpty()) }.orEmpty()

@Composable
private fun Heading(text: String) = BasicText(text, Modifier.semantics { heading() }.padding(start = 12.dp, top = 14.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))

/** Of a day the time, of a week the day, else the date. */
internal fun shownTime(
    at: Long,
    /** Not under a day's name, which would tell yesterday's from today's. */
    alone: Boolean = false,
) = when (dayOf(at)) {
    R.string.chat_today -> DateUtils.FORMAT_SHOW_TIME
    R.string.chat_yesterday -> if (alone) DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY else DateUtils.FORMAT_SHOW_TIME
    R.string.chat_week -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
    else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
}

@Composable
internal fun ChatRow(
    store: ChatStore,
    id: String?,
    title: String,
    last: String,
    at: Long?,
    session: ChatSession?,
    /** The draft of one that isn't open, as [ChatStore.drafts] has it. */
    kept: String?,
    word: String,
    onMenu: (() -> Unit)?,
    /** As [shownTime] has it. */
    alone: Boolean = false,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val unread = id in store.unread
    val news = stringResource(R.string.chat_unread)
    val seed = rememberSeed(id ?: session ?: NEW, 20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .then(seed.modifier)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = {
                seed.press()
                onOpen()
            }, onLongClick = onMenu, onLongClickLabel = stringResource(R.string.chat_more))
            .semantics { if (unread) stateDescription = news }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (id != null && store.schedule.kept.values.any { id in it.chats }) ClockMark()
            // What waits for an answer isn't done.
            val tone = if (session != null && session.asks.isNotEmpty()) Tone.waiting else Tone.good
            BasicText(lit(title.ifEmpty { stringResource(R.string.chat_new) }, word), Modifier.weight(1f), style = Sans.copy(fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (at != null) {
                BasicText(DateUtils.formatDateTime(context, at, shownTime(at, alone)), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (unread) tone else Faint))
            }
            if (unread) Box(Modifier.size(10.dp).clip(CircleShape).background(tone))
        }
        val goesOn = if (id != null && session?.busy != true) store.schedule.goOnOf(id)?.let(store.schedule::nextOf) else null
        // Fork: what waits for a connection.
        val netWait = if (session?.busy == true) null else store.net.waits[session?.netKey ?: id]
        val draft = if (session != null) draftWords(session.draft.text.toString(), session.files) else draftWords(kept)
        val state =
            when {
                id in store.cut -> stringResource(R.string.chat_cut_short) to Tone.bad
                session != null && session.asks.isNotEmpty() -> stringResource(R.string.chat_waits) to Tone.waiting
                session != null && session.busy -> doing(session) to Tone.working
                id in store.elsewhere -> stringResource(R.string.chat_elsewhere) to Tone.working
                // Fork: at work on another computer, begun there.
                id != null && session?.running != true && store.devices.all.any { it.runs(id) } -> stringResource(R.string.chat_there_working, store.devices.all.first { it.runs(id) }.name) to Tone.working
                netWait != null -> stringResource(if (netWait.words.isEmpty()) R.string.chat_net_planned else R.string.chat_net_sends) to Palette.foreground
                session != null && session.tasks.isNotEmpty() -> (if (session.tasks.size == 1) behindFor(session.tasks[0]) else stringResource(R.string.chat_background, session.tasks.size)) to Faint
                draft.isNotEmpty() -> stringResource(R.string.chat_draft, draft) to Palette.accent
                goesOn != null -> stringResource(R.string.chat_go_on_planned, soon(context, goesOn.toInstant().toEpochMilli())) to Palette.foreground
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
            // Fork: most are with Claude, and need no sign of it.
            (session?.who ?: store.whoOf(id)).let { if (it != ChatWho.Claude) WhoMark(it, 18) }
            // Fork: a chat on another computer, quietly.
            (session?.cwd ?: store.saved.firstOrNull { it.id == id }?.cwd)?.let(store.devices::of)?.let { DeviceMark(it) }
            BasicText(
                lit(found ?: state?.first ?: last, if (found == null && state != null) "" else word),
                style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (found == null) state?.second ?: Faint else Faint),
                maxLines = if (found != null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Fork: where on the computer [to] (or this phone, when null) a chat goes on: a folder of those where chats were held there. */
@Composable
private fun MoveChat(
    store: ChatStore,
    chat: SavedChat,
    to: ChatDevice?,
    nameOf: (String) -> String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    // Not the Claude app's own folders of chats begun without one: a long path that no one chose.
    val folders = if (to != null) (to.folders + to.home).distinct().filterNot { "/Claude/scratch-workspaces/" in it } else store.folders
    val went = stringResource(R.string.chat_moved, to?.name ?: stringResource(R.string.chat_this_phone))
    val from = to ?: store.devices.of(chat.cwd)
    val failed = if (from == null) "" else stringResource(if (from.vpn.isNotEmpty()) R.string.chat_device_unreached_vpn else R.string.chat_device_unreached, from.name)
    Sheet(stringResource(R.string.chat_move_where), onDismiss) {
        for (f in folders) {
            Action(nameOf(f), icon = ChatIcons.Folder, about = f) {
                onDismiss()
                Toast.makeText(context, context.getString(R.string.chat_moving), Toast.LENGTH_SHORT).show()
                store.move(chat, to, f) { ok -> Toast.makeText(context, if (ok) went else failed, Toast.LENGTH_LONG).show() }
            }
        }
    }
}
