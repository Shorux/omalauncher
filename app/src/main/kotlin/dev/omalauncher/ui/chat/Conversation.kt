package dev.omalauncher.ui.chat

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import dev.omalauncher.chat.toldIn
import dev.omalauncher.chat.ChatDevice
import dev.omalauncher.chat.ChatWho
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatChecklist
import dev.omalauncher.voice.Act
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.chat.ChatTimes
import dev.omalauncher.chat.changes
import dev.omalauncher.chat.ended
import dev.omalauncher.chat.turns
import dev.omalauncher.chat.FileChange
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Image
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.given
import dev.omalauncher.chat.parts
import dev.omalauncher.chat.shownIn
import dev.omalauncher.chat.createdFor
import dev.omalauncher.chat.ChatDoing
import dev.omalauncher.chat.ChatFind
import dev.omalauncher.chat.ChatFrom
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatTask
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.setup.Coming
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun Conversation(
    store: ChatStore,
    session: ChatSession,
) {
    var options by remember { mutableStateOf<OptionsOf?>(null) }
    var writing by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var behind by remember { mutableStateOf(false) }
    var limits by remember { mutableStateOf(false) }
    var context by remember { mutableStateOf(false) }
    var attaching by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf<ChatWho?>(null) }
    var held by remember { mutableStateOf<ChatItem.User?>(null) }
    var answered by remember { mutableStateOf<ChatItem.Reply?>(null) }
    var filesBack by remember { mutableStateOf<ChatItem.User?>(null) }
    var ready by remember { mutableStateOf<ReadyScreen?>(null) }
    /** The message they were changed for. */
    var changed by remember { mutableStateOf<String?>(null) }
    var allChanged by remember { mutableStateOf(false) }
    var planned by remember { mutableStateOf<ChatPlan?>(null) }
    var task by remember { mutableStateOf<ChatTask?>(null) }
    var agent by remember { mutableStateOf<String?>(null) }
    var work by remember { mutableStateOf<WorkOf?>(null) }
    val flight = remember { Flight() }
    /** Reading what was said before: the field takes less room meanwhile. */
    val back = remember { mutableStateOf(false) }
    var small by remember { mutableStateOf(false) }
    val onTask: (ChatTask) -> Unit = {
        agent = session.agentStep(it.id)?.id
        if (agent == null) task = it
    }
    LaunchedEffect(session) {
        while (true) {
            if (store.shown) session.follow()
            delay(2000)
        }
    }
    val finding = remember(session.find) { session.find?.let(::Finding) }
    if (finding != null) Find(session, finding)
    CompositionLocalProvider(LocalFlight provides flight) { Box(Modifier.fillMaxSize()) {
        val ask = session.asks.firstOrNull()
        Over(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)),
            head = {
                Heading(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top)).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                    before = { RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, background = OnDesk, glyph = 18) { store.show(null) } },
                    title = {
                        Column(
                            Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = session.id != null, onClickLabel = stringResource(R.string.chat_details), role = Role.Button) { details = true }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(session.title.ifEmpty { stringResource(R.string.chat_new) }, style = Sans.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val offline = store.net.absent && !session.busyElsewhere
                            val full = if (session.context100 >= 0) " · " + stringResource(R.string.chat_context_short, session.context100) else ""
                            BasicText(
                                if (session.runningOn != null) stringResource(R.string.chat_there_working, session.runningOn!!) else if (session.busyElsewhere) stringResource(R.string.chat_elsewhere) else if (offline) stringResource(R.string.chat_net_none) else (store.devices.of(session.cwd)?.let { d -> d.name + " · " + session.cwd.replaceFirst(d.home, "~") } ?: folderName(session.cwd)) + full,
                                style = Sans.copy(fontSize = 13.sp, lineHeight = 17.sp, color = if (session.busyElsewhere) Tone.working else if (offline) Tone.waiting else Faint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    after = {
                        // Side by side they're one shape, as in the Claude app.
                        val ring = session.who.tellsLimits
                        val more = store.saved.any { it.id == session.id }
                        if (ring) Box(Modifier.clip(beside(first = true, last = !more)).background(OnDesk)) { LimitsButton(store, session) { limits = true } }
                        if (ring && more) Spacer(Modifier.size(2.dp))
                        if (more) Box(Modifier.clip(beside(first = !ring, last = true)).background(OnDesk)) { RoundButton(Mark.More, stringResource(R.string.chat_menu), Palette.foreground, glyph = 18, shape = RectangleShape) { menu = true } }
                    },
                )
            },
            foot = {
                Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))) {
                    if (ask != null) key(ask.id) { if (ask.questions.isEmpty()) Permission(session, ask) else Questions(session, ask) } else Composer(store, session, writing, { writing = it }, back.value, { small = it }, onOptions = { options = it }, onAttach = { attaching = true }, onContext = { context = true }, onReady = { ready = it }, onTask = onTask)
                }
            },
            whole = writing && ask == null,
            less = small && ask == null,
        ) { CompositionLocalProvider(LocalFinding provides finding, LocalOpenFile provides openHere(session.cwd), LocalSeenIn provides seenIn(session)) { Transcript(store, session, back, onHold = { held = it }, onMore = { answered = it }, onChanges = { changed = it }, onTask = onTask, onAgent = { agent = it }, onOther = { other = it }, onWork = { work = it }) } }
        // Before those that open from it, which are over it.
        work?.let { CompositionLocalProvider(LocalOpenFile provides openHere(session.cwd), LocalSeenIn provides seenIn(session)) { WorkSheet(store, session, it, onTask, { one -> agent = one }) { work = null } } }
        if (behind) BehindSheet(session, onTask) { behind = false }
        task?.let { TaskSheet(store, session, it) { task = null } }
        agent?.let { AgentSheet(store, session, it, { one -> agent = one }) { agent = null } }
        if (limits) Limits(store, session) { limits = false }
        if (context) ContextSheet(session) { context = false }
        options?.let { Options(store, session, it) { options = null } }
        other?.let { who -> Sheet(stringResource(R.string.chat_go_on_with, who.title), { other = null }) { GoOnWith(store, session, who, on = true) { other = null } } }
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
                onReady = {
                    held = null
                    ready = ReadyScreen.One(null, item.text)
                },
                onBranch = {
                    held = null
                    store.branch(session, item)
                },
            ) { held = null }
        }
        answered?.let { item ->
            AnswerMenu(item, onBranch = {
                answered = null
                store.branch(session, item)
            }) { answered = null }
        }
        ready?.let { ReadySheet(store, it, { to -> ready = to }) { ready = null } }
        planned?.let { PlanSheet(store, it) { planned = null } }
        filesBack?.let { FilesBack(session, it) { filesBack = null } }
        if (details) {
            Details(
                session,
                onContext = {
                    details = false
                    context = true
                },
                onChanges = {
                    details = false
                    allChanged = true
                },
            ) { details = false }
        }
        if (menu) {
            ChatMenu(store, session, onBehind = {
                menu = false
                behind = true
            }) { menu = false }
        }
    } }
}

