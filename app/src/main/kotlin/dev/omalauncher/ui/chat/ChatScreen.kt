package dev.omalauncher.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.omalauncher.R
import dev.omalauncher.chat.ChatAsk
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatMode
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.ui.BelowAnchorEnd
import dev.omalauncher.ui.LauncherDirection
import dev.omalauncher.ui.Palette
import dev.omalauncher.voice.Act
import kotlinx.coroutines.delay

internal val Sans: TextStyle
    @Composable get() = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp, color = Palette.foreground)

internal val CodeStyle: TextStyle
    @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = Palette.foreground)

internal val Faint: Color
    @Composable get() = Palette.foreground.copy(alpha = 0.62f)

private val Container: Color
    @Composable get() = Palette.foreground.copy(alpha = 0.08f)

internal fun copyText(
    context: Context,
    text: String,
) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Claude", text))

/**
 * Fork: chats with Claude Code. What it looks like follows Orca's mobile chat (MIT): replies on the page itself, the
 * user's words in a bubble, tool calls folded into a line, and what Claude asks in place of the message field.
 */
@Composable
fun ChatScreen(
    store: ChatStore,
    onExit: () -> Unit,
) {
    val session = store.current
    BackHandler { if (session != null) store.show(null) else onExit() }
    Box(Modifier.fillMaxSize().background(Palette.background).windowInsetsPadding(WindowInsets.statusBars)) {
        if (session == null) ChatList(store) else key(session) { Conversation(store, session) }
    }
}

@Composable
private fun ChatList(store: ChatStore) {
    LaunchedEffect(Unit) { store.refresh() }
    Column(Modifier.fillMaxSize()) {
        BasicText(
            stringResource(R.string.chat_title),
            Modifier.padding(start = 24.dp, top = 20.dp, bottom = 12.dp),
            style = Sans.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
        )
        val (pinned, others) = store.saved.partition { it.id in store.pins }
        val fresh = store.open.filter { s -> s.running && store.saved.none { it.id == s.id } }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (store.listed && store.saved.isEmpty() && fresh.isEmpty()) item { BasicText(stringResource(R.string.chat_none), Modifier.padding(12.dp), style = Sans.copy(color = Faint)) }
                items(fresh) { s -> ChatRow(s.title, s.cwd, null, s, false, null) { store.show(s) } }
                if (pinned.isNotEmpty()) item { Heading(stringResource(R.string.chat_pinned)) }
                items(pinned, key = { it.id }) { SavedRow(store, it) }
                if (pinned.isNotEmpty() && others.isNotEmpty()) item { Heading(stringResource(R.string.chat_recent)) }
                items(others, key = { it.id }) { SavedRow(store, it) }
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
        }
    }
}

@Composable
private fun Heading(text: String) = BasicText(text, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))

@Composable
private fun SavedRow(
    store: ChatStore,
    chat: SavedChat,
) {
    val pinned = chat.id in store.pins
    ChatRow(chat.title, chat.cwd, chat.at, store.open.firstOrNull { it.id == chat.id }, pinned, { store.pin(chat.id, !pinned) }) { store.openSaved(chat) }
}

@Composable
private fun ChatRow(
    title: String,
    cwd: String,
    at: Long?,
    session: ChatSession?,
    pinned: Boolean,
    onPin: (() -> Unit)?,
    onOpen: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (menu) Container else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { if (onPin != null) menu = true })
                .padding(horizontal = 12.dp, vertical = 12.dp),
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
                state ?: listOfNotNull(ago, cwd.replaceFirst("/root", "~")).joinToString(" · "),
                style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (state != null) Palette.accent else Faint),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (menu && onPin != null) {
            Popup(popupPositionProvider = BelowAnchorEnd, onDismissRequest = { menu = false }, properties = PopupProperties(focusable = true)) {
                LauncherDirection {
                    Box(
                        Modifier
                            .padding(8.dp)
                            .shadow(6.dp, RoundedCornerShape(20.dp))
                            .background(Container.compositeOver(Palette.background))
                            .clickable {
                                menu = false
                                onPin()
                            }.widthIn(min = 180.dp)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    ) { BasicText(stringResource(if (pinned) R.string.chat_unpin else R.string.chat_pin), style = Sans) }
                }
            }
        }
    }
}

