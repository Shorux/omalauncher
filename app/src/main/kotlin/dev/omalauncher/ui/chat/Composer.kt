@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.omalauncher.ui.chat

import dev.omalauncher.chat.ChatWho
import dev.omalauncher.chat.ChatModel
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import java.io.File
import androidx.core.content.FileProvider
import androidx.activity.result.PickVisualMediaRequest
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.withFrameNanos
import dev.omalauncher.chat.ChatQuote
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.MediaType
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatHeld
import dev.omalauncher.chat.ChatMode
import dev.omalauncher.chat.ChatQueued
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatTask
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.rememberAskPermission
import dev.omalauncher.voice.Speech
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** What the sheet of how Claude works is opened for. */
internal enum class OptionsOf { Mode, Model }

@Composable
internal fun Composer(
    store: ChatStore,
    session: ChatSession,
    /** The field has all the room there is, for a long message. */
    whole: Boolean,
    onWhole: (Boolean) -> Unit,
    /** What was said before is being read, so the field needn't have all its buttons. */
    back: Boolean,
    onLess: (Boolean) -> Unit,
    onOptions: (OptionsOf) -> Unit,
    onAttach: () -> Unit,
    onContext: () -> Unit,
    onReady: (ReadyScreen) -> Unit,
    onTask: (ChatTask) -> Unit,
) {
    val context = LocalContext.current
    val speech = remember { Speech(context) }
    // Until then the cursor is where a kept draft begins.
    var touched by remember(session) { mutableStateOf(false) }
    // What's said last is still being made out.
    var finishing by remember { mutableStateOf(false) }
    var sends by remember { mutableStateOf(false) }
    val write = { said: String -> session.draft.put(spoken(session.draft, touched, said)) }
    val flight = LocalFlight.current
    val field = remember { Whence() }
    val send = {
        flight?.begin(field.at)
        session.send()
        onWhole(false)
    }
    DisposableEffect(speech, session) {
        onDispose {
            // Fork: a question of Claude's takes the field's place while the user speaks.
            if (speech.listening) write(speech.text)
            speech.cancel()
            store.keepDrafts()
        }
    }
    val hear = {
        store.reader.stop()
        finishing = false
        sends = false
        // Pauses to think are part of it.
        speech.start(hold = true, quietStop = store.pause * 1000L, waitStop = 8000) {
            write(it)
            if (sends) send()
            finishing = false
            sends = false
        }
    }
    val finish = {
        finishing = true
        speech.stop()
    }
    val askMic = rememberAskPermission(android.Manifest.permission.RECORD_AUDIO) { if (it) hear() }
    val empty = session.draft.text.isBlank() && session.files.isEmpty() && session.copying.isEmpty()
    LaunchedEffect(empty) { if (!empty && !session.busy) store.undo.ahead(store.elsewhere.isNotEmpty()) }
    // A draft kept from before isn't writing.
    LaunchedEffect(session) {
        snapshotFlow { session.draft.text.toString() }.drop(1).collect {
            if (it.isNotBlank()) session.warm()
            speech.error = null
        }
    }
    // Fork: the launcher can go while one writes, too.
    LaunchedEffect(session) {
        snapshotFlow { Triple(session.draft.text.toString(), session.files.toList(), session.quote) }.drop(1).collectLatest {
            delay(KEEP_MS)
            store.keepDrafts()
        }
    }
    var focused by remember { mutableStateOf(false) }
    val less = back && empty && !focused && !whole && !session.busy && !speech.listening && session.quote == null && session.editing == null
    val buttons = remember { MutableTransitionState(true) }
    buttons.targetState = !less
    // Until all of them are there again, too: the talk isn't to follow their way.
    SideEffect { onLess(!buttons.isIdle || !buttons.currentState) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(session) {
        snapshotFlow { session.replies }.drop(1).collect {
            // After the sheet it was chosen in, which takes the keyboard away.
            repeat(2) { withFrameNanos {} }
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(session) {
        if (!session.toWrite) return@LaunchedEffect
        session.toWrite = false
        repeat(2) { withFrameNanos {} }
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    BackHandler(whole) { onWhole(false) }
    val hint = stringResource(session.topic?.hint?.takeIf { session.unused } ?: if (session.busy) R.string.chat_message_queue else if (session.runningOn != null) R.string.chat_message_there else if (session.busyElsewhere) R.string.chat_message_elsewhere else R.string.chat_message)
    val large = LocalDensity.current.fontScale > 1.5f
    Column(Modifier.fillMaxWidth().then(if (whole) Modifier.fillMaxHeight() else Modifier).padding(start = 12.dp, end = 12.dp, bottom = FOOT, top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!whole && (session.tasks.isNotEmpty() || session.queued.isNotEmpty())) {
            Column(Modifier.fillMaxWidth().raised().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                Tasks(session, onTask)
                for (message in session.queued.toList()) Queued(session, message)
            }
        }
        // The field with its buttons comes first when there's little room.
        val offers = if (whole) Modifier else Modifier.weight(1f, fill = false)
        // They're Claude Code's own.
        if (session.who == ChatWho.Claude) Commands(store, session.draft, offers)
        Paths(store, session, offers)
        session.editing?.let { Editing(session) }
        val idle = empty && session.quote == null && !speech.listening
        if (idle) NearlyFull(session, onContext)
        if (!whole && !speech.listening) Another(store, session, empty)
        val turn = turnIn(session, idle)
        val suggested = session.suggested?.takeIf { turn && store.suggests }
        // Fork: the button that stops Claude was just there, and a touch meant for it mustn't say anything.
        val settled by produceState(false, suggested) {
            value = false
            if (suggested != null) {
                delay(SETTLES_MS)
                value = true
            }
        }
        // What isn't seen whole is put in the field first.
        val offered = suggested?.takeIf { settled && seenWhole(it) && session.runningOn == null }
        val take = { words: String ->
            session.draft.edit {
                replace(0, length, words)
                placeCursorAtEnd()
            }
        }
        if (turn && store.ready.isNotEmpty()) AnimatedVisibility(!less) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { ReadyRow(store, session, onReady) } }
        speech.error?.let { BasicText(it.replaceFirstChar(Char::uppercase), Modifier.raised().semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 10.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Tone.bad)) }
        Column((if (whole) Modifier.weight(1f) else Modifier).fillMaxWidth().raised(28.dp).padding(8.dp)) {
            var lines by remember { mutableIntStateOf(1) }
            val growing = whole || lines >= MANY_LINES
            // Its button has room of its own under it.
            val around = Modifier.padding(start = 12.dp, end = 12.dp, top = if (growing) 2.dp else 10.dp, bottom = 12.dp)
            if (growing) Box(Modifier.align(Alignment.End)) { Words(stringResource(if (whole) R.string.chat_less else R.string.chat_field_whole), Faint, if (whole) Mark.Down else Mark.Up) { onWhole(!whole) } }
            session.quote?.let { Answering(session, it) }
            Attachments(session)
            Box(field.modifier.weight(1f, fill = whole).fillMaxWidth()) {
                val paste = remember(session) { longPaste { text -> context.mainExecutor.execute { attachPaste(context, session, text) } } }
                // It stays while one speaks, though not seen: without it the keyboard would go, and the screen would jump.
                Field(
                    session.draft,
                    if (speech.listening) "" else hint,
                    Modifier
                        .fillMaxWidth()
                        .then(if (whole) Modifier.fillMaxHeight() else Modifier)
                        .alpha(if (speech.listening) 0f else 1f)
                        .focusRequester(focus)
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) touched = true
                        }
                        .contentReceiver { content ->
                            // A picture or a file, from the keyboard or the clipboard.
                            val picture = content.hasMediaType(MediaType.Image)
                            content.consume { item -> item.uri?.takeIf { picture || item.text.isNullOrEmpty() }?.let { session.attach(listOf(it), keep = content) } != null }
                        }.then(around),
                    lines = if (whole) Int.MAX_VALUE else LINES,
                    input = paste,
                    onLines = { lines = it },
                    instead =
                        if (suggested != null) {
                            {
                                Suggested(suggested) { take(suggested) }
                            }
                        } else {
                            null
                        },
                )
                if (speech.listening) {
                    Heard(
                        spoken(session.draft, touched, speech.text),
                        stringResource(R.string.chat_listening),
                        whole,
                        Modifier.fillMaxWidth().then(if (whole) Modifier.fillMaxHeight() else Modifier).then(around),
                        finish,
                    )
                }
            }
            if (speech.listening) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Words(stringResource(R.string.chat_cancel), Palette.foreground) { speech.cancel() }
                    Row(Modifier.weight(1f).clipToBounds(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (finishing || speech.preparing) {
                            BasicText(stringResource(if (finishing) R.string.chat_dictate_finishing else R.string.chat_dictate_preparing), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Loudness { speech.level }
                            val began = remember { System.currentTimeMillis() }
                            if (!large) BasicText(since(began), Modifier.clearAndSetSemantics {}, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint), maxLines = 1)
                        }
                    }
                    RoundButton(Mark.Check, stringResource(R.string.chat_dictate_done), if (finishing) Faint else Palette.foreground, background = Container, enabled = !finishing, size = BUTTON, glyph = 18, onClick = finish)
                    Spacer(Modifier.size(6.dp))
                    val ready = !sends && session.copying.isEmpty() && (!empty || speech.text.isNotBlank())
                    RoundButton(Mark.Send, stringResource(R.string.chat_send), if (ready) Palette.background else Faint, background = if (ready) Palette.accent else Container, enabled = ready, size = BUTTON, glyph = 18) {
                        // With what's said last, too.
                        sends = true
                        finish()
                    }
                }
                return@Column
            }
            val options: @Composable (Modifier) -> Unit = {
                Fitting(it) {
                    Option(stringResource(session.mode.label), stringResource(R.string.chat_options_mode), if (session.mode == ChatMode.Plan) Tone.thought else Palette.foreground) { onOptions(OptionsOf.Mode) }
                    Option(store.modelName(session.model, session.who), stringResource(R.string.chat_options_model), Palette.foreground, Modifier.padding(start = 4.dp)) { onOptions(OptionsOf.Model) }
                }
            }
            AnimatedVisibility(buttons, enter = expandVertically(LESS, Alignment.Top) + fadeIn(tween(180, delayMillis = 60)), exit = shrinkVertically(LESS, Alignment.Top) + fadeOut(tween(120))) {
                Column {
                    // In big letters they need a line of their own.
                    if (large) options(Modifier.fillMaxWidth().padding(bottom = 8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RoundButton(Mark.Plus, stringResource(R.string.chat_attach), Palette.foreground, background = Container, size = BUTTON, glyph = 18) { onAttach() }
                        if (large) Spacer(Modifier.weight(1f)) else options(Modifier.weight(1f))
                        if (speech.available) {
                            RoundButton(Mark.Mic, stringResource(R.string.chat_dictate), Palette.foreground, background = Container, size = BUTTON, glyph = 18) {
                                if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) hear() else askMic()
                            }
                        }
                        if (session.busy) {
                            RoundButton(Mark.Stop, stringResource(R.string.chat_stop), if (session.stopping) Faint else Palette.foreground, background = Container, size = BUTTON, glyph = 18) { session.stop() }
                        }
                        if (!session.busy || !empty) {
                            val ready = session.sends
                            if (offered != null && !ready) {
                                // Paler than for the user's own words: those there are Claude's.
                                RoundButton(Mark.Send, stringResource(R.string.chat_suggested_send), Palette.accent, background = Palette.accent.copy(alpha = 0.2f), size = BUTTON, glyph = 18) {
                                    take(offered)
                                    send()
                                }
                            } else {
                                RoundButton(Mark.Send, stringResource(R.string.chat_send), if (ready) Palette.background else Faint, background = if (ready) Palette.accent else Container, enabled = ready, size = BUTTON, glyph = 18) { send() }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val LESS = spring(1f, 500f, IntSize.VisibilityThreshold)

private const val KEEP_MS = 800L

private const val SETTLES_MS = 800L

/** Compose takes touches for it from 48 dp around. */
private const val BUTTON = 40

@Composable
private fun Option(
    text: String,
    about: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = Box(modifier.clip(RoundedCornerShape(20.dp)).background(Container).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "$about: $text" }.heightIn(min = BUTTON.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
    BasicText(text, Modifier.clearAndSetSemantics {}, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A line each: what Claude will read at its next step, or now if the user says so. A tap on the words has the rest. */
@Composable
private fun Queued(
    session: ChatSession,
    message: ChatQueued,
) {
    var more by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = if (message.urgent) Tone.working else Faint)) { append(stringResource(if (message.urgent) R.string.chat_queued_now else R.string.chat_queued) + "  ") }
                append(ChatQuote.without(message.message))
            },
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { more = !more }.padding(vertical = 10.dp),
            style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp),
            maxLines = if (more) 8 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Codex reads it at its next step in any case.
        if (!message.urgent && session.who == ChatWho.Claude) {
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { session.readNow(message) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                BasicText(stringResource(R.string.chat_now), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))
            }
        }
        RoundButton(Mark.Close, stringResource(R.string.chat_take_back), Faint, glyph = 14) { session.takeBack(message) }
    }
    if (more) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Palette.red.copy(alpha = 0.2f)).clickable { session.stopAndSend(message) }.padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) { BasicText(stringResource(R.string.chat_stop_and_send), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)) }
    }
}

