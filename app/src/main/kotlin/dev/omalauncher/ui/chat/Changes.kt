package dev.omalauncher.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.omalauncher.chat.ChatQuote
import androidx.compose.foundation.layout.heightIn
import dev.omalauncher.chat.ChatUndone
import dev.omalauncher.chat.ChatBack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatGit
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.FileChange
import dev.omalauncher.chat.changes
import dev.omalauncher.chat.turns
import dev.omalauncher.theme.Palette

@Composable
internal fun counts(
    added: Int,
    removed: Int,
) = buildAnnotatedString {
    if (added > 0) withStyle(SpanStyle(color = Tone.good)) { append("+$added") }
    if (added > 0 && removed > 0) append(" ")
    if (removed > 0) withStyle(SpanStyle(color = Tone.bad)) { append("−$removed") }
}

/** Under an answer: the files that changed on the way to it. A remark, not a button: it's smaller than where it can be touched. */
@Composable
internal fun Changed(
    changes: List<FileChange>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp)
    Box(modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(Container).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OneLine(AnnotatedString(pluralStringResource(R.plurals.chat_files_changed, changes.size, changes.size)), Modifier.weight(1f, fill = false), style.copy(color = Faint))
            BasicText(counts(changes.sumOf { it.added }, changes.sumOf { it.removed }), style = style, maxLines = 1, softWrap = false)
        }
    }
}

/** Under a turn's answer, as far as it's known. */
@Composable
internal fun made(
    store: ChatStore,
    session: ChatSession,
    row: TurnRow.One,
): List<FileChange> {
    if (row.asked.isEmpty()) return row.changes
    LaunchedEffect(row.asked, store.undo.looks) { session.lookAtMade(row.asked) }
    return session.made[row.asked] ?: row.changes
}

/** What's known of a list of changes besides them: what of it could go back, and what did. */
private class Backs(
    val messages: Set<String>,
) {
    /** Null until it's known. */
    var could by mutableStateOf<Map<String, ChatUndone>?>(null)

    /** Whether all that was done to files is known. */
    var whole by mutableStateOf(true)
    val taken = mutableStateMapOf<String, String>()
}

/** Files changed for the message [asked], or in all of the chat, with what git says of its folder. */
@Composable
internal fun Changes(
    store: ChatStore,
    session: ChatSession,
    asked: String?,
    onDismiss: () -> Unit,
) {
    var state by remember { mutableStateOf<ChatGit?>(null) }
    var all by remember { mutableStateOf<List<FileChange>?>(null) }

    /** Of a long chat's beginning it isn't known yet. */
    var whole by remember { mutableStateOf(true) }
    var backs by remember { mutableStateOf(Backs(setOfNotNull(asked?.ifEmpty { null }))) }
    LaunchedEffect(Unit) {
        if (asked != null) return@LaunchedEffect
        store.git(session.cwd) { state = it }
        session.allMade { list, of, last ->
            all = list
            whole = last
            // Back is to before all of the chat.
            if (last) backs = Backs(of)
        }
    }
    LaunchedEffect(backs, session.busy) {
        if (backs.messages.isNotEmpty() && !session.busy) {
            store.undo.since(backs.messages, store.elsewhere.isNotEmpty()) { found, known ->
                backs.could = found.associateBy { it.path }
                backs.whole = known
            }
        }
    }
    val changes = if (asked == null) all else session.made[asked] ?: remember { changes(turns(session.items.toList()).firstOrNull { (it.first() as? ChatItem.User)?.uuid.orEmpty() == asked }.orEmpty()) }
    // The only one is what's come for.
    val only = remember { if (asked != null) changes?.singleOrNull() else null }
    if (only != null) return Reader(store, session, listOf(only), 0, backs, onDismiss)
    val groups = remember(changes) { groups(changes.orEmpty()) }
    val inOrder = remember(groups) { groups.flatMap { it.files } }
    // More is coming, and the sheet is to stay as it is then.
    val many = inOrder.size > FEW || !whole
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    var reading by remember { mutableStateOf<String?>(null) }
    val row: @Composable (FileChange, String?) -> Unit = { change, under -> ChangeRow(change, under, backs.taken.containsKey(change.path)) { reading = change.path } }
    Sheet(stringResource(R.string.chat_changes), onDismiss, tall = many) {
        if (!many) {
            state?.let { Git(session, it, onDismiss) }
            if (changes.isNullOrEmpty()) BasicText(wordsOf(session.who, if (changes == null) R.string.chat_files_back_looking else R.string.chat_changes_none), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(color = Faint))
            for (change in inOrder) row(change, null)
            return@Sheet
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))) {
            item(key = "head") {
                Column {
                    state?.let { Git(session, it, onDismiss) }
                    FlowRow(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint)
                        BasicText(pluralStringResource(R.plurals.chat_files, inOrder.size, inOrder.size), style = style)
                        BasicText(counts(inOrder.sumOf { it.added }, inOrder.sumOf { it.removed }), style = style)
                        if (!whole) BasicText(stringResource(R.string.chat_changes_earlier), style = style)
                    }
                }
            }
            for (group in groups) {
                val alone = groups.size == 1 && whole
                // All of very many at once is a wall: first where they are.
                val open = alone || opened[group.folder] ?: (whole && inOrder.size <= MANY_FILES)
                if (!alone) item(key = "in " + group.folder) { GroupRow(group, open) { opened[group.folder] = !open } }
                if (open) items(group.files, key = { it.path }) { change -> Box(Modifier.animateItem()) { row(change, if (alone) null else group.folder) } }
            }
        }
    }
    val at = inOrder.indexOfFirst { it.path == reading }
    // Where it was while it goes away.
    val last = remember { intArrayOf(0) }
    if (at >= 0) last[0] = at
    AnimatedVisibility(at >= 0, enter = slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(200)), exit = slideOutHorizontally(tween(220)) { it / 6 } + fadeOut(tween(160))) {
        key(last[0]) { Reader(store, session, inOrder, last[0], backs) { reading = null } }
    }
}

