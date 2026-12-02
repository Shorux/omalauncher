package dev.omalauncher.ui.chat

import androidx.compose.ui.text.style.TextAlign
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.changes
import dev.omalauncher.chat.FileChange
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Image
import dev.omalauncher.chat.ChatMode
import androidx.compose.runtime.mutableStateMapOf
import android.text.format.DateUtils
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.systemBars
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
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
    var attaching by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<ChatItem.User?>(null) }
    var filesBack by remember { mutableStateOf<ChatItem.User?>(null) }
    /** The message they were changed for. */
    var changed by remember { mutableStateOf<String?>(null) }
    var allChanged by remember { mutableStateOf(false) }
    var planned by remember { mutableStateOf<ChatPlan?>(null) }
    LaunchedEffect(session) {
        while (true) {
            if (store.shown) session.follow()
            delay(2000)
        }
    }
    val finding = remember(session.find) { session.find?.let(::Finding) }
    if (finding != null) Find(session, finding)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))) {
            if (finding != null) FindField(finding) { session.find = null } else Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground) { store.show(null) }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { details = true }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    BasicText(session.title.ifEmpty { stringResource(R.string.chat_new) }, style = Sans.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val full = if (session.context100 >= 0) " · " + stringResource(R.string.chat_context_short, session.context100) else ""
                    BasicText(
                        if (session.busyElsewhere) stringResource(R.string.chat_elsewhere) else folderName(session.cwd) + full,
                        style = Sans.copy(fontSize = 13.sp, lineHeight = 17.sp, color = if (session.busyElsewhere) Palette.accent else Faint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!session.unused) {
                    RoundButton(Mark.Plus, stringResource(R.string.chat_new), Palette.foreground) { store.openNew() }
                    RoundButton(Mark.More, stringResource(R.string.chat_details), Palette.foreground) { details = true }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { CompositionLocalProvider(LocalFinding provides finding) { Transcript(store, session, onHold = { held = it }, onChanges = { changed = it }) } }
            val ask = session.asks.firstOrNull()
            if (ask != null) key(ask.id) { if (ask.questions.isEmpty()) Permission(session, ask) else Questions(session, ask) } else if (finding != null) FindBar(session, finding) else Composer(store, session, onOptions = { options = true }, onAttach = { attaching = true })
        }
        if (options) Options(store, session) { options = false }
        if (attaching) Attach(session) { attaching = false }
        changed?.let { Changes(store, session, it) { changed = null } }
        if (allChanged) Changes(store, session, null) { allChanged = false }
        held?.let { item ->
            MessageMenu(
                session,
                item,
                onFiles = {
                    held = null
                    filesBack = item
                },
                onPlan = {
                    held = null
                    planned = newPlan(item.text, session.cwd)
                },
            ) { held = null }
        }
        planned?.let { PlanSheet(store, it) { planned = null } }
        filesBack?.let { FilesBack(session, it) { filesBack = null } }
        if (details) {
            Details(
                store,
                session,
                onOptions = {
                    details = false
                    options = true
                },
                onChanges = {
                    details = false
                    allChanged = true
                },
                onFind = {
                    details = false
                    session.find = ""
                },
            ) { details = false }
        }
    }
}

internal sealed interface TurnRow {
    data class One(
        val item: ChatItem,
        /** The turn's last words. */
        val answer: Boolean = false,
        /** Made in the turn they end, by Claude's own tools. */
        val changes: List<FileChange> = emptyList(),
        /** The message that turn was for. */
        val asked: String = "",
    ) : TurnRow

    data class Fold(
        val key: String,
        val items: List<ChatItem>,
        val took: Long,
    ) : TurnRow
}

/** That Claude thinks is still to be seen, but not what. */
internal fun withoutThoughts(
    items: List<ChatItem>,
    busy: Boolean,
): List<ChatItem> =
    items.mapIndexedNotNull { i, item ->
        if (item !is ChatItem.Tools) return@mapIndexedNotNull item
        val steps = item.steps.filterIndexed { n, step -> step.act != null || busy && i == items.lastIndex && n == item.steps.lastIndex }.map { if (it.act == null) it.copy(detail = "") else it }
        if (steps.isEmpty()) null else item.copy(steps = steps)
    }