/** One is named at once, more are counted until opened. */
@Composable
private fun Tasks(
    session: ChatSession,
    onTask: (ChatTask) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val tasks: List<ChatTask> = session.tasks.toList()
    if (tasks.isEmpty()) return
    if (tasks.size > 1) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = !open }.heightIn(min = 28.dp).padding(start = 16.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spot(Tone.working, 6)
            BasicText(stringResource(R.string.chat_background, tasks.size), Modifier.weight(1f), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
            Glyph(if (open) Mark.Down else Mark.Up, Faint, 14)
        }
        if (!open) return
    }
    for (task in tasks) {
        Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable { onTask(task) }.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spot(Tone.working, 6)
            val agent = session.agentStep(task.id)?.agent
            BasicText(
                (if (tasks.size > 1) task.about else if (agent != null) stringResource(R.string.chat_agent_one, task.about) else behindFor(task)) + agent?.act?.let { " · " + stepLabel(it) }.orEmpty(),
                Modifier.weight(1f),
                style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Compose takes touches for it from 48 dp around.
            RoundButton(Mark.Stop, stringResource(R.string.chat_stop), Faint, size = 28) { session.stopTask(task) }
        }
    }
}

/** Claude Code's own, which it has only in English. */
private val ABOUT =
    mapOf(
        "compact" to R.string.chat_cmd_compact,
        "context" to R.string.chat_cmd_context,
        "usage" to R.string.chat_cmd_usage,
        "init" to R.string.chat_cmd_init,
        "code-review" to R.string.chat_cmd_review,
        "security-review" to R.string.chat_cmd_security,
        "simplify" to R.string.chat_cmd_simplify,
        "verify" to R.string.chat_cmd_verify,
        "run" to R.string.chat_cmd_run,
        "debug" to R.string.chat_cmd_debug,
        "doctor" to R.string.chat_cmd_doctor,
        "deep-research" to R.string.chat_cmd_research,
        "batch" to R.string.chat_cmd_batch,
        "loop" to R.string.chat_cmd_loop,
        "goal" to R.string.chat_cmd_goal,
        "recap" to R.string.chat_cmd_recap,
        "insights" to R.string.chat_cmd_insights,
        "mcp" to R.string.chat_cmd_mcp,
        "fast" to R.string.chat_cmd_fast,
        "docx" to R.string.chat_cmd_docx,
        "xlsx" to R.string.chat_cmd_xlsx,
        "pptx" to R.string.chat_cmd_pptx,
        "pdf" to R.string.chat_cmd_pdf,
    )