/** Buttons side by side are one shape, which these are the ends of. */
internal fun beside(
    first: Boolean,
    last: Boolean,
) = RoundedCornerShape(topStart = if (first) 24.dp else 8.dp, bottomStart = if (first) 24.dp else 8.dp, topEnd = if (last) 24.dp else 8.dp, bottomEnd = if (last) 24.dp else 8.dp)

@Composable
private fun seenIn(session: ChatSession): SeenIn? {
    val id = session.id ?: return null
    return remember(session, id) { SeenIn(id) { path -> session.items.asReversed().firstNotNullOfOrNull { item -> (item as? ChatItem.Tools)?.steps?.lastOrNull { it.detail == path && it.result != null && lookedAt(it) != null } } } }
}

/** Claude names files from the chat's folder, too. */
@Composable
private fun openHere(cwd: String): (String) -> Unit {
    val open = LocalOpenFile.current
    return remember(open, cwd) { { path -> open(if (path.startsWith("/")) path else cwd.trimEnd('/') + "/" + path.removePrefix("./")) } }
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
        /** Files sent to the user in it. */
        val given: List<String> = emptyList(),
        /** Files that are to be seen in the answers before it already. */
        val seen: Set<String> = emptySet(),
    ) : TurnRow

    data class Fold(
        val key: String,
        val items: List<ChatItem>,
        val took: Long,
        /** Fork: the plan of the work it puts away, shown first when it's opened. */
        val plan: Plan? = null,
    ) : TurnRow

    /** Fork: the plan Claude keeps, as the Claude app shows it over the work. */
    data class Plan(
        val key: String,
        val lines: List<ChatChecklist.Line>,
        val live: Boolean,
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
internal class TurnRows {
    private val ChatItem.quiet get() = this is ChatItem.Reply && text.trimStart().startsWith(ChatPlan.QUIET)

    /** What Claude said only to itself, waiting for something in the background, is a part of the work that went on after it. */
    private fun withoutQuiet(parts: List<List<ChatItem>>): List<List<ChatItem>> {
        val out = ArrayList<List<ChatItem>>()
        for (part in parts) if (out.lastOrNull()?.lastOrNull { it is ChatItem.Reply }?.quiet == true) out[out.lastIndex] = out.last() + part else out += part
        return out
    }

    private class Kept(
        val turn: List<ChatItem>,
        val live: Boolean,
        val thoughts: Boolean,
        val rows: List<TurnRow>,
        /** The plan as the turns before left it, and as this one does. */
        val planBefore: List<ChatChecklist.Line>?,
        val planAfter: List<ChatChecklist.Line>?,
    )

    private var kept = HashMap<Long, Kept>()

    /** Words come many times a second, and only the last turn changes with them. */
    fun of(
        items: List<ChatItem>,
        busy: Boolean,
        thoughts: Boolean = true,
    ): List<TurnRow> {
        val turns = turns(items)
        val now = HashMap<Long, Kept>(turns.size * 2)
        val out = ArrayList<TurnRow>()
        var plan: List<ChatChecklist.Line>? = null
        turns.forEachIndexed { n, turn ->
            val live = busy && n == turns.lastIndex
            val old = kept[turn.first().key]?.takeIf { k -> k.live == live && k.thoughts == thoughts && k.planBefore == plan && k.turn.size == turn.size && turn.indices.all { k.turn[it] === turn[it] } }
            val it =
                old ?: run {
                    val planned = arrayOf(plan)
                    Kept(turn, live, thoughts, rows(if (thoughts) turn else withoutThoughts(turn, live), live, planned), plan, planned[0])
                }
            now[turn.first().key] = it
            out += it.rows
            plan = it.planAfter
        }
        kept = now
        return out
    }

    private fun rows(
        items: List<ChatItem>,
        live: Boolean,
        /** The plan so far (the Claude app's goes on from one message to the next), left as this turn leaves it. */
        plan: Array<List<ChatChecklist.Line>?>,
    ): List<TurnRow> {
        val user = items.firstOrNull() as? ChatItem.User
        val out = ArrayList<TurnRow>()
        if (user != null) out += TurnRow.One(user)
        val did = parts(if (user != null) items.drop(1) else items)
        val parts = withoutQuiet(did)
        // What was changed for the message is under its last answer.
        val last = parts.indices.lastOrNull { n -> !(live && n == parts.lastIndex) && parts[n].any { it is ChatItem.Reply } }
        parts.forEachIndexed { n, part ->
            val goesOn = live && n == parts.lastIndex
            val answer = if (goesOn) -1 else part.indexOfLast { it is ChatItem.Reply }
            val head = part.subList(0, if (goesOn) part.size - did.last().size else answer.coerceAtLeast(0))
            val folds = head.any { it is ChatItem.Tools || it.quiet } && head.none { it is ChatItem.Note && it.error }
            // Over the work while it goes on; put away with it after.
            val steps = part.asSequence().filterIsInstance<ChatItem.Tools>().flatMap { it.steps }
            val planned = if (steps.any { it.act?.verb == Act.Verb.Plan }) ChatChecklist.of(steps, plan[0]) else null
            if (planned != null) plan[0] = planned
            val shown = planned?.let { TurnRow.Plan("plan${part.first().key}", it, goesOn) }
            // Where it was first made: over the work put away, or among what goes on.
            val planAt = part.indexOfFirst { item -> item is ChatItem.Tools && item.steps.any { it.act?.verb == Act.Verb.Plan } }
            val inFold = folds && planAt < head.size
            if (shown != null && goesOn && inFold) out += shown
            if (folds) {
                val began = (part.first() as? ChatItem.Woke)?.at ?: user?.at ?: 0
                val ended = ((if (goesOn) head.lastOrNull { it is ChatItem.Reply } else part[answer]) as? ChatItem.Reply)?.at ?: 0
                out += TurnRow.Fold("fold${head.first().key}", head.toList(), if (began in 1 until ended) ended - began else 0, shown.takeIf { !goesOn && inFold })
            }
            for (i in (if (folds) head.size else 0) until part.size) {
                if (i == planAt && shown != null) out += shown
                // What ended in the background is in the chat's menu; here it's only what came of it.
                if (part[i] is ChatItem.Woke) continue
                out +=
                    when {
                        i != answer -> TurnRow.One(part[i])
                        n != last -> TurnRow.One(part[i], true, given = given(part))
                        else -> TurnRow.One(part[i], true, changes(items), user?.uuid.orEmpty(), given(part), shownIn(parts.take(n).flatten()))
                    }
            }
        }
        return out
    }
}

@Composable
private fun Transcript(
    store: ChatStore,
    session: ChatSession,
    /** Whether the talk's end is out of sight. */
    back: MutableState<Boolean>,
    onHold: (ChatItem.User) -> Unit,
    onMore: (ChatItem.Reply) -> Unit,
    onChanges: (String) -> Unit,
    onTask: (ChatTask) -> Unit,
    onAgent: (String) -> Unit,
    onOther: (ChatWho) -> Unit,
    onWork: (WorkOf) -> Unit,
) {
    /** Laid out here rather than in a sheet: what was looked for is in it. */
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val turnRows = remember { TurnRows() }
    val shown =
        ChatTimes
            .of("rows", ChatTimes.FRAME_MS, { r: List<TurnRow> -> "${r.size}" }) { turnRows.of(session.items.toList(), session.busy, store.thoughts != ChatThoughts.Never) }
            .flatMap { row -> if (row is TurnRow.Fold && opened[row.key] == true) listOf(row) + listOfNotNull(row.plan) + row.items.map { TurnRow.One(it) } else listOf(row) }
            .asReversed()
    val arrivals = remember { Arrivals() }
    // What came while the chat wasn't open, until something is said to it.
    val news = remember { arrayOfNulls<Any>(1) }
    val saidBefore = remember { session.said }
    if (session.news && !session.loading && shown.isNotEmpty()) {
        news[0] = shown.firstOrNull { it is TurnRow.One && it.answer }?.let(::keyOf)
        session.news = false
    }
    arrivals.of(shown.map(::keyOf), session.loading)
    // Read while the chat was opening, it comes up rather than being there of a sudden.
    val read = remember { Animatable(if (session.loading && shown.isEmpty()) 0f else 1f) }
    LaunchedEffect(shown.isEmpty()) { if (shown.isNotEmpty()) read.animateTo(1f, tween(200)) }
    if (shown.isEmpty()) {
        if (session.loading) {
            Box(Modifier.fillMaxSize().padding(top = LocalRoom.current.top, bottom = LocalRoom.current.bottom), contentAlignment = Alignment.Center) { Later { BasicText(stringResource(R.string.chat_loading), style = Sans.copy(color = Faint)) } }
        } else {
            Welcome(store, session)
        }
        return
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val isWorking = session.busy && session.asks.isEmpty() && !namedAbove(session)
    val reading = rememberReading(list, if (isWorking) WORKING else keyOf(shown.first()))
    LaunchedEffect(session.said) {
        if (session.said == 0) return@LaunchedEffect
        reading.follows = true
        list.scrollToItem(0)
    }
    // More of it comes long before the top is reached: coming into a talk that moves, it costs it a frame.
    val nearTop by remember { derivedStateOf { list.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 12 } } }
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
    val working by rememberUpdatedState(isWorking)
    val window = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(finding?.at) {
        val at = finding?.at ?: return@LaunchedEffect

        fun row() = rows.indexOfFirst { it is TurnRow.One && it.item.key == at.key }
        rows.firstOrNull { row -> row is TurnRow.Fold && row.items.any { it.key == at.key } }?.let { opened[(it as TurnRow.Fold).key] = true }
        repeat(20) { if (row() < 0) withFrameNanos {} }
        val i = row()
        if (i < 0) return@LaunchedEffect
        reading.follows = false
        list.scrollToItem(i + if (working) 1 else 0)
        // Once it's drawn, and again if it has grown to show all of itself.
        repeat(2) {
            repeat(2) { withFrameNanos {} }
            repeat(30) { if (finding.y() == null) withFrameNanos {} }
            val y = finding.y()
            val box = window[0]
            if (y != null && box != null && box.isAttached) list.scrollBy(box.positionInWindow().y + list.layoutInfo.let { it.afterContentPadding + it.seen / 2f } - y)
        }
    }
    // Far in an answer that's longer than the screen is away from its end, too.
    val away by remember {
        // How high the newest is, as it still counts when it's gone out of sight: a short one after it isn't the end again.
        val newest = IntArray(1)
        derivedStateOf {
            val info = list.layoutInfo
            info.visibleItemsInfo.firstOrNull()?.let { if (it.index == 0) newest[0] = it.size }
            val at = list.firstVisibleItemIndex
            at > 1 || list.firstVisibleItemScrollOffset + (if (at == 1) newest[0] else 0) > info.seen / 2
        }
    }
    SideEffect { back.value = away }
    // An answer longer than the screen is read from its beginning, and it's the end that's shown when it comes.
    val tall by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            val answer = (rows.firstOrNull() as? TurnRow.One)?.answer == true
            if (!working && answer && first?.index == 0) (first.size - info.seen).coerceAtLeast(0) else 0
        }
    }
    val toStart: () -> Unit = {
        reading.follows = false
        scope.launch { list.scrollToItem(0, tall) }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned {
        window[0] = it
        reading.window = it
    }.graphicsLayer { alpha = read.value }) {
        // From the bottom, so it stays at the newest words while they come, and where the user scrolled to otherwise.
        Rows(list) {
            if (working) item(key = WORKING) { Working(session) }
            itemsIndexed(shown, key = { _, row -> keyOf(row) }) { i, row -> Placed(reading, keyOf(row), newest = i == 0, arrivals, mine = row is TurnRow.One && row.item is ChatItem.User, news = keyOf(row) == news[0] && session.said == saidBefore) {
                if (row is TurnRow.Fold) {
                    val open = opened[row.key] == true
                    WorkFold(row, open) {
                        if (!open) {
                            onWork(WorkOf(row.items, row.took, row.plan))
                        } else {
                            // Under its line, which stays.
                            reading.unfold(row.key, -(row.items.size + if (row.plan != null) 1 else 0))
                            opened[row.key] = false
                            scope.launch { reading.look() }
                        }
                    }
                    return@Placed
                }
                if (row is TurnRow.Plan) {
                    Checklist(row.lines, row.live && session.busy)
                    return@Placed
                }
                when (val item = (row as TurnRow.One).item) {
                    is ChatItem.User ->
                        Pulled({ quoteOf(item)?.let(session::reply) }) {
                            val from = ChatFrom.of(item.text)
                            if (from != null && item.quote == null) FromBubble(item, from.first, from.second) { onHold(item) } else UserBubble(item, session.who, { session.find = ChatFind(it.mark, it, item.key) }) { onHold(item) }
                        }
                    is ChatItem.Reply -> {
                        val made = made(store, session, row)
                        if (shownWords(item).isNotEmpty()) Pulled({ quoteOf(item)?.let(session::reply) }) { Reply(item, row.answer, live = i == 0 && session.busy, made, row.given + createdFor(made).filter { it !in row.seen } + fresh(store, session, item, live = i == 0 && session.busy), { onChanges(row.asked) }, session::reply, toStart.takeIf { i == 0 && tall > END_PX }) { onMore(item) } }
                    }
                    is ChatItem.Woke -> WokeLine(item, onTask)
                    is ChatItem.Tools -> if (item.ofAgents) AgentRun(session, item, onAgent) else WorkRun(item, live = i == 0 && session.busy && !session.retrying, showThoughts = store.thoughts) { onWork(WorkOf(listOf(item))) }
                    is ChatItem.Note -> {
                        val goesOn = item.canContinue && i == 0 && !session.busy
                        if (goesOn && forNet(store, session, item)) {
                            NetNote(store, session, item)
                            return@Placed
                        }
                        val later = if (goesOn && session.id != null && limited(item.until)) ChatLater(store.schedule.goOnOf(session.id) != null, { store.schedule.goOnAt(session, item.until) }, { session.id?.let(store.schedule::dropGoOn) }) else null
                        val others = if (goesOn && item.until > 0 && !session.busyElsewhere) store.othersThan(session.who) else emptyList()
                        Note(item, if (goesOn) session::goOn else null, later, others, onOther) { session.undoBack(item) }
                    }
                }
            } }
            if (session.hasEarlier) item(key = "earlier") { BasicText(stringResource(R.string.chat_loading_earlier), Modifier.fillMaxWidth().padding(vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, color = Faint, textAlign = TextAlign.Center)) }
        }
        Jump(away) {
            reading.follows = true
            scope.launch { list.scrollToItem(0) }
        }
    }
}