/** A turn that's over shows its question and answer; what led there is one line between them. */
internal fun turnRows(
    items: List<ChatItem>,
    busy: Boolean,
): List<TurnRow> {
    val out = ArrayList<TurnRow>()
    var i = 0
    while (i < items.size) {
        var began = 0L
        var asked = ""
        (items[i] as? ChatItem.User)?.let {
            out += TurnRow.One(it)
            began = it.at
            asked = it.uuid
            i++
        }
        var end = i
        while (end < items.size && items[end] !is ChatItem.User) end++
        val turn = items.subList(i, end)
        val answer = if (busy && end == items.size) -1 else turn.indexOfLast { it is ChatItem.Reply }
        val head = if (answer > 0) turn.subList(0, answer) else emptyList()
        val folds = head.any { it is ChatItem.Tools } && head.none { it is ChatItem.Note && it.error }
        if (folds) {
            val ended = (turn[answer] as ChatItem.Reply).at
            out += TurnRow.Fold("fold${head.first().key}", head.toList(), if (began in 1 until ended) ended - began else 0)
        }
        for (n in (if (folds) answer else 0) until turn.size) out += TurnRow.One(turn[n], n == answer, if (n == answer) changes(turn) else emptyList(), if (n == answer) asked else "")
        i = end
    }
    return out
}

@Composable
private fun Transcript(
    store: ChatStore,
    session: ChatSession,
    onHold: (ChatItem.User) -> Unit,
    onChanges: (String) -> Unit,
) {
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val shown =
        turnRows(if (store.thoughts == ChatThoughts.Never) withoutThoughts(session.items.toList(), session.busy) else session.items.toList(), session.busy)
            .flatMap { row -> if (row is TurnRow.Fold && opened[row.key] == true) listOf(row) + row.items.map { TurnRow.One(it) } else listOf(row) }
            .asReversed()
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
    // More of it comes before the top is reached.
    val nearTop by remember { derivedStateOf { list.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 4 } } }
    if (nearTop && session.hasEarlier) {
        LaunchedEffect(Unit) {
            while (true) {
                session.loadEarlier()
                delay(100)
            }
        }
    }
    val finding = LocalFinding.current
    val rows by rememberUpdatedState(shown)
    val working by rememberUpdatedState(session.busy && session.asks.isEmpty() && !namedAbove(session))
    val window = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(finding?.at) {
        val at = finding?.at ?: return@LaunchedEffect
        fun say(what: String) = println("find: " + at.part + " " + android.os.SystemClock.uptimeMillis() + " " + what)
        try {

        fun row() = rows.indexOfFirst { it is TurnRow.One && it.item.key == at.key }
        rows.firstOrNull { row -> row is TurnRow.Fold && row.items.any { it.key == at.key } }?.let { opened[(it as TurnRow.Fold).key] = true }
        repeat(20) { if (row() < 0) withFrameNanos {} }
        val i = row()
        say("row $i")
        if (i < 0) return@LaunchedEffect
        list.scrollToItem(i + if (working) 1 else 0)
        say("scrolled")
        // Once it's drawn, and again if it has grown to show all of itself.
        repeat(2) {
            repeat(2) { withFrameNanos {}; say("frame") }
            repeat(30) { if (finding.y() == null) { withFrameNanos {}; say("no y") } }
            val y = finding.y()
            val box = window[0]
            say("y $y")
            if (y != null && box != null && box.isAttached) say("by " + list.scrollBy(box.positionInWindow().y + box.size.height / 2f - y))
        }
        } catch (e: Throwable) {
            say("gone $e")
            throw e
        }
    }
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 1 } }
    Box(Modifier.fillMaxSize().onGloballyPositioned { window[0] = it }) {
        // From the bottom, so it stays at the newest words while they come, and where the user scrolled to otherwise.
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            if (working) item(key = "working") { Working(session) }
            itemsIndexed(shown, key = { _, row -> if (row is TurnRow.One) row.item.key else (row as TurnRow.Fold).key }) { i, row ->
                if (row is TurnRow.Fold) {
                    WorkFold(row, opened[row.key] == true) { opened[row.key] = opened[row.key] != true }
                    return@itemsIndexed
                }
                when (val item = (row as TurnRow.One).item) {
                    is ChatItem.User -> UserBubble(item) { onHold(item) }
                    is ChatItem.Reply -> Reply(item, row.answer, made(store, session, row)) { onChanges(row.asked) }
                    is ChatItem.Tools -> WorkRun(item, live = i == 0 && session.busy, showThoughts = store.thoughts)
                    is ChatItem.Note -> Note(item, if (item.canContinue && i == 0 && !session.busy) session::goOn else null) { session.undoBack(item) }
                }
            }
            if (session.hasEarlier) item(key = "earlier") { BasicText(stringResource(R.string.chat_loading_earlier), Modifier.fillMaxWidth().padding(vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, color = Faint, textAlign = TextAlign.Center)) }
        }
        // The search has a way down of its own.
        if (away && finding == null) {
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
                for (folder in store.folders.take(8)) Chip(if (folder == "/root") stringResource(R.string.chat_home) else folderName(folder), session.cwd == folder) { session.cwd = folder }
            }
        }
    }
}