/** After a "/", what Claude Code has under that name, or does in those words; those picked last come first. */
@Composable
private fun Commands(
    store: ChatStore,
    draft: TextFieldState,
    modifier: Modifier,
) {
    val typed = draft.text.toString()
    if (!typed.startsWith("/") || typed.any { it.isWhitespace() }) return
    val word = typed.drop(1)
    val context = LocalContext.current
    val about = remember(store.commands) { store.commands.associate { c -> c.name to (ABOUT[c.name]?.let(context::getString) ?: c.about) } }
    val found = remember(word, about) { best(store.commands, Picked.of(context, Picked.COMMANDS), { it.name }) { fit(word, it.name, about.getValue(it.name)) } }
    if (found.isEmpty()) return
    Offers(modifier) {
        for (command in found) {
            Offer("/" + command.name, about.getValue(command.name)) {
                Picked.add(context, Picked.COMMANDS, command.name)
                draft.edit {
                    replace(0, length, "/" + command.name + " ")
                    placeCursorAtEnd()
                }
            }
        }
    }
}

/** A message written anew: what follows it goes. */
@Composable
private fun Editing(session: ChatSession) {
    Column(Modifier.fillMaxWidth().raised().padding(top = 4.dp, bottom = 4.dp)) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                BasicText(stringResource(R.string.chat_editing), style = Sans.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Palette.accent))
                BasicText(stringResource(if (session.editingElsewhere) R.string.chat_editing_elsewhere else R.string.chat_editing_about), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
            }
            RoundButton(Mark.Close, stringResource(R.string.chat_cancel), Faint) { session.stopEditing() }
        }
        val files = session.editingBack?.count ?: 0
        if (files > 0) Switch(pluralStringResource(R.plurals.chat_editing_files, files, files), session.editingFiles) { session.editingFiles = it }
    }
}