/** Where it's laid is read here: the talk above isn't made again as the keyboard comes. */
@Composable
private fun Rows(
    list: LazyListState,
    content: LazyListScope.() -> Unit,
) {
    val room = LocalRoom.current
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        reverseLayout = true,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = room.top + FADE, bottom = room.bottom + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        content = content,
    )
}

/** By as much as the foot is lower than the room kept for it. */
@Composable
private fun Modifier.lower(): Modifier {
    val room = LocalRoom.current.bottom
    val foot = LocalFoot.current
    return offset { IntOffset(0, (room.roundToPx() - foot.intValue).coerceAtLeast(0)) }
}

/** To the talk's end, over the field; it grows out of its own middle, and goes back into it. */
@Composable
private fun BoxScope.Jump(
    there: Boolean,
    onClick: () -> Unit,
) = AnimatedVisibility(
    there,
    // Room for its shadow, which would be cut.
    Modifier.align(Alignment.BottomCenter).padding(bottom = LocalRoom.current.bottom).lower(),
    enter = scaleIn(spring(0.7f, Spring.StiffnessMediumLow), 0.5f) + fadeIn(spring(stiffness = Spring.StiffnessMedium)),
    exit = scaleOut(spring(stiffness = Spring.StiffnessMedium), 0.5f) + fadeOut(spring(stiffness = Spring.StiffnessMedium)),
) {
    val about = stringResource(R.string.chat_to_end)
    Box(Modifier.padding(8.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(44.dp).raised(22.dp), contentAlignment = Alignment.Center) { Image(ChatIcons.Down, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Palette.foreground)) }
    }
}