@Composable
internal fun doing(session: ChatSession): String {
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

/** Only where nothing above says it: a step is named and timed by its own card, and words coming are there to see. */
@Composable
private fun Working(session: ChatSession) {
    val words = session.stopping || session.retrying || session.doing == ChatDoing.Compacting || session.doing == ChatDoing.Waiting
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pulse()
        if (words) BasicText(doing(session), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(since(session.startedAt), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
    }
}

/** Whether a step's card is the last thing shown and says all there is to say. */
private fun namedAbove(session: ChatSession) =
    session.items.lastOrNull() is ChatItem.Tools && !session.stopping && !session.retrying && session.doing != ChatDoing.Compacting

@Composable
internal fun Details(
    store: ChatStore,
    session: ChatSession,
    onOptions: () -> Unit,
    onChanges: () -> Unit,
    onFind: () -> Unit,
    onDismiss: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val chat = store.saved.firstOrNull { it.id == session.id }
    LaunchedEffect(session) { session.measure() }
    if (renaming && chat != null) return Rename(store, chat) { renaming = false }
    if (deleting && chat != null) return Delete(store, chat) { deleting = false }
    Sheet(session.title.ifEmpty { stringResource(R.string.chat_new) }, onDismiss) {
        BasicText(folderName(session.cwd), Modifier.padding(start = 14.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
        if (session.context100 >= 0) Meter(stringResource(R.string.chat_context), stringResource(R.string.chat_context_value, session.contextTokens / 1000, session.context100), session.context100)
        for (limit: ChatLimit in store.limits) {
            val reset = if (limit.resetsAt > 0) DateUtils.getRelativeTimeSpanString(limit.resetsAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() } else ""
            Meter(stringResource(limit.label), stringResource(R.string.chat_limit_value, limit.percent, reset), limit.percent)
        }
        if (session.context100 < 0 && store.limits.isEmpty()) BasicText(stringResource(R.string.chat_context_later), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
        Choice(stringResource(R.string.chat_options), store.modelName(session.model) + " · " + stringResource(session.mode.label), false, onOptions)
        val openFolder = LocalOpenFolder.current
        Action(stringResource(R.string.chat_find), icon = ChatIcons.Search, onClick = onFind)
        Action(stringResource(R.string.chat_changes), icon = ChatIcons.Changes, onClick = onChanges)
        Action(stringResource(R.string.chat_open_folder), icon = ChatIcons.Folder) { openFolder(session.cwd) }
        if (chat != null) {
            val pinned = chat.id in store.pins
            if (!session.busy) {
                Action(stringResource(R.string.chat_compact), icon = ChatIcons.Compress) {
                    onDismiss()
                    session.compact()
                }
            }
            Action(stringResource(if (pinned) R.string.chat_unpin else R.string.chat_pin), icon = ChatIcons.Pin) { store.pin(chat.id, !pinned) }
            Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit) { renaming = true }
        }
        SheetHeading(stringResource(R.string.chat_text_size))
        FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((scale, name) in listOf(0.88f to R.string.chat_text_small, 1f to R.string.chat_text_normal, 1.15f to R.string.chat_text_large, 1.3f to R.string.chat_text_largest)) {
                Chip(stringResource(name), store.textScale == scale) { store.textScale = scale }
            }
        }
        SheetHeading(stringResource(R.string.chat_show_thoughts))
        FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((show, name) in listOf(ChatThoughts.Never to R.string.chat_thoughts_never, ChatThoughts.Live to R.string.chat_thoughts_live, ChatThoughts.Always to R.string.chat_thoughts_always)) {
                Chip(stringResource(name), store.thoughts == show) { store.thoughts = show }
            }
        }
        if (chat != null) Action(stringResource(R.string.chat_delete), Palette.red, ChatIcons.Delete) { deleting = true }
    }
}

@Composable
internal fun Action(
    text: String,
    color: Color = Color.Unspecified,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(18.dp),
) {
    if (icon != null) Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(if (color == Color.Unspecified) Faint else color))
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