private val MENTION = Regex("(?:^|\\s)@(\\S*)$")

/** After an "@", the files in the chat's folder; those picked last come first. */
@Composable
private fun Paths(
    store: ChatStore,
    session: ChatSession,
    modifier: Modifier,
) {
    val draft = session.draft
    val before = draft.text.substring(0, draft.selection.end)
    val word = MENTION.find(before)?.groupValues?.get(1) ?: return
    LaunchedEffect(session.cwd) { store.findPaths(session.cwd) }
    val context = LocalContext.current
    val all = store.paths[session.cwd].orEmpty()
    val found = remember(word, all) { best(all, Picked.of(context, "@" + session.cwd), { it }) { fitPath(word, it) } }
    if (found.isEmpty()) return
    Offers(modifier) {
        for (path in found) {
            Offer(path.substringAfterLast('/'), path.substringBeforeLast('/', "")) {
                Picked.add(context, "@" + session.cwd, path)
                draft.edit {
                    val end = selection.end
                    replace(end - word.length, end, "$path ")
                }
            }
        }
    }
}

@Composable
internal fun Options(
    store: ChatStore,
    session: ChatSession,
    of: OptionsOf,
    onDismiss: () -> Unit,
) = Sheet(stringResource(if (of == OptionsOf.Mode) R.string.chat_options_mode else R.string.chat_options_model), onDismiss) {
    if (of == OptionsOf.Mode) {
        for (mode in session.who.modes) Choice(stringResource(mode.label), stringResource(mode.about), session.mode == mode, one = true) { session.chooseMode(mode) }
        return@Sheet
    }
    // Fork: in a chat that has begun the other is a way to go on.
    var other by remember { mutableStateOf<ChatWho?>(null) }
    val begun = session.id != null || session.items.isNotEmpty()
    Whos(store, session, other ?: session.who, Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 12.dp)) { who -> if (begun) other = who.takeIf { it != session.who } else session.chooseWho(who) }
    other?.let { return@Sheet GoOnWith(store, session, it, onDismiss = onDismiss) }
    Models(store, session.model, true, session.effort, session::chooseModel, session.who, session::chooseEffort)
    if (session.who == ChatWho.Claude) Window(session)
}