/** What has just come to the talk, which is shown coming: what was there when it was opened, or was read in since, isn't. */
private class Arrivals {
    private val known = HashSet<Any>()
    private val fresh = HashSet<Any>()
    private var begun = false

    /** The newest first. */
    fun of(
        keys: List<Any>,
        loading: Boolean,
    ) {
        if (loading) return
        // An empty chat's first words come as all others do.
        val new = if (begun) keys.takeWhile { it !in known } else emptyList()
        known.addAll(if (begun) new else keys)
        begun = true
        if (new.size <= AT_ONCE) fresh.addAll(new)
    }

    /** Once. */
    fun take(key: Any) = fresh.remove(key)

    private companion object {
        /** More than that is another chat, or this one read anew. */
        const val AT_ONCE = 3
    }
}

/** Comes up from a little below, and out of nothing. */
@Composable
private fun Modifier.arrives(
    arrivals: Arrivals,
    key: Any,
    mine: Boolean,
): Modifier {
    val flight = LocalFlight.current
    // The user's own comes from the field instead.
    val fresh = remember { arrivals.take(key) }
    val way = remember { if (fresh && mine) flight?.bind(key) else null }
    if (way != null) return flies(way)
    val there = remember { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(Unit) { if (there.value < 1f) there.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, 0.002f)) }
    // Each by itself: half seen, it's drawn within its own place, which moves with it.
    return graphicsLayer { translationY = (1 - there.value) * 24.dp.toPx() }.graphicsLayer { alpha = there.value }
}

