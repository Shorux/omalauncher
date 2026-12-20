package dev.omalauncher.ui.chat

import dev.omalauncher.chat.ChatWho
import android.content.Intent
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.BuildConfig
import dev.omalauncher.R
import dev.omalauncher.chat.ChatHeld
import dev.omalauncher.chat.ChatMode
import dev.omalauncher.chat.ChatName
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatThoughts
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalOpenSettings = staticCompositionLocalOf<() -> Unit> { {} }

private enum class Asked { Mode, Model, Folder }

private enum class Page(
    val title: Int,
    val about: Int,
    private val mark: () -> ImageVector,
) {
    New(R.string.chat_set_new, R.string.chat_set_new_about, { ChatIcons.Chat }),
    Look(R.string.chat_set_look, R.string.chat_set_look_about, { ChatIcons.Letters }),
    Writing(R.string.chat_set_writing, R.string.chat_set_writing_about, { ChatIcons.Ready }),
    Notices(R.string.chat_set_notices, R.string.chat_set_notices_about, { ChatIcons.Bell }),
    Links(R.string.chat_links, R.string.chat_links_about, { ChatIcons.Links }),
    Spent(R.string.chat_spent, R.string.chat_spent_page, { ChatIcons.Bars }),
    Claude(R.string.chat_set_claude, R.string.chat_set_claude_about, { ChatIcons.Person }),
    Kept(R.string.chat_set_kept, R.string.chat_set_kept_about, { ChatIcons.Storage }),
    ;

    val icon get() = mark()
}

private const val SAMPLE = "cd ~/.config/omalauncher/widgets && owl-check weather.owl --width 320 --theme light"