/** Fork: how much of this chat Claude keeps before it compacts it, as its app on a computer lets one choose. */
@Composable
private fun Window(session: ChatSession) {
    // What's said of a choice comes up under it, past the sheet's edge: seen only when brought up.
    var chosen by remember { mutableIntStateOf(0) }
    val said = remember { BringIntoViewRequester() }
    fun choose(window: Int?) {
        session.chooseWindow(window)
        chosen++
    }
    SheetHeading(stringResource(R.string.chat_own_window))
    Meaning(stringResource(R.string.chat_own_window_about))
    FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(R.string.chat_own_window_usual), session.window == null) { choose(null) }
        for (one in ChatHeld.WINDOWS) Chip(tokens(one), session.window == one) { choose(one) }
    }
    if (!session.compactsAt(session.window)) return
    LaunchedEffect(chosen) {
        if (chosen == 0) return@LaunchedEffect
        withFrameNanos {}
        said.bringIntoView()
    }
    BasicText(stringResource(R.string.chat_own_window_now, tokens(session.contextTokens)), Modifier.bringIntoViewRequester(said).semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Tone.waiting))
}

/** Who answers, where there's more than one to choose from. */
@Composable
internal fun Whos(
    store: ChatStore,
    session: ChatSession,
    chosen: ChatWho,
    modifier: Modifier = Modifier,
    onChoose: (ChatWho) -> Unit,
) {
    val all = ChatWho.entries.filter { it in store.there || it == session.who }
    if (all.size < 2) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (who in all) Chip(who.title, chosen == who) { onChoose(who) }
    }
}