private const val WORKING = "working"

private fun keyOf(row: TurnRow): Any =
    when (row) {
        is TurnRow.One -> row.item.key
        is TurnRow.Fold -> row.key
        is TurnRow.Plan -> row.key
    }

@Composable
private fun Placed(
    reading: Reading,
    key: Any,
    newest: Boolean,
    arrivals: Arrivals,
    mine: Boolean,
    news: Boolean,
    content: @Composable () -> Unit,
) = Box(Modifier.arrives(arrivals, key, mine)) {
    Steady(reading, key, newest) {
        CompositionLocalProvider(LocalReading provides reading, LocalRow provides key) {
            if (news) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    NewsLine()
                    content()
                }
            } else {
                content()
            }
        }
    }
}

/** As near the end as none but the eye can tell, and by how much an answer has to be too long to fit. */
private const val END_PX = 100

/** Until that time, and it changes when it comes. */
@Composable
private fun limited(until: Long): Boolean {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) {
        while (now < until) {
            delay((until - now).coerceIn(1_000, 60_000))
            now = System.currentTimeMillis()
        }
    }
    return now < until
}

private const val KNOWS = 6

/** Files made for the user and named in an answer still being written: what else was made is known once it's whole. */
@Composable
private fun fresh(
    store: ChatStore,
    session: ChatSession,
    item: ChatItem.Reply,
    live: Boolean,
): List<String> {
    // They stay as it ends, until the rest is known.
    val files by produceState(emptyList<String>(), item.key, live, if (live) item.text.length / SOME else 0) {
        if (live) value = withContext(Dispatchers.IO) { toldIn(item.text).filter { path -> store.file(path)?.let { it.isFile && it.lastModified() >= session.startedAt } == true } }
    }
    return files
}

