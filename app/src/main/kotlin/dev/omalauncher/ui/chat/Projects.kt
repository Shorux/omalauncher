package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatDevice
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.theme.Palette

/** Fork: the folders chats are held in, as the Claude app's projects: the pinned ones, then all; one of them has its chats. */
@Composable
internal fun ProjectsScreen(
    store: ChatStore,
    list: LazyListState,
    open: MutableState<String?>,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
) {
    KeepFresh(store)
    val view = store.view
    val past = store.schedule.past
    val groups = store.saved.filter { it.id !in past }.groupBy { it.cwd }.mapValues { (_, c) -> c.sortedByDescending { it.at } }
    val byPath = folderNamer(store, groups.keys.sorted())
    val nameOf = { p: String -> view.names[p] ?: byPath(p) }
    val latest = groups.mapValues { (_, c) -> c.first().at }
    val order = view.sorted(latest)
    var held by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<String?>(null) }
    var ordering by remember { mutableStateOf(false) }
    val chat = remember { ChatMenu() }
    val begin = { p: String -> store.openNew(if (store.devices.of(p) != null) ChatWho.Claude else null).cwd = p }
    // Its last chat may be gone meanwhile.
    val shown = open.value?.takeIf { it in groups || !store.listed }
    BackHandler(shown != null) { open.value = null }
    AnimatedContent(
        shown,
        transitionSpec = {
            val on = if (targetState != null) 1 else -1
            (slideInHorizontally(tween(300)) { on * it / 8 } + fadeIn(tween(220, delayMillis = 60))) togetherWith (slideOutHorizontally(tween(300)) { -on * it / 8 } + fadeOut(tween(120)))
        },
        label = "project",
    ) { project ->
        if (project != null) {
            val chats = rememberLazyListState()
            MainPage(nameOf(project), onMenu, onBack = { open.value = null }, buttons = { store.devices.of(project)?.let { Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { DeviceMark(it) } } }) {
                LazyColumn(Modifier.fillMaxSize(), state = chats, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 128.dp + TAB_BAR)) {
                    items(groups[project].orEmpty(), key = { it.id }) { one -> ChatRow(store, one.id, one.title, one.last, one.at, store.open.firstOrNull { it.id == one.id }, store.drafts[one.id], "", { chat.of = one }, alone = true) { store.openSaved(one) } }
                    if (store.hasOlder) item(key = "older") { Older(store) }
                }
                val atTop by remember { derivedStateOf { chats.firstVisibleItemIndex == 0 && chats.firstVisibleItemScrollOffset < 40 } }
                BeginButton(stringResource(R.string.chat_new), atTop) { begin(project) }
            }
        } else {
            MainPage(stringResource(R.string.chat_tab_projects), onMenu, buttons = {
                IconButton(ChatIcons.Search, stringResource(R.string.chat_search), beside(first = true, last = order.size <= 1), onClick = onSearch)
                if (order.size > 1) IconButton(ChatIcons.Filter, stringResource(R.string.chat_project_order), beside(first = false, last = true)) { ordering = true }
            }) {
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 40.dp + TAB_BAR)) {
                    if (store.listed && order.isEmpty()) {
                        item(key = "none") { EmptyNote(stringResource(R.string.chat_projects_none), stringResource(R.string.chat_projects_none_about)) }
                        return@LazyColumn
                    }
                    val (pinned, others) = order.partition { it in view.pinned }
                    val row: @Composable (String) -> Unit = { p -> ProjectRow(store, nameOf(p), groups.getValue(p), store.devices.of(p), { held = p }) { open.value = p } }
                    item(key = "pinned") { Quiet(stringResource(R.string.chat_pinned), Modifier.padding(bottom = 6.dp)) }
                    if (pinned.isEmpty() && order.isNotEmpty()) {
                        item(key = "hint") {
                            BasicText(
                                stringResource(R.string.chat_projects_pin_about),
                                Modifier.padding(horizontal = 12.dp).padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).padding(horizontal = 32.dp, vertical = 28.dp),
                                style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint, textAlign = TextAlign.Center),
                            )
                        }
                    }
                    items(view.pinned.filter { it in pinned }, key = { it }) { row(it) }
                    if (others.isNotEmpty()) item(key = "all") { Quiet(stringResource(R.string.chat_projects_all), Modifier.padding(top = 28.dp, bottom = 6.dp)) }
                    items(others, key = { it }) { row(it) }
                    if (store.hasOlder) item(key = "older") { Older(store) }
                }
            }
        }
    }
    if (held != null || naming != null || ordering || chat.any) {
        OverBar {
            held?.let { p ->
                val pinned = p in view.pinned
                Sheet(nameOf(p), { held = null }) {
                    Action(stringResource(if (pinned) R.string.chat_unpin else R.string.chat_pin), icon = ChatIcons.Pin) {
                        view.pin(p, !pinned)
                        held = null
                    }
                    Action(stringResource(R.string.chat_new), icon = ChatIcons.Chat) {
                        held = null
                        begin(p)
                    }
                    Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit) {
                        naming = p
                        held = null
                    }
                    if (store.devices.of(p) == null) {
                        val openFolder = LocalOpenFolder.current
                        Action(stringResource(R.string.chat_open_folder), icon = ChatIcons.Folder) {
                            openFolder(p)
                            held = null
                        }
                    }
                }
            }
            naming?.let { p -> RenameFolder(view, p, byPath(p)) { naming = null } }
            if (ordering) OrderSheet(order, nameOf, store.devices::of, view.order.isNotEmpty(), false, view::keep, { view.keep(emptyList()) }, null) { ordering = false }
            ChatMenuSheets(store, chat, byPath)
        }
    }
}

@Composable
private fun ProjectRow(
    store: ChatStore,
    name: String,
    chats: List<SavedChat>,
    device: ChatDevice?,
    onHold: () -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val unread = chats.any { it.id in store.unread }
    val news = stringResource(R.string.chat_unread)
    val said = stringResource(R.string.chat_project_count, name, chats.size) + device?.let { ", " + stringResource(R.string.chat_on_device, it.name) }.orEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onLongClickLabel = stringResource(R.string.chat_more), onLongClick = onHold, onClick = onClick)
            .semantics {
                contentDescription = said
                if (unread) stateDescription = news
            }.heightIn(min = 60.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(if (device != null) ChatIcons.Laptop else ChatIcons.Folder, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.accent))
        BasicText(name, Modifier.weight(1f), style = Sans.copy(fontSize = 17.sp, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(DateUtils.formatDateTime(context, chats.first().at, shownTime(chats.first().at, alone = true)), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1)
        if (unread) Spot(Tone.good, 10)
    }
}