/** What becomes of what's said to a free model: before it's said. */
@Composable
internal fun Privacy(
    store: ChatStore,
    model: String?,
    who: ChatWho,
    modifier: Modifier = Modifier,
) {
    val learns = store.modelOf(model, who)?.learns ?: return
    BasicText(stringResource(if (learns) R.string.chat_free_learns else R.string.chat_free_keeps_nothing, store.modelName(model, who)), modifier, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (learns) Palette.foreground else Faint))
}

/** [on]: what it was at goes on at once. */
@Composable
internal fun GoOnWith(
    store: ChatStore,
    session: ChatSession,
    who: ChatWho,
    on: Boolean = false,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(who) { store.ask(who) }
    Meaning(stringResource(R.string.chat_go_on_with_about, who.title, who.server))
    Privacy(store, store.optionsOf(null, who).model, who, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
    if (session.busy || session.busyElsewhere) return Meaning(stringResource(R.string.chat_go_on_with_busy, session.who.title))
    Pill(stringResource(R.string.chat_go_on_with, who.title), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), filled = true) {
        onDismiss()
        store.goOnWith(session, who, on)
    }
}

internal fun effortsOf(
    store: ChatStore,
    model: String?,
    who: ChatWho = ChatWho.Claude,
) = store.modelsOf(who).firstOrNull { it.id == (model ?: "default") }?.efforts.orEmpty()