private const val SOME = 40

@Composable
private fun Welcome(
    store: ChatStore,
    session: ChatSession,
) {
    val room = LocalRoom.current
    // The screen's height, which what's in it takes at least; measured with it, so it's never the one before.
    var high by remember { mutableIntStateOf(0) }
    Column(
        Modifier
            .fillMaxSize()
            .layout { it, limits ->
                high = limits.maxHeight
                it.measure(limits).let { drawn -> layout(drawn.width, drawn.height) { drawn.place(0, 0) } }
            }.verticalScroll(rememberScrollState())
            .layout { it, limits -> it.measure(limits.copy(minHeight = high)).let { drawn -> layout(drawn.width, drawn.height) { drawn.place(0, 0) } } }
            .padding(start = 20.dp, end = 20.dp, top = room.top + FADE, bottom = room.bottom + FADE),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // In the middle of what the choices leave, which are at hand by the field.
        Spacer(Modifier)
        Greeting(store, session)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { Beginnings(store, session) }
    }
}

/** The launcher's own owl, in lines: the eyes and the beak are what's cut out of it. */
@Composable
private fun Owl(color: Color) {
    val eyes = Palette.background
    Box(
        Modifier.size(60.dp).drawBehind {
            val s = size.width

            fun at(
                x: Float,
                y: Float,
            ) = Offset(x * s, y * s)
            val head =
                Path().apply {
                    moveTo(0.12f * s, 0.06f * s)
                    quadraticTo(0.3f * s, 0.2f * s, 0.5f * s, 0.2f * s)
                    quadraticTo(0.7f * s, 0.2f * s, 0.88f * s, 0.06f * s)
                    quadraticTo(0.98f * s, 0.3f * s, 0.96f * s, 0.54f * s)
                    cubicTo(0.94f * s, 0.82f * s, 0.74f * s, 0.96f * s, 0.5f * s, 0.96f * s)
                    cubicTo(0.26f * s, 0.96f * s, 0.06f * s, 0.82f * s, 0.04f * s, 0.54f * s)
                    quadraticTo(0.02f * s, 0.3f * s, 0.12f * s, 0.06f * s)
                    close()
                }
            drawPath(head, color)
            for (x in listOf(0.31f, 0.69f)) {
                drawCircle(eyes, 0.165f * s, at(x, 0.5f))
                drawCircle(color, 0.075f * s, at(x, 0.5f))
            }
            val beak =
                Path().apply {
                    moveTo(0.43f * s, 0.63f * s)
                    lineTo(0.57f * s, 0.63f * s)
                    lineTo(0.5f * s, 0.77f * s)
                    close()
                }
            drawPath(beak, eyes)
        },
    )
}

@Composable
private fun Greeting(
    store: ChatStore,
    session: ChatSession,
) {
    val topic = session.topic
    // Installed just now, too.
    LaunchedEffect(store.there) { store.withWhoIsThere(session) }
    // Null until it's known, so the words don't change before one's eyes.
    val name by produceState<String?>(null, store) { value = withContext(Dispatchers.IO) { store.claudeHas.firstName() }.orEmpty() }
    val words = if (topic?.title != null) stringResource(topic.title, topic.name) else name?.let { if (it.isEmpty()) stringResource(R.string.chat_hello) else stringResource(R.string.chat_hello_name, it) } ?: return
    val there = remember { Animatable(0f) }
    LaunchedEffect(Unit) { there.animateTo(1f, spring(0.8f, Spring.StiffnessMediumLow)) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp).graphicsLayer {
            alpha = there.value.coerceIn(0f, 1f)
            scaleX = 0.9f + 0.1f * there.value
            scaleY = scaleX
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Owl(Palette.accent)
        BasicText(words, Modifier.semantics { heading() }, style = Serif.copy(fontSize = 28.sp, lineHeight = 36.sp, textAlign = TextAlign.Center))
        topic?.note?.takeIf { topic.title != null }?.let { BasicText(stringResource(it), style = Sans.copy(color = Faint, textAlign = TextAlign.Center)) }
    }
}