@Composable
private fun Conversation(
    store: ChatStore,
    session: ChatSession,
) {
    LaunchedEffect(session) {
        while (true) {
            if (store.shown) session.follow()
            delay(2000)
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground) { store.show(null) }
            BasicText(
                session.title.ifEmpty { stringResource(R.string.chat_new) },
                Modifier.weight(1f).padding(horizontal = 8.dp),
                style = Sans.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            RoundButton(Mark.Plus, stringResource(R.string.chat_new), Palette.foreground) { store.openNew() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (session.items.isEmpty()) {
                BasicText(stringResource(if (session.loading) R.string.chat_loading else R.string.chat_hello), Modifier.align(Alignment.Center).padding(32.dp), style = Sans.copy(color = Faint))
            }
            val shown = session.items.asReversed().toList()
            // From the bottom, so it stays at the newest words while they come, and where the user scrolled to otherwise.
            LazyColumn(
                Modifier.fillMaxSize(),
                reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
            ) {
                if (session.busy) item(key = "working") { Working(session) }
                itemsIndexed(shown, key = { _, item -> item.key }) { i, item ->
                    when (item) {
                        is ChatItem.User -> UserBubble(item)
                        is ChatItem.Reply -> Reply(item, growing = i == 0 && session.busy)
                        is ChatItem.Tools -> ToolRun(item, live = i == 0 && session.busy)
                        is ChatItem.Note -> Note(item, if (item.canContinue && i == 0 && !session.busy) session::goOn else null)
                    }
                }
            }
        }
        val ask = session.asks.firstOrNull()
        when {
            ask != null -> key(ask.id) { if (ask.questions.isEmpty()) Permission(session, ask) else Questions(session, ask) }
            else -> Composer(store, session)
        }
    }
}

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
    val seconds = ((now - session.startedAt) / 1000).coerceAtLeast(0)
    val what =
        when {
            session.stopping -> R.string.chat_stopping
            session.asks.isNotEmpty() -> R.string.chat_waits
            session.retrying -> R.string.chat_retrying
            else -> R.string.chat_working
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).alpha(pulse).clip(CircleShape).background(Palette.accent))
        BasicText(stringResource(what) + " · " + "%d:%02d".format(seconds / 60, seconds % 60), style = Sans.copy(fontSize = 14.sp, color = Faint))
    }
}

@Composable
private fun UserBubble(item: ChatItem.User) {
    Box(Modifier.fillMaxWidth().padding(start = 40.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)).background(Palette.accent.copy(alpha = 0.2f)).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.text.isNotEmpty()) SelectionContainer { BasicText(item.text, style = Sans) }
            for (file in item.files) BasicText("📎 " + shownName(file), style = Sans.copy(fontSize = 14.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Without the time [ChatSession] puts in front, which keeps two photos of the same name apart. */
private fun shownName(path: String) = path.substringAfterLast('/').replace(Regex("^\\d{13}-"), "")

@Composable
private fun Reply(
    item: ChatItem.Reply,
    growing: Boolean,
) {
    if (item.text.isBlank()) return
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        SelectionContainer { Markdown(item.text.trim(), Sans) }
        if (!growing) {
            Box(Modifier.padding(top = 2.dp).clip(RoundedCornerShape(20.dp)).clickable { copyText(context, item.text.trim()) }.padding(vertical = 10.dp)) {
                BasicText(stringResource(R.string.chat_copy), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            }
        }
    }
}

@Composable
private fun stepLabel(act: Act): String {
    val verb =
        stringResource(
            when (act.verb) {
                Act.Verb.Run -> R.string.chat_step_run
                Act.Verb.Read -> R.string.chat_step_read
                Act.Verb.Write -> R.string.chat_step_write
                Act.Verb.Edit -> R.string.chat_step_edit
                Act.Verb.Delete -> R.string.chat_step_delete
                Act.Verb.Search -> R.string.chat_step_search
                Act.Verb.SearchWeb -> R.string.chat_step_web
                Act.Verb.Subtask -> R.string.chat_step_subtask
                Act.Verb.Plan -> R.string.chat_step_plan
                Act.Verb.Tool -> R.string.chat_step_tool
            },
        )
    return if (act.what.isEmpty()) verb else "$verb: ${act.what}"
}

@Composable
private fun ToolRun(
    item: ChatItem.Tools,
    live: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val failed = item.steps.count { it.failed }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val latest = item.steps.last()
            val label = if (live || item.steps.size == 1) stepLabel(latest.act) else pluralStringResource(R.plurals.chat_steps, item.steps.size, item.steps.size)
            BasicText(label, Modifier.weight(1f), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (live) Palette.foreground else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed > 0) Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.red))
            Glyph(if (open) Mark.Up else Mark.Down, Faint, 16)
        }
        if (open) {
            for (step in item.steps) {
                val shown = item.steps.size == 1 || opened[step.id] == true
                if (item.steps.size > 1) {
                    BasicText(
                        stepLabel(step.act),
                        Modifier.fillMaxWidth().clickable { opened[step.id] = !shown }.padding(horizontal = 14.dp, vertical = 11.dp),
                        style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (step.failed) Palette.red else Palette.foreground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (shown) StepDetail(step)
            }
        }
    }
}

