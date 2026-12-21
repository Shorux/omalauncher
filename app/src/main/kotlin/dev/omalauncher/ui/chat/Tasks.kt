package dev.omalauncher.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatJob
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.soon
import dev.omalauncher.linux.Proot
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.rememberAskPermission
import dev.omalauncher.voice.Speech
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Fork: what's to be done, after Claude Duet's screen of tasks: what's at work, what waits for the user, what Claude would
 * do next, what's done; and a field that begins a new one ([dev.omalauncher.chat.ChatTasks]).
 */
@Composable
internal fun TasksScreen(
    store: ChatStore,
    modifier: Modifier = Modifier,
    /** What lies over the screen's edges: the system's bars, and the caller's own heading and tabs. */
    covered: WindowInsets = WindowInsets.statusBars.union(WindowInsets.navigationBars),
    /** What it lies on. */
    ground: Color = Palette.background,
    /** A task of the schedule. */
    onPlan: (ChatPlan) -> Unit,
    /** A sheet is over the screen: what the caller has over it is to go meanwhile. */
    onSheet: (Boolean) -> Unit = {},
    /** Shows its chat. */
    onOpen: (ChatJob) -> Unit = { store.tasks.open(it) },
) {
    val tasks = store.tasks
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(store) {
        while (true) {
            if (store.shown) store.refresh { tasks.look() }
            now = System.currentTimeMillis()
            delay(5000)
        }
    }
    val all by remember(store) { derivedStateOf { tasks.jobs(now) } }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val search = rememberTextFieldState()
    var searching by rememberSaveable { mutableStateOf(false) }
    var held by remember { mutableStateOf<ChatJob?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val sheet = choosing || held != null
    LaunchedEffect(sheet) { onSheet(sheet) }
    DisposableEffect(Unit) { onDispose { onSheet(false) } }
    val focus = LocalFocusManager.current
    val endSearch = {
        search.clearText()
        searching = false
        focus.clearFocus()
    }
    BackHandler(searching) { endSearch() }

    val folders = all.map { it.cwd }.filter { it.isNotEmpty() }.distinct()
    // The last task of the chosen one may be gone.
    val folder = tasks.folder?.takeIf { it in folders }
    val names = folderNames(folders)
    val home = stringResource(R.string.chat_home)
    val loose = stringResource(R.string.chat_no_folder)
    val nameOf = { p: String -> store.view.names[p] ?: if (p == Proot.GUEST_HOME || store.devices.of(p)?.home == p) home else if (p.endsWith("/Claude/scratch-workspaces")) loose else names[p] ?: p.substringAfterLast('/') }
    val word = search.text.toString().trim()
    val jobs = all.filter { (folder == null || it.cwd == folder) && (word.isEmpty() || it.title.contains(word, ignoreCase = true) || it.about.contains(word, ignoreCase = true)) }
    val parts = jobs.groupBy { it.part }
    val open: (ChatJob) -> Unit = { job -> if (job.chat == null && job.session == null) job.plan?.let(onPlan) else onOpen(job) }

    val title = stringResource(R.string.chat_tasks_title)
    val edges = covered.asPaddingValues()
    val under = covered.union(WindowInsets.ime)
    val density = LocalDensity.current
    var foot by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize().background(ground).semantics { paneTitle = title }) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = edges.calculateTopPadding() + 4.dp, bottom = 16.dp + if (foot > 0) with(density) { foot.toDp() } else 80.dp),
        ) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (searching) {
                        val place = remember { FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { place.requestFocus() } }
                        Field(search, stringResource(R.string.chat_tasks_search), Modifier.weight(1f).padding(start = 12.dp).focusRequester(place), lines = 1)
                        RoundButton(Mark.Close, stringResource(R.string.chat_search_clear), Faint, glyph = 14, onClick = endSearch)
                    } else {
                        val name = folder?.let(nameOf) ?: stringResource(R.string.chat_tasks_all_projects)
                        val more = folders.size > 1
                        Box(Modifier.weight(1f)) {
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = more, role = Role.DropdownList) { choosing = true }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                // With no tasks there's nothing to choose of.
                                if (all.isNotEmpty()) BasicText(name, Modifier.weight(1f, fill = false), style = Sans.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (more) Glyph(Mark.Down, Palette.foreground, 14)
                            }
                        }
                        if (all.isNotEmpty()) RoundButton(Mark.Search, stringResource(R.string.chat_tasks_search), Palette.foreground, glyph = 18) { searching = true }
                    }
                }
            }
            for (part in ChatJob.Part.entries) {
                val of = parts[part] ?: continue
                // What's looked for isn't hidden.
                val shown = part !in tasks.folded || word.isNotEmpty()
                item(key = part.name) { PartHead(part, of.size, shown, Modifier.moves(this)) { tasks.folded = if (shown) tasks.folded + part else tasks.folded - part } }
                if (shown) items(of, key = { it.key }) { job -> Job(job, now, Modifier.moves(this), { held = job }, { open(job) }) { tasks.start(job) } }
            }
            if (jobs.isEmpty() && store.listed) {
                item(key = "none") {
                    Box(Modifier.moves(this).padding(top = 20.dp)) {
                        if (all.isEmpty()) EmptyNote(stringResource(R.string.chat_tasks_none), stringResource(R.string.chat_tasks_none_about)) else EmptyNote(stringResource(R.string.chat_tasks_not_found), null)
                    }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { foot = it.height }
                // Rows are seen beside it, and go away behind it: under it are the tabs.
                .drawBehind {
                    // All gone at its middle: below that it's narrower, and they'd be seen by its corners.
                    goesUnder(ground, (size.height - under.getBottom(this) - FOOT.toPx() - 28.dp.toPx()).coerceAtLeast(0f))
                }.windowInsetsPadding(under.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
        ) {
            // One field at a time: what's typed is to be plain to go to the search.
            androidx.compose.animation.AnimatedVisibility(!searching, enter = fadeIn(), exit = fadeOut()) {
                NewTask(store, folder?.let(nameOf)) { words ->
                    tasks.add(words, folder)
                    tasks.folded -= ChatJob.Part.Working
                    // Where it's seen to begin.
                    scope.launch { list.animateScrollToItem(0) }
                }
            }
        }
        if (sheet) {
            OverBar {
                if (choosing) {
                    Sheet(stringResource(R.string.chat_tasks_project), { choosing = false }) {
                        val choose = { f: String? ->
                            tasks.folder = f
                            choosing = false
                        }
                        Choice(stringResource(R.string.chat_tasks_all_projects), null, folder == null, one = true) { choose(null) }
                        for (f in folders.sortedBy { nameOf(it).lowercase() }) Choice(nameOf(f), store.devices.of(f)?.name, folder == f, one = true) { choose(f) }
                    }
                }
                held?.let { job ->
                    Sheet(job.title, { held = null }) {
                        if (job.chat != null || job.session != null) {
                            Action(stringResource(R.string.chat_notify_open), icon = ChatIcons.Chat) {
                                held = null
                                onOpen(job)
                            }
                        }
                        job.words?.let {
                            Action(stringResource(R.string.chat_tasks_start), icon = ChatIcons.Play, about = it) {
                                held = null
                                tasks.start(job)
                            }
                        }
                        job.plan?.let {
                            Action(stringResource(R.string.chat_tasks_open_plan), icon = ChatIcons.Clock) {
                                held = null
                                onPlan(it)
                            }
                        }
                        if (job.settles) {
                            Action(stringResource(R.string.chat_tasks_settle), icon = ChatIcons.Done) {
                                held = null
                                tasks.settle(job)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Rows come, go and make room as things on springs do; with the phone's "remove animations" Compose does it at once. */
private fun Modifier.moves(of: LazyItemScope) =
    with(of) {
        this@moves.animateItem(
            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
            placementSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
            fadeOutSpec = spring(stiffness = Spring.StiffnessMediumLow),
        )
    }

@Composable
private fun PartHead(
    part: ChatJob.Part,
    count: Int,
    open: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val name =
        stringResource(
            when (part) {
                ChatJob.Part.Working -> R.string.chat_tasks_working
                ChatJob.Part.Waiting -> R.string.chat_tasks_waiting
                ChatJob.Part.Offered -> R.string.chat_tasks_offered
                ChatJob.Part.Done -> R.string.chat_tasks_done
            },
        )
    val state = stringResource(if (open) R.string.chat_tasks_unfolded else R.string.chat_tasks_folded)
    val turn by animateFloatAsState(if (open) 0f else -90f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
    Row(
        modifier
            .padding(top = 14.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                heading()
                stateDescription = state
            }.heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(stringResource(R.string.chat_tasks_part, name, count), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint))
        Box(Modifier.graphicsLayer { rotationZ = turn }) { Glyph(Mark.Down, Faint, 12) }
    }
}

@Composable
private fun Job(
    job: ChatJob,
    now: Long,
    modifier: Modifier,
    onMenu: () -> Unit,
    onOpen: () -> Unit,
    onStart: () -> Unit,
) {
    val news = stringResource(R.string.chat_unread)
    val large = largeText
    val seed = rememberSeed(job.chat ?: job.session ?: job.key, 20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .then(seed.modifier)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = {
                seed.press()
                onOpen()
            }, onLongClick = onMenu, onLongClickLabel = stringResource(R.string.chat_more))
            .semantics { if (job.unread) stateDescription = news }
            .heightIn(min = 64.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = if (large) Alignment.Top else Alignment.CenterVertically) {
            val status = statusOf(job)
            Box(Modifier.align(Alignment.Top).padding(top = 2.dp).size(20.dp), contentAlignment = Alignment.Center) { JobMark(job, status?.second ?: Faint) }
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val style = Sans.copy(fontWeight = FontWeight.SemiBold)
                    val title = job.title.ifEmpty { stringResource(R.string.chat_new) }
                    // "Start" says these words, so they're there to read.
                    if (job.words != null) BasicText(title, Modifier.weight(1f), style = style, maxLines = if (large) 4 else 2, overflow = TextOverflow.Ellipsis) else OneLine(buildAnnotatedString { append(title) }, Modifier.weight(1f), style)
                    if (job.words == null) {
                        if (job.unread) Box(Modifier.padding(start = 10.dp)) { Spot(status?.second ?: Tone.good) }
                        ago(job, now)?.let { BasicText(it, Modifier.padding(start = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1, softWrap = false) }
                    }
                }
                val line =
                    buildAnnotatedString {
                        status?.let { (words, color) -> withStyle(SpanStyle(color = color)) { append(words) } }
                        val about = listOfNotNull(job.device?.takeIf { job.what != ChatJob.What.There }, job.about.ifEmpty { null }).joinToString(" · ")
                        if (status != null && about.isNotEmpty()) append(" · ")
                        append(about)
                    }
                if (line.isNotEmpty()) OneLine(line, Modifier.fillMaxWidth(), Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
                if (job.words != null && large) StartButton(job.words, onStart)
            }
            if (job.words != null && !large) Box(Modifier.padding(start = 12.dp)) { StartButton(job.words, onStart) }
        }
    }
}

@Composable
private fun StartButton(
    words: String,
    onClick: () -> Unit,
) {
    val about = stringResource(R.string.chat_tasks_start_about, words)
    // Lower than a finger to the eye, and not to the touch.
    Box(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.clip(CircleShape).border(1.dp, Palette.foreground.copy(alpha = 0.24f), CircleShape).heightIn(min = 36.dp).padding(horizontal = 18.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            BasicText(stringResource(R.string.chat_tasks_start), Modifier.clearAndSetSemantics {}, style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

/** What it's at, in words and their color; null where there's nothing to it. */
@Composable
private fun statusOf(job: ChatJob): Pair<String, Color>? =
    when (job.what) {
        ChatJob.What.Working -> (job.session?.let { doing(it) } ?: stringResource(R.string.chat_working)) to Tone.working
        ChatJob.What.Beginning -> stringResource(R.string.chat_tasks_beginning) to Tone.working
        ChatJob.What.Elsewhere -> stringResource(R.string.chat_elsewhere) to Tone.working
        ChatJob.What.There -> stringResource(R.string.chat_there_working, job.device.orEmpty()) to Tone.working
        ChatJob.What.Behind -> job.session?.tasks?.toList().orEmpty().let { if (it.size == 1) behindFor(it[0]) else stringResource(R.string.chat_background, it.size) } to Tone.working
        ChatJob.What.Net -> stringResource(if (job.session?.held.isNullOrEmpty()) R.string.chat_net_planned else R.string.chat_net_sends) to Tone.waiting
        ChatJob.What.Question -> stringResource(R.string.chat_tasks_answer) to Tone.waiting
        ChatJob.What.Permission -> stringResource(R.string.chat_tasks_permission) to Tone.waiting
        ChatJob.What.Plan -> stringResource(R.string.chat_tasks_plan) to Tone.waiting
        ChatJob.What.Limit -> stringResource(R.string.chat_tasks_limit) to Tone.waiting
        ChatJob.What.Cut -> stringResource(R.string.chat_tasks_cut) to Tone.bad
        ChatJob.What.Failed, ChatJob.What.RunFailed -> stringResource(R.string.chat_tasks_failed) to Tone.bad
        ChatJob.What.RunMissed -> stringResource(R.string.chat_tasks_missed) to Tone.waiting
        ChatJob.What.Ready -> stringResource(R.string.chat_tasks_ready) to Tone.good
        ChatJob.What.Soon -> stringResource(R.string.chat_tasks_soon, soon(LocalContext.current, job.at)) to Palette.foreground
        ChatJob.What.Suggested, ChatJob.What.Done -> null
    }

/** How long ago, in as little room as there is; for what's at work, for how long. */
@Composable
private fun ago(
    job: ChatJob,
    now: Long,
): String? {
    if (job.what == ChatJob.What.Working && job.at > 0) return lasts(job.at)
    if (job.what == ChatJob.What.Soon || job.what == ChatJob.What.Beginning) return null
    val minutes = ((now - job.at) / 60_000).coerceAtLeast(0).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.chat_tasks_now)
        minutes < 60 -> stringResource(R.string.chat_minutes, minutes)
        minutes < 24 * 60 -> stringResource(R.string.chat_tasks_hours, minutes / 60)
        else -> stringResource(R.string.chat_tasks_days, minutes / (24 * 60))
    }
}

/** A ring that isn't closed for what isn't finished, going round while Claude is at it; the status beside it says it in words. */
@Composable
private fun JobMark(
    job: ChatJob,
    color: Color,
) {
    when (job.what) {
        ChatJob.What.Suggested -> Sign(ChatIcons.Bulb)
        ChatJob.What.Soon -> Sign(ChatIcons.Clock)
        ChatJob.What.Done -> Sign(ChatIcons.Done)
        ChatJob.What.Working, ChatJob.What.Beginning, ChatJob.What.Elsewhere, ChatJob.What.There -> {
            val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)))
            Ring(color, 250f) { turn }
        }
        else -> Ring(color, 310f) { 0f }
    }
}

@Composable
private fun Sign(icon: ImageVector) = Image(icon, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Faint))

@Composable
private fun Ring(
    color: Color,
    sweep: Float,
    turn: () -> Float,
) = Box(
    Modifier.size(18.dp).drawBehind {
        val line = 2.dp.toPx()
        drawArc(color, turn() - 70f, sweep, useCenter = false, topLeft = Offset(line / 2, line / 2), size = Size(size.width - line, size.height - line), style = Stroke(line, cap = StrokeCap.Round))
    },
)

/** The field at the bottom: what's written or said there begins a new chat. */
@Composable
private fun NewTask(
    store: ChatStore,
    /** The project it will be in. */
    project: String?,
    onAdd: (String) -> Unit,
) {
    val context = LocalContext.current
    val tasks = store.tasks
    val draft = tasks.draft
    val speech = remember { Speech(context) }
    val focus = LocalFocusManager.current
    LaunchedEffect(draft) {
        snapshotFlow { draft.text.toString() }.drop(1).collectLatest {
            speech.error = null
            delay(800)
            tasks.keepDraft()
        }
    }
    DisposableEffect(speech) {
        onDispose {
            if (speech.listening) draft.put(spoken(draft, true, speech.text))
            speech.cancel()
            tasks.keepDraft()
        }
    }
    val hear = {
        store.reader.stop()
        // Pauses to think are part of it.
        speech.start(hold = true, quietStop = store.pause * 1000L, waitStop = 8000) { draft.put(spoken(draft, true, it)) }
    }
    val askMic = rememberAskPermission(android.Manifest.permission.RECORD_AUDIO) { if (it) hear() }
    val send = {
        val words = draft.text.toString().trim()
        draft.clearText()
        tasks.keepDraft()
        focus.clearFocus()
        onAdd(words)
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = FOOT), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        speech.error?.let { BasicText(it.replaceFirstChar(Char::uppercase), Modifier.raised().semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 10.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Tone.bad)) }
        Row(Modifier.fillMaxWidth().raised(28.dp).heightIn(min = 56.dp).padding(4.dp), verticalAlignment = Alignment.Bottom) {
            val hint = if (project == null) stringResource(R.string.chat_tasks_add) else stringResource(R.string.chat_tasks_add_in, project)
            Box(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                val around = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
                // It stays while one speaks, though not seen, and the keyboard with it.
                Field(draft, if (speech.listening) "" else hint, Modifier.alpha(if (speech.listening) 0f else 1f).then(around))
                if (speech.listening) Heard(spoken(draft, true, speech.text), stringResource(R.string.chat_listening), false, around) { speech.stop() }
            }
            if (speech.listening) RoundButton(Mark.Close, stringResource(R.string.chat_cancel), Palette.foreground, glyph = 14) { speech.cancel() }
            val shown = if (speech.listening) Mark.Check else if (draft.text.isNotBlank() || !speech.available) Mark.Send else Mark.Mic
            AnimatedContent(
                shown,
                transitionSpec = { (fadeIn(spring(stiffness = Spring.StiffnessMedium)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), 0.7f)) togetherWith (fadeOut(spring(stiffness = Spring.StiffnessHigh)) + scaleOut(targetScale = 0.7f)) },
            ) { mark ->
                when (mark) {
                    Mark.Check -> RoundButton(mark, stringResource(R.string.chat_dictate_done), Palette.background, background = Palette.foreground, glyph = 18) { speech.stop() }
                    Mark.Mic ->
                        RoundButton(mark, stringResource(R.string.chat_tasks_dictate), Palette.background, background = Palette.foreground, glyph = 18) {
                            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) hear() else askMic()
                        }
                    else -> {
                        val ready = draft.text.isNotBlank()
                        RoundButton(mark, stringResource(R.string.chat_tasks_send), if (ready) Palette.background else Faint, background = if (ready) Palette.accent else Container, enabled = ready, glyph = 18, onClick = send)
                    }
                }
            }
        }
    }
}