/** [model] null is Claude Code's own choice; [chosen]: whether it's any of them. */
@Composable
internal fun Models(
    store: ChatStore,
    model: String?,
    chosen: Boolean,
    effort: String?,
    onModel: (String?) -> Unit,
    who: ChatWho = ChatWho.Claude,
    onEffort: (String?) -> Unit,
) {
    val models = store.modelsOf(who)
    LaunchedEffect(who) { store.ask(who) }
    if (models.isEmpty()) Meaning(stringResource(if (who != ChatWho.Claude) R.string.chat_models_coming else R.string.chat_models_later))
    // The newest go by short names; older ones by their whole. The others' come the newest first.
    val (older, newest) = if (who == ChatWho.Claude) models.partition { it.id.startsWith("claude-") } else models.drop(who.newest) to models.take(who.newest)
    var all by remember { mutableStateOf(older.any { it.id == model }) }
    for (one in if (all) newest + older else newest) {
        val id = one.id.takeIf { it != "default" }
        val about =
            when (one.id) {
                "default" -> store.modelName(null, who) + " · " + (freeAbout(one) ?: wordsOf(who, R.string.chat_model_default_about))
                "opus" -> stringResource(R.string.chat_model_opus)
                "fable" -> stringResource(R.string.chat_model_fable)
                "sonnet" -> stringResource(R.string.chat_model_sonnet)
                "haiku" -> stringResource(R.string.chat_model_haiku)
                else -> freeAbout(one) ?: codexModelAbout(one) ?: one.about
            }
        Choice(if (id == null) stringResource(R.string.chat_model_default) else one.name, about, chosen && model == id, one = true) { onModel(id) }
    }
    if (!all && older.isNotEmpty()) Action(stringResource(R.string.chat_models_older), Faint) { all = true }
    // Under the models: not each has them, and what's over them would move from under the finger.
    val efforts = if (chosen) effortsOf(store, model, who) else emptyList()
    if (efforts.isEmpty()) return
    SheetHeading(stringResource(R.string.chat_options_effort))
    Meaning(stringResource(R.string.chat_effort_about))
    FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(R.string.chat_effort_default), effort == null) { onEffort(null) }
        for (one in efforts) Chip(effortName(one), effort == one) { onEffort(one) }
    }
}

@Composable
private fun freeAbout(model: ChatModel): String? = model.learns?.let { stringResource(if (it) R.string.chat_model_free_learns else R.string.chat_model_free_keeps_nothing) }

/** By its family: Codex says it in English. */
@Composable
private fun codexModelAbout(model: ChatModel): String? =
    when {
        !model.id.startsWith("gpt-") -> null
        model.id.endsWith("-astra") -> stringResource(R.string.chat_model_astra)
        model.id.endsWith("-sol") -> stringResource(R.string.chat_model_sol)
        model.id.endsWith("-terra") -> stringResource(R.string.chat_model_terra)
        model.id.endsWith("-luna") -> stringResource(R.string.chat_model_luna)
        else -> null
    }

@Composable
internal fun effortName(effort: String) =
    when (effort) {
        "low" -> stringResource(R.string.chat_effort_low)
        "medium" -> stringResource(R.string.chat_effort_medium)
        "high" -> stringResource(R.string.chat_effort_high)
        "xhigh" -> stringResource(R.string.chat_effort_xhigh)
        "max" -> stringResource(R.string.chat_effort_max)
        "ultra" -> stringResource(R.string.chat_effort_ultra)
        else -> effort
    }

@Composable
internal fun Attach(
    session: ChatSession,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var shot by remember { mutableStateOf<Uri?>(null) }
    val photos =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
            session.attach(it)
            onDismiss()
        }
    val files =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            session.attach(it)
            onDismiss()
        }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
            if (taken) shot?.let { session.attach(listOf(it)) }
            onDismiss()
        }
    Sheet(stringResource(R.string.chat_attach), onDismiss) {
        Recent({
            session.attach(it)
            onDismiss()
        }) {
            Action(stringResource(R.string.chat_attach_photos), icon = ChatIcons.Photo) { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
            Action(stringResource(R.string.chat_attach_camera), icon = ChatIcons.Camera) {
                val dir = File(context.cacheDir, "share").apply { mkdirs() }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(dir, "photo.jpg"))
                shot = uri
                // A phone without a camera app.
                runCatching { camera.launch(uri) }.onFailure { onDismiss() }
            }
            Action(stringResource(R.string.chat_attach_files), icon = ChatIcons.File) { files.launch(arrayOf("*/*")) }
            // Asked only what kind it is: Android tells the user of each reading.
            val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
            if (remember { clipboard.primaryClipDescription?.hasMimeType("image/*") == true }) {
                Action(stringResource(R.string.chat_attach_clipboard), icon = ChatIcons.Copy) {
                    val clip = clipboard.primaryClip
                    session.attach((0 until (clip?.itemCount ?: 0)).mapNotNull { clip?.getItemAt(it)?.uri }, keep = clip)
                    onDismiss()
                }
            }
        }
    }
}