@Composable
private fun StepDetail(step: ChatStep) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (step.detail.isNotEmpty()) CodeCard("", step.detail)
        step.result?.takeIf { it.isNotEmpty() }?.let { CodeCard(stringResource(if (step.failed) R.string.chat_step_error else R.string.chat_step_result), it) }
    }
}

@Composable
private fun Note(
    item: ChatItem.Note,
    onContinue: (() -> Unit)?,
) {
    if (!item.error) {
        BasicText(item.text, style = Sans.copy(fontSize = 14.sp, color = Faint))
        return
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.red.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SelectionContainer { BasicText(item.text, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp)) }
        if (onContinue != null) Pill(stringResource(R.string.chat_continue), filled = true, onClick = onContinue)
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(28.dp)).background(Container).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )

@Composable
private fun Permission(
    session: ChatSession,
    ask: ChatAsk,
) {
    Card {
        val plan = ask.tool == "ExitPlanMode"
        BasicText(stringResource(if (plan) R.string.chat_ask_plan else R.string.chat_ask), style = Sans.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
        if (!plan) BasicText(stepLabel(ask.act), style = Sans.copy(fontSize = 15.sp, color = Faint))
        if (ask.detail.isNotEmpty()) {
            Box(Modifier.heightIn(max = if (plan) 380.dp else 220.dp).verticalScroll(rememberScrollState())) {
                if (plan) Markdown(ask.detail, Sans) else CodeCard("", ask.detail)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.chat_deny), Modifier.weight(1f)) { session.deny(ask) }
            Pill(stringResource(R.string.chat_allow), Modifier.weight(1f), filled = true) { session.allow(ask, always = false) }
        }
        if (!plan && ask.offersAlways) Pill(stringResource(R.string.chat_allow_always), Modifier.fillMaxWidth()) { session.allow(ask, always = true) }
    }
}

@Composable
private fun Questions(
    session: ChatSession,
    ask: ChatAsk,
) {
    val picks = remember { mutableStateMapOf<Int, List<String>>() }
    var at by remember { mutableStateOf(0) }
    val others = ask.questions.map { rememberTextFieldState() }
    val q = ask.questions[at]
    val picked = picks[at].orEmpty()
    val other = others[at]
    fun answer(i: Int) = (picks[i].orEmpty() + others[i].text.toString().trim()).filter { it.isNotEmpty() }.joinToString(", ")
    Card {
        if (ask.questions.size > 1) BasicText("${at + 1} / ${ask.questions.size}", style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Palette.accent))
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(q.question, style = Sans.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold))
            for ((label, about) in q.options) {
                val on = label in picked
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (on) Palette.accent.copy(alpha = 0.28f) else Container)
                        .clickable {
                            picks[at] = if (q.many) (if (on) picked - label else picked + label) else listOf(label)
                            if (!q.many) other.edit { replace(0, length, "") }
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    BasicText(label, style = Sans.copy(fontWeight = FontWeight.Medium))
                    if (about.isNotEmpty() && about != label) BasicText(about, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
                }
            }
            key(at) { Field(other, stringResource(R.string.chat_other), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(horizontal = 16.dp, vertical = 14.dp)) }
        }
        // One choice of several: own words take its place.
        LaunchedEffect(other.text.isEmpty(), at) { if (!q.many && other.text.isNotEmpty()) picks.remove(at) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (at > 0) Pill(stringResource(R.string.chat_back), Modifier.weight(1f)) { at-- } else Pill(stringResource(R.string.chat_skip), Modifier.weight(1f)) { session.deny(ask) }
            val last = at == ask.questions.lastIndex
            Pill(stringResource(if (last) R.string.chat_answer else R.string.chat_next), Modifier.weight(1f), filled = true, enabled = answer(at).isNotEmpty()) {
                if (last) session.answer(ask, ask.questions.mapIndexed { i, x -> x.question to answer(i) }.toMap()) else at++
            }
        }
    }
}