/** So many are seen at a glance. */
private const val FEW = 8
private const val MANY_FILES = 24

@Composable
private fun Git(
    session: ChatSession,
    git: ChatGit,
    onDismiss: () -> Unit,
) {
    SheetHeading("Git · ${git.branch}")
    BasicText(
        if (git.changed == 0 && git.ahead == 0) {
            stringResource(R.string.chat_git_clean)
        } else {
            listOfNotNull(
                if (git.changed > 0) pluralStringResource(R.plurals.chat_git_changed, git.changed, git.changed) else null,
                if (git.ahead > 0) pluralStringResource(R.plurals.chat_git_ahead, git.ahead, git.ahead) else null,
            ).joinToString("\n")
        },
        Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint),
    )
    if (git.changed > 0 && !session.busy) {
        val ask = stringResource(R.string.chat_git_commit_message)
        Pill(wordsOf(session.who, R.string.chat_git_commit), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), filled = true) {
            onDismiss()
            session.sendWords(ask)
        }
    }
    SheetHeading(stringResource(R.string.chat_changes_here))
}

internal class ChangeGroup(
    /** "" for what's here and there. */
    val folder: String,
    val files: List<FileChange>,
)

private const val ROOM = 12
private const val SMALL = 3

/** Too much is in these for them to say anything. */
private val WIDE = setOf("", "/root", "/root/.config", "/usr", "/var", "/sdcard")

/** The second is before the tenth. */
private fun order(change: FileChange) = NUMBER.replace(change.path.lowercase()) { it.value.padStart(9, '0') }

private val NUMBER = Regex("\\d+")

/** By the folders they're in, none too long and few of one or two files. What changed last is first. */
internal fun groups(changes: List<FileChange>): List<ChangeGroup> {
    val all = split(changes.sortedBy(::order))
    val (wide, named) = all.partition { it.folder in WIDE }
    return named.sortedWith(compareByDescending<ChangeGroup> { g -> g.files.maxOf { it.at } }.thenBy { it.folder }) + if (wide.isEmpty()) emptyList() else listOf(ChangeGroup("", wide.flatMap { it.files }))
}