/** What to choose before the first words, and what they could be. */
@Composable
private fun ColumnScope.Beginnings(
    store: ChatStore,
    session: ChatSession,
) {
    // On a new phone Linux comes first, and whoever was picked with it.
    val linux = LocalLinux.current
    if (store.there.isEmpty() && (linux is LinuxState.Installing || linux is LinuxState.Failed)) {
        Coming(linux, LocalInstall.current)
        return
    }
    // Nothing can be said before that.
    if (!store.hasClaude && session.who == ChatWho.Claude) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(stringResource(R.string.chat_no_claude), style = Sans)
            Pill(stringResource(R.string.chat_install), filled = true, onClick = LocalInstall.current)
        }
        if (store.there.isEmpty()) return
    }
    if (store.hasClaude && !store.signed && session.who == ChatWho.Claude) {
        val login = LocalLogin.current
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(stringResource(R.string.chat_sign_in), style = Sans)
            Pill(stringResource(R.string.chat_login), filled = true) { login(ChatWho.Claude) }
        }
    }
    // It has its own title and words over this.
    if (session.topic?.title != null) return
    // For whoever is new to it.
    // Fork: they're of this phone, not of another computer.
    for (idea in if (store.saved.size > KNOWS || store.devices.of(session.cwd) != null) emptyList() else listOf(R.string.chat_idea_phone, R.string.chat_idea_widget, R.string.chat_idea_files)) {
        val text = stringResource(idea)
        BasicText(
            text,
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .border(1.dp, Palette.foreground.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                .clickable(role = Role.Button) {
                    session.draft.edit {
                        replace(0, length, text)
                        placeCursorAtEnd()
                    }
                }.padding(horizontal = 18.dp, vertical = 14.dp),
            style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp),
        )
    }
    if (session.id == null) {
        if ((store.there + session.who).distinct().size > 1) {
            BasicText(stringResource(R.string.chat_who), Modifier.padding(top = 4.dp), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            Whos(store, session, session.who, onChoose = session::chooseWho)
        }
        Privacy(store, session.model, session.who)
        // Fork: on this phone, or on another computer of the user's (ChatDevices).
        // One not reached yet is there too: choosing it reaches it (ChatDevices.learn).
        val devices = store.devices.all
        val device = store.devices.of(session.cwd)
        if (devices.isNotEmpty() && session.who == ChatWho.Claude) {
            var learning by remember { mutableStateOf<String?>(null) }
            var away by remember { mutableStateOf<ChatDevice?>(null) }
            BasicText(stringResource(R.string.chat_where), Modifier.padding(top = 4.dp), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.chat_this_phone), device == null && learning == null) { if (device != null) session.cwd = store.home() }
                for (d in devices) {
                    Chip(if (learning == d.ssh) d.name + "…" else d.name, device?.ssh == d.ssh || learning == d.ssh) {
                        when {
                            device?.ssh == d.ssh || learning != null -> Unit
                            d.home.isNotEmpty() -> session.cwd = d.folders.firstOrNull() ?: d.home
                            else -> {
                                learning = d.ssh
                                away = null
                                store.devices.learn(d) { got ->
                                    learning = null
                                    if (got != null && session.id == null) session.cwd = got.folders.firstOrNull() ?: got.home else away = d
                                }
                            }
                        }
                    }
                }
            }
            away?.let { d ->
                BasicText(stringResource(if (d.vpn.isNotEmpty()) R.string.chat_device_unreached_vpn else R.string.chat_device_unreached, d.name), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
            }
        }
        BasicText(stringResource(R.string.chat_folder), Modifier.padding(top = 4.dp), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val folders = if (device == null) store.folders else (device.folders + device.home).distinct()
            // Fork: by the name the user gave it in the list, if any.
            for (folder in folders.take(8)) Chip(store.view.names[folder] ?: if (folder == "/root" || folder == device?.home) stringResource(R.string.chat_home) else if (device != null) folder.replaceFirst(device.home, "~") else folderName(folder), session.cwd == folder) { session.cwd = folder }
        }
    }
}