@Composable
private fun Field(
    state: androidx.compose.foundation.text.input.TextFieldState,
    hint: String,
    modifier: Modifier,
) {
    BasicTextField(
        state = state,
        modifier = modifier,
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 7),
        textStyle = Sans,
        cursorBrush = SolidColor(Palette.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorator = { inner ->
            Box {
                if (state.text.isEmpty()) BasicText(hint, style = Sans.copy(color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        },
    )
}

@Composable
private fun Composer(
    store: ChatStore,
    session: ChatSession,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { session.attach(it) }
    val empty = session.draft.text.isBlank() && session.files.isEmpty()
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp).clip(RoundedCornerShape(28.dp)).background(Container).padding(6.dp)) {
        if (session.files.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (file in session.files.toList()) {
                    Row(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(Container).clickable { session.files.remove(file) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicText(shownName(file), Modifier.widthIn(max = 180.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Glyph(Mark.Close, Faint, 12)
                    }
                }
            }
        }
        Field(session.draft, stringResource(R.string.chat_message), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Mark.Plus, stringResource(R.string.chat_attach), Palette.foreground) { picker.launch(arrayOf("*/*")) }
            Box(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { session.setMode(ChatMode.entries[(store.mode.ordinal + 1) % ChatMode.entries.size]) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                BasicText(stringResource(store.mode.label), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (store.mode == ChatMode.Ask) Faint else Palette.accent), maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (session.busy) RoundButton(Mark.Stop, stringResource(R.string.chat_stop), if (session.stopping) Faint else Palette.foreground, background = Container) { session.stop() }
            if (!session.busy || !empty) {
                Spacer(Modifier.size(6.dp))
                RoundButton(Mark.Send, stringResource(R.string.chat_send), if (empty) Faint else Palette.background, background = if (empty) Container else Palette.accent, enabled = !empty) { session.send() }
            }
        }
    }
}

@Composable
private fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(24.dp))
            .background(if (filled) Palette.accent else Container)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = if (filled) Palette.background else Palette.foreground), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private enum class Mark { Back, Plus, Send, Stop, Close, Up, Down }

@Composable
private fun RoundButton(
    mark: Mark,
    about: String,
    color: Color,
    background: Color = Color.Transparent,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(background).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = about },
        contentAlignment = Alignment.Center,
    ) { Glyph(mark, color, 20) }
}

/** Drawn rather than from a font, so each sits in the middle of its button. */
@Composable
private fun Glyph(
    mark: Mark,
    color: Color,
    size: Int,
) = Box(Modifier.size(size.dp).drawBehind { glyph(mark, color) })

private fun DrawScope.glyph(
    mark: Mark,
    color: Color,
) {
    val s = size.width

    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ) = drawLine(color, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = s * 0.11f, cap = StrokeCap.Round)
    when (mark) {
        Mark.Back -> {
            line(0.12f, 0.5f, 0.88f, 0.5f)
            line(0.12f, 0.5f, 0.44f, 0.18f)
            line(0.12f, 0.5f, 0.44f, 0.82f)
        }
        Mark.Plus -> {
            line(0.5f, 0.12f, 0.5f, 0.88f)
            line(0.12f, 0.5f, 0.88f, 0.5f)
        }
        Mark.Send -> {
            line(0.5f, 0.12f, 0.5f, 0.88f)
            line(0.5f, 0.12f, 0.18f, 0.44f)
            line(0.5f, 0.12f, 0.82f, 0.44f)
        }
        Mark.Stop -> drawRoundRect(color, Offset(s * 0.2f, s * 0.2f), Size(s * 0.6f, s * 0.6f), CornerRadius(s * 0.14f))
        Mark.Close -> {
            line(0.15f, 0.15f, 0.85f, 0.85f)
            line(0.85f, 0.15f, 0.15f, 0.85f)
        }
        Mark.Up -> {
            line(0.2f, 0.65f, 0.5f, 0.35f)
            line(0.5f, 0.35f, 0.8f, 0.65f)
        }
        Mark.Down -> {
            line(0.2f, 0.35f, 0.5f, 0.65f)
            line(0.5f, 0.65f, 0.8f, 0.35f)
        }
    }
}