private fun split(files: List<FileChange>): List<ChangeGroup> {
    if (files.isEmpty()) return emptyList()
    val folders = files.map { it.path.substringBeforeLast('/') }
    var own = folders.first()
    while (folders.any { it != own && !it.startsWith("$own/") }) own = own.substringBeforeLast('/', "")
    if (files.size <= ROOM && own !in WIDE) return listOf(ChangeGroup(own, files))
    val below = files.groupBy { it.path.removePrefix("$own/").substringBefore('/', "") }
    val (big, small) = below.entries.partition { it.key.isNotEmpty() && it.value.size >= SMALL }
    val rest = small.flatMap { it.value }
    return (if (rest.isEmpty()) emptyList() else listOf(ChangeGroup(own, rest.sortedBy(::order)))) + big.flatMap { split(it.value) }
}

@Composable
private fun GroupRow(
    group: ChangeGroup,
    open: Boolean,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Image(ChatIcons.Folder, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.accent))
    Column(Modifier.weight(1f)) {
        val small = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint)
        BasicText(if (group.folder.isEmpty()) stringResource(R.string.chat_changes_other) else group.folder.substringAfterLast('/'), style = Sans.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        if (group.folder.isNotEmpty()) BasicText(folderName(group.folder.substringBeforeLast('/')).ifEmpty { "/" }, style = small, maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
    Column(horizontalAlignment = Alignment.End) {
        val added = group.files.sumOf { it.added }
        val removed = group.files.sumOf { it.removed }
        if (added + removed > 0) BasicText(counts(added, removed), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
        BasicText(pluralStringResource(R.plurals.chat_files, group.files.size, group.files.size), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
    }
    Glyph(if (open) Mark.Up else Mark.Down, Faint, 14)
}

/** Those read already, as they were then; till the launcher starts anew. */
private val read = mutableStateMapOf<String, Int>()

private fun isRead(change: FileChange) = read[change.path] == change.edits.hashCode()

@Composable
private fun ChangeRow(
    change: FileChange,
    /** The folder named over it. */
    under: String?,
    taken: Boolean,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(start = if (under == null) 14.dp else 50.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    val small = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint)
    Column(Modifier.weight(1f)) {
        val seen = isRead(change)
        BasicText(change.path.substringAfterLast('/'), style = Sans.copy(fontWeight = if (seen) FontWeight.Normal else FontWeight.Medium, color = if (seen) Faint else Palette.foreground), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        val folder = change.path.substringBeforeLast('/')
        val said = if (under.isNullOrEmpty()) folderName(folder) else folder.removePrefix(under).removePrefix("/")
        if (said.isNotEmpty()) BasicText(said, style = small, maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
    Column(horizontalAlignment = Alignment.End) {
        if (change.added > 0 || change.removed > 0) BasicText(counts(change.added, change.removed), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
        val what = if (taken) R.string.chat_made_back else whatOf(change)
        if (what != null) BasicText(stringResource(what), style = small)
    }
}

private fun whatOf(change: FileChange) =
    when (change.what) {
        ChatUndone.What.Created -> R.string.chat_made_created
        ChatUndone.What.Deleted -> R.string.chat_made_deleted
        else -> null
    }

/** One file after another, each on a page of its own. */
@Composable
private fun Reader(
    store: ChatStore,
    session: ChatSession,
    files: List<FileChange>,
    at: Int,
    backs: Backs,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val pager = rememberPagerState(at) { files.size }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val now = files.getOrNull(pager.currentPage) ?: return
    LaunchedEffect(pager.settledPage) { files.getOrNull(pager.settledPage)?.let { read[it.path] = it.edits.hashCode() } }
    Column(Modifier.fillMaxSize().background(Palette.background).clickable(interactionSource = null, indication = null) {}.windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                BasicText(now.path.substringAfterLast('/'), Modifier.semantics { heading() }, style = Sans.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                BasicText(folderName(now.path.substringBeforeLast('/')), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            }
            RoundButton(Mark.More, stringResource(R.string.chat_file_actions), Palette.foreground) { menu = true }
        }
        FlowRow(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint)
            Row(Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (now.added > 0 || now.removed > 0) BasicText(counts(now.added, now.removed), style = style)
                val what = if (backs.taken.containsKey(now.path)) R.string.chat_made_back else whatOf(now)
                if (what != null) BasicText(stringResource(what), style = style)
            }
            if (files.size > 1) BasicText(stringResource(R.string.chat_one_of, pager.currentPage + 1, files.size), style = style)
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f).then(if (files.size > 1) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)), key = { files[it].path }) { n -> DiffPage(files[n]) }
        if (files.size > 1) {
            val last = pager.targetPage >= files.lastIndex
            Pills(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Pill(stringResource(R.string.chat_file_before), enabled = pager.targetPage > 0) { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }
                Pill(stringResource(if (last) R.string.chat_files_list else R.string.chat_file_next), filled = true) { if (last) onBack() else scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } }
            }
        }
    }
    if (menu) FileMenu(store, session, now, backs) { menu = false }
}

@Composable
private fun FileMenu(
    store: ChatStore,
    session: ChatSession,
    change: FileChange,
    backs: Backs,
    onDismiss: () -> Unit,
) = Sheet(change.path.substringAfterLast('/'), onDismiss) {
    val context = LocalContext.current
    val openFile = LocalOpenFile.current
    if (change.what != ChatUndone.What.Deleted) {
        Action(stringResource(R.string.chat_file_open), icon = ChatIcons.File) {
            onDismiss()
            openFile(change.path)
        }
        Action(stringResource(R.string.chat_share), icon = ChatIcons.Share) {
            onDismiss()
            handOver(context, store.file(change.path), share = true)
        }
    }
    Action(stringResource(R.string.chat_copy_path), icon = ChatIcons.Copy) {
        copyText(context, change.path)
        onDismiss()
    }
    if (change.edits.isNotEmpty()) Switch(stringResource(R.string.chat_code_wrap), DiffLook.wraps) { DiffLook.wraps = it }
    if (backs.messages.isNotEmpty() && store.undo.holds(change.path)) {
        OneBack(session, change, backs.could, backs.whole, backs.taken[change.path], onUndo = {
            backs.taken.remove(change.path)?.let(session::undoBack)
        }) { session.fileBack(backs.messages, change.path) { token -> if (token != null) backs.taken[change.path] = token else backs.could = backs.could.orEmpty() - change.path } }
    }
}

/** Takes back what was done to one file. */
@Composable
private fun OneBack(
    session: ChatSession,
    change: FileChange,
    back: Map<String, ChatUndone>?,
    /** Whether all that was done to files is known. */
    whole: Boolean,
    taken: String?,
    onUndo: () -> Unit,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val one = back?.get(change.path)
    val says =
        when {
            taken != null -> R.string.chat_file_back_done
            session.busy -> R.string.chat_file_back_busy
            back == null -> R.string.chat_files_back_looking
            one == null -> if (whole) R.string.chat_file_back_same else R.string.chat_file_back_unknown
            one.lost -> R.string.chat_back_lost
            one.later -> R.string.chat_file_back_later
            one.shared -> R.string.chat_back_shared
            else -> null
        }
    if (says != null) BasicText(stringResource(says), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (one?.later == true && taken == null) Palette.accent else Faint))
    if (taken != null) {
        Pill(stringResource(R.string.chat_undo), Modifier.fillMaxWidth(), enabled = !session.busy, onClick = onUndo)
    } else if (one != null && !one.lost && !session.busy) {
        Pill(
            stringResource(
                when (one.what) {
                    ChatUndone.What.Created -> R.string.chat_file_back_created
                    ChatUndone.What.Deleted -> R.string.chat_file_back_deleted
                    else -> R.string.chat_file_back
                },
            ),
            Modifier.fillMaxWidth(),
            onClick = onBack,
        )
    }
}

/** A message of the user's, held. */
@Composable
internal fun MessageMenu(
    session: ChatSession,
    item: ChatItem.User,
    onFiles: () -> Unit,
    onPlan: () -> Unit,
    onReady: () -> Unit,
    onBranch: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_your_message), onDismiss) {
    val context = LocalContext.current
    if (item.text.isNotEmpty()) {
        val answer = { to: ChatQuote? ->
            onDismiss()
            to?.let(session::reply)
        }
        val scroll = rememberScrollState()
        Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).heightIn(max = 184.dp).then(if (scroll.canScrollForward) Modifier.fadeOut() else Modifier).verticalScroll(scroll)) {
            Selectable({ words, around -> answer(ChatQuote.of(words, own = true, part = true, at = item.at, around = around)) }) { BasicText(item.text, style = Sans.copy(color = Faint)) }
        }
        Action(stringResource(R.string.chat_reply), icon = ChatIcons.Reply) { answer(quoteOf(item)) }
        Action(stringResource(R.string.chat_copy), icon = ChatIcons.Copy) {
            copyText(context, item.text)
            onDismiss()
        }
        Action(stringResource(R.string.chat_plan_from), icon = ChatIcons.Clock, onClick = onPlan)
        Action(stringResource(R.string.chat_ready_from), icon = ChatIcons.Ready, onClick = onReady)
    }
    Action(stringResource(R.string.chat_branch_message), icon = ChatIcons.Branch, about = stringResource(R.string.chat_branch_message_about), onClick = onBranch)
    if (session.busy || item.uuid.isEmpty()) return@Sheet
    Action(stringResource(R.string.chat_edit_message), icon = ChatIcons.Edit) {
        onDismiss()
        session.edit(item)
    }
    Action(stringResource(R.string.chat_files_back_ask), icon = ChatIcons.Undo, onClick = onFiles)
}