@Composable
internal fun doing(session: ChatSession): String {
    val last = session.items.lastOrNull() as? ChatItem.Tools
    val act = last?.steps?.lastOrNull()?.act
    return when {
        session.stopping -> stringResource(R.string.chat_stopping)
        session.asks.isNotEmpty() -> stringResource(R.string.chat_waits)
        session.retrying -> stringResource(session.retry ?: R.string.chat_retrying)
        session.doing == ChatDoing.Tool && last != null && last.ofAgents && last.steps.size > 1 -> agentsDone(session, last)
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
    // As in Claude Duet: a drop at first, which widens to say what it does. Only as the work begins: between its steps it's just there.
    val told = remember { MutableTransitionState(System.currentTimeMillis() - session.startedAt > 1500) }
    told.targetState = true
    Row(
        Modifier.heightIn(min = 36.dp).border(1.dp, Palette.foreground.copy(alpha = 0.12f), CircleShape).padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint)
        Dots(if (session.retrying) Tone.waiting else Palette.accent)
        AnimatedVisibility(told, enter = expandHorizontally(tween(320, delayMillis = 180), Alignment.Start) + fadeIn(tween(260, delayMillis = 300))) {
            Row(Modifier.padding(start = 8.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (words) BasicText(doing(session), Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(lasts(session.startedAt), style = style.copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Whether a step's card is the last thing shown and says all there is to say. */
private fun namedAbove(session: ChatSession) =
    (session.items.lastOrNull() as? ChatItem.Tools)?.let { last -> !last.ofAgents || last.steps.any { it.result == null && session.atWork(it) } } == true && !session.stopping && !session.retrying && session.doing != ChatDoing.Compacting

/** What this chat is: how full it is, what it changed and where. How Claude works in it is under the field, and only there. What's done with it is in [ChatMenu]. */
@Composable
internal fun Details(
    session: ChatSession,
    onContext: () -> Unit,
    onChanges: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(session.title.ifEmpty { stringResource(R.string.chat_new) }, onDismiss) {
    val openFolder = LocalOpenFolder.current
    val full = session.context100
    Action(stringResource(R.string.chat_context), icon = ChatIcons.Compress, about = if (full < 0) wordsOf(session.who, R.string.chat_context_unknown) else contextValue(session), onClick = onContext)
    Action(stringResource(R.string.chat_changes), icon = ChatIcons.Changes, about = wordsOf(session.who, R.string.chat_changes_about), onClick = onChanges)
    Action(stringResource(R.string.chat_folder), icon = ChatIcons.Folder, about = folderName(session.cwd)) { openFolder(session.cwd) }
}

/** What can be done with this chat, and nothing that holds for all of them: that's in the settings, from the list. */
@Composable
internal fun ChatMenu(
    store: ChatStore,
    session: ChatSession,
    onBehind: () -> Unit,
    onDismiss: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val chat = store.saved.firstOrNull { it.id == session.id } ?: return
    if (renaming) return Rename(store, chat, onDismiss)
    if (deleting) return Delete(store, chat, onDismiss)
    DropMenu(stringResource(R.string.chat_menu), onDismiss) {
        val ended = ended(session.items)
        if (session.tasks.isNotEmpty() || ended.isNotEmpty() || session.hasEarlier) {
            val count = listOfNotNull(session.tasks.size.takeIf { it > 0 }?.let { stringResource(R.string.chat_behind_count_runs, it) }, ended.size.takeIf { it > 0 && !session.hasEarlier }?.let { stringResource(R.string.chat_behind_count_over, it) })
            Action(stringResource(R.string.chat_behind_all), icon = ChatIcons.Clock, about = count.joinToString(" · ").ifEmpty { null }, onClick = onBehind)
        }
        val pinned = chat.id in store.pins
        Action(stringResource(if (pinned) R.string.chat_unpin else R.string.chat_pin), icon = ChatIcons.Pin) {
            store.pin(chat.id, !pinned)
            onDismiss()
        }
        Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit) { renaming = true }
        Action(stringResource(R.string.chat_delete), Palette.red, ChatIcons.Delete) { deleting = true }
    }
}

@Composable
internal fun Action(
    text: String,
    color: Color = Color.Unspecified,
    icon: ImageVector? = null,
    about: String? = null,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(18.dp),
) {
    if (icon != null) Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(if (color == Color.Unspecified) Faint else color))
    Column(Modifier.weight(1f, fill = false)) {
        BasicText(text, style = if (color == Color.Unspecified) Sans else Sans.copy(color = color))
        if (about != null) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
    }
}

@Composable
internal fun Rename(
    store: ChatStore,
    chat: SavedChat,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_rename), onDismiss) {
    val name = rememberTextFieldState(chat.title)
    Field(name, stringResource(R.string.chat_name_hint), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp), lines = 1)
    Pills(Modifier.padding(top = 14.dp)) {
        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
        Pill(stringResource(R.string.chat_save), filled = true, enabled = name.text.isNotBlank()) {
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
    BasicText(chat.title + "\n" + stringResource(R.string.chat_delete_about), Modifier.padding(horizontal = 14.dp), style = Sans.copy(color = Faint))
    Pills(Modifier.padding(top = 18.dp)) {
        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
        Pill(stringResource(R.string.chat_delete), filled = true, color = Tone.bad) {
            onDismiss()
            store.delete(chat)
        }
    }
}