/** Fork: what holds for all chats. It lies over the list, which stays as it was; chats have no way to it, only to what is theirs. */
@Composable
internal fun SettingsScreen(
    store: ChatStore,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openFile = LocalOpenFile.current
    val login = LocalLogin.current
    val title = stringResource(R.string.chat_set)
    var page by remember { mutableStateOf<Page?>(null) }
    var asked by remember { mutableStateOf<Asked?>(null) }
    var ready by remember { mutableStateOf<ReadyScreen?>(null) }
    var link by remember { mutableStateOf<LinkScreen?>(null) }
    var account by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableIntStateOf(0) }
    var room by remember { mutableStateOf<ChatHeld.Room?>(null) }
    LifecycleResumeEffect(store) {
        store.name.look()
        // Logged in meanwhile, or the file changed.
        val look =
            scope.launch {
                val (who, kept) = withContext(Dispatchers.IO) { store.claudeHas.account() to store.claudeHas.days() }
                account = who
                days = kept
            }
        onPauseOrDispose { look.cancel() }
    }
    LaunchedEffect(Unit) { room = withContext(Dispatchers.IO) { store.claudeHas.room() } }
    val lists = rememberScrollState()
    // Touches stay in it.
    Box(Modifier.fillMaxSize().background(Palette.background).pointerInput(Unit) { detectTapGestures {} }.semantics { paneTitle = title }) {
        AnimatedContent(
            page,
            transitionSpec = {
                val on = if (targetState != null) 1 else -1
                (slideInHorizontally(tween(300)) { on * it / 8 } + fadeIn(tween(220, delayMillis = 60))) togetherWith (slideOutHorizontally(tween(300)) { -on * it / 8 } + fadeOut(tween(120)))
            },
        ) { shown ->
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground) { if (shown == null) onBack() else page = null }
                    BasicText(shown?.let { stringResource(it.title) } ?: title, Modifier.weight(1f).padding(start = 8.dp, end = 12.dp).semantics { heading() }, style = Sans.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                    if (shown == Page.Links) LinksLooking(store)
                }
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).verticalScroll(if (shown == null) lists else rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (shown) {
                        null -> {
                            Group { for (one in Page.entries) Action(stringResource(one.title), icon = one.icon, about = if (one == Page.Links) linksAbout(store) else stringResource(one.about)) { page = one } }
                            BasicText("Omalauncher+ " + BuildConfig.VERSION_NAME, Modifier.padding(start = 18.dp, top = 4.dp), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
                        }
                        Page.New -> {
                            val last = store.optionsOf(null)
                            Group {
                                Action(stringResource(R.string.chat_options_mode), about = stringResource(last.mode.label).let { if (store.newMode == null) stringResource(R.string.chat_set_now_last, it) else it }) { asked = Asked.Mode }
                                Action(stringResource(R.string.chat_options_model), about = listOfNotNull(store.modelName(last.model), last.effort?.let { stringResource(R.string.chat_set_effort, effortName(it).lowercase()) }).joinToString(", ").let { if (store.newModel == null) stringResource(R.string.chat_set_now_last, it) else it }) { asked = Asked.Model }
                                Action(stringResource(R.string.chat_folder), about = folderWords(store.home())) { asked = Asked.Folder }
                            }
                            Meaning(stringResource(R.string.chat_set_new_kept))
                        }
                        Page.Look -> {
                            Group {
                                Picks(stringResource(R.string.chat_text_size), listOf(0.88f to stringResource(R.string.chat_text_small), 1f to stringResource(R.string.chat_text_normal), 1.15f to stringResource(R.string.chat_text_large)), store.textScale) { store.textScale = it }
                                Picks(
                                    stringResource(R.string.chat_show_thoughts),
                                    listOf(ChatThoughts.Never to stringResource(R.string.chat_thoughts_never), ChatThoughts.Live to stringResource(R.string.chat_thoughts_live), ChatThoughts.Always to stringResource(R.string.chat_thoughts_always)),
                                    store.thoughts,
                                ) { store.thoughts = it }
                                Switch(stringResource(R.string.chat_set_wraps), store.wraps, stringResource(R.string.chat_set_wraps_about)) { store.wraps = it }
                            }
                            SheetHeading(stringResource(R.string.chat_set_sample))
                            Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                key(store.wraps) { CodeCard(stringResource(R.string.chat_behind_command), SAMPLE, wraps = store.wraps, language = "sh") }
                                Markdown(stringResource(R.string.chat_set_sample_words), Sans, 0L)
                            }
                        }
                        Page.Writing ->
                            Group {
                                Switch(stringResource(R.string.chat_suggest), store.suggests, stringResource(R.string.chat_suggest_about)) { store.suggests = it }
                                Action(stringResource(R.string.chat_ready), about = stringResource(R.string.chat_set_ready_about)) { ready = ReadyScreen.All }
                                Picks(stringResource(R.string.chat_set_pause), listOf(3, 5, 10).map { it to stringResource(R.string.chat_set_seconds, it) }, store.pause, stringResource(R.string.chat_set_pause_about)) { store.pause = it }
                            }
                        Page.Notices ->
                            Group {
                                Switch(stringResource(R.string.chat_set_answers), store.tellsAnswers, stringResource(R.string.chat_set_answers_about)) { store.tellsAnswers = it }
                                if (store.name.unfinished) Action(stringResource(R.string.chat_from), about = stringResource(R.string.chat_set_from_about)) { store.name.goOn() }
                                Action(stringResource(R.string.chat_set_sound), about = stringResource(R.string.chat_set_sound_about)) {
                                    val app = if (store.name.state == ChatName.State.On) ChatName.PACKAGE else context.packageName
                                    runCatching { context.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, app)) }
                                }
                            }
                        Page.Links -> Links(store) { link = it }
                        Page.Spent ->
                            Spent(store) {
                                store.openSaved(it)
                                onBack()
                            }
                        Page.Claude ->
                            Group {
                                Switch(stringResource(R.string.chat_set_net), store.goesOnByNet, stringResource(R.string.chat_set_net_about)) { store.goesOnByNet = it }
                                Action(stringResource(R.string.chat_set_rules), about = stringResource(R.string.chat_set_rules_about)) { scope.launch { openFile(withContext(Dispatchers.IO) { store.claudeHas.rules() }) } }
                                Action(stringResource(R.string.chat_set_account), about = account?.let { stringResource(R.string.chat_set_account_again, it) } ?: stringResource(R.string.chat_login)) { login(ChatWho.Claude) }
                            }
                        Page.Kept ->
                            Group {
                                val some = listOf(ChatHeld.USUAL_DAYS to stringResource(R.string.chat_set_days, ChatHeld.USUAL_DAYS), 365 to stringResource(R.string.chat_set_year), ChatHeld.ALWAYS_DAYS to stringResource(R.string.chat_thoughts_always))
                                // One written there by hand.
                                val own = if (days == 0 || some.any { it.first == days }) emptyList() else listOf(days to stringResource(R.string.chat_set_days, days))
                                Picks(stringResource(R.string.chat_set_keep), own + some, days, stringResource(R.string.chat_set_keep_about)) { picked ->
                                    val before = days
                                    days = picked
                                    scope.launch {
                                        if (withContext(Dispatchers.IO) { store.claudeHas.days(picked) }) return@launch
                                        days = before
                                        toast(context, R.string.chat_set_failed)
                                    }
                                }
                                val size = { bytes: Long? -> bytes?.let { Formatter.formatShortFileSize(context, it) } ?: "…" }
                                Told(stringResource(R.string.chat_set_room_chats), size(room?.chats))
                                Told(stringResource(R.string.chat_set_room_files), size(room?.files))
                                Told(stringResource(R.string.chat_set_room_undo), size(room?.undo))
                            }
                    }
                }
            }
        }
        if (page != null) BackHandler { page = null }
        ready?.let { ReadySheet(store, it, { to -> ready = to }) { ready = if (it is ReadyScreen.One) ReadyScreen.All else null } }
        link?.let { LinkSheet(store, it, { to -> link = to }) { link = null } }
        val done = { asked = null }
        when (asked) {
            Asked.Mode ->
                Sheet(stringResource(R.string.chat_set_new_mode), done) {
                    Choice(stringResource(R.string.chat_set_as_last), stringResource(R.string.chat_set_as_last_about), store.newMode == null, one = true) { store.newMode = null }
                    for (mode in ChatMode.entries) Choice(stringResource(mode.label), stringResource(mode.about), store.newMode == mode, one = true) { store.newMode = mode }
                }
            Asked.Model ->
                Sheet(stringResource(R.string.chat_set_new_model), done) {
                    val model = store.newModel
                    Choice(stringResource(R.string.chat_set_as_last), stringResource(R.string.chat_set_as_last_about), model == null, one = true) {
                        store.newModel = null
                        store.newEffort = null
                    }
                    Models(store, model?.ifEmpty { null }, model != null, store.newEffort, {
                        store.newModel = it.orEmpty()
                        // Not each has the same ones.
                        if (store.newEffort !in effortsOf(store, it)) store.newEffort = null
                    }) { store.newEffort = it }
                }
            Asked.Folder ->
                Sheet(stringResource(R.string.chat_set_new_folder), done) {
                    for (folder in store.folders) Choice(folderWords(folder), folder, store.home() == folder, one = true) { store.newFolder = folder }
                }
            null -> {}
        }
    }
}

@Composable
private fun folderWords(folder: String) = if (folder == "/root") stringResource(R.string.chat_home) else folder.substringAfterLast('/')

@Composable
internal fun Group(rows: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Container).padding(4.dp), content = rows)

/** A few short ones, all in sight. */
@Composable
internal fun <T> Picks(
    title: String,
    of: List<Pair<T, String>>,
    now: T,
    about: String? = null,
    onPick: (T) -> Unit,
) = Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
    BasicText(title, style = Sans)
    if (about != null) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((one, name) in of) Chip(name, one == now) { onPick(one) }
    }
}

/** Nothing to press. */
@Composable
private fun Told(
    title: String,
    value: String,
) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    BasicText(title, Modifier.weight(1f).padding(end = 12.dp), style = Sans)
    BasicText(value, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
}