/** What would go back, each with a say of its own; what may be another's only if the user says so. */
@Composable
internal fun FilesBack(
    session: ChatSession,
    item: ChatItem.User,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_files_back_title), onDismiss) {
    var back by remember { mutableStateOf<ChatBack?>(null) }
    var known by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        session.filesSince(item) {
            back = it
            chosen = it?.usual.orEmpty()
            known = true
        }
    }
    val rows = back?.files.orEmpty().map { it.first }
    val edited = back?.edited.orEmpty()
    BasicText(
        wordsOf(session.who, if (!known) R.string.chat_files_back_looking else if (rows.isEmpty() && edited.isEmpty()) R.string.chat_files_back_none else R.string.chat_files_back_about),
        Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint),
    )
    for (row in rows.take(MAX_ROWS)) UndoneRow(row, row.path in chosen) { chosen = if (row.path in chosen) chosen - row.path else chosen + row.path }
    if (rows.size > MAX_ROWS) BasicText(stringResource(R.string.chat_files_back_more, rows.size - MAX_ROWS), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, color = Faint))
    for (path in edited.take(MAX_ROWS)) UndoneRow(ChatUndone(path, ChatUndone.What.Changed), true, null)
    Pills(Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp)) {
        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
        val count = chosen.size + edited.size
        if (rows.isNotEmpty() || edited.isNotEmpty()) {
            Pill(stringResource(R.string.chat_files_back_do) + if (count > 0) " · $count" else "", filled = true, enabled = count > 0) {
                onDismiss()
                back?.let { session.bringBack(item, it, chosen) { done, token -> session.noteFilesBack(done, token) } }
            }
        }
    }
}

private const val MAX_ROWS = 60

@Composable
private fun UndoneRow(
    row: ChatUndone,
    on: Boolean,
    onChange: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = onChange != null && !row.lost) { onChange?.invoke() }.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Check(on && !row.lost)
        Column(Modifier.weight(1f)) {
            val commits = row.what == ChatUndone.What.Commits
            BasicText(if (commits) stringResource(R.string.chat_back_commits, row.path.substringAfterLast('/')) else row.path.substringAfterLast('/'), style = Sans.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(folderName(if (commits) row.path else row.path.substringBeforeLast('/')), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            val but = if (row.lost) R.string.chat_back_lost else if (row.later) R.string.chat_back_later else if (row.shared) R.string.chat_back_shared else null
            if (but != null) BasicText(stringResource(but), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Palette.accent))
        }
        val will =
            when (row.what) {
                ChatUndone.What.Created -> R.string.chat_back_created
                ChatUndone.What.Deleted -> R.string.chat_back_deleted
                else -> null
            }
        if (will != null && !row.lost) BasicText(stringResource(will), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (row.what == ChatUndone.What.Created) Tone.bad else Tone.good))
    }
}

@Composable
private fun Check(on: Boolean) {
    val mark = Palette.background
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (on) Palette.accent else Palette.foreground.copy(alpha = 0.16f))
            .drawBehind {
                if (!on) return@drawBehind
                val s = size.width
                val bend = Offset(s * 0.43f, s * 0.69f)
                drawLine(mark, Offset(s * 0.26f, s * 0.52f), bend, s * 0.1f, StrokeCap.Round)
                drawLine(mark, bend, Offset(s * 0.75f, s * 0.33f), s * 0.1f, StrokeCap.Round)
            },
    )
}
