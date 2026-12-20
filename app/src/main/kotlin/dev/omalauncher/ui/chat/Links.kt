package dev.omalauncher.ui.chat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.chat.ChatConnector.Does
import dev.omalauncher.chat.ChatFace
import dev.omalauncher.chat.ChatLink
import dev.omalauncher.chat.ChatLinks
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface LinkScreen {
    data class One(
        val name: String,
    ) : LinkScreen

    data class Remove(
        val name: String,
    ) : LinkScreen

    data object Add : LinkScreen

    data object ByAddress : LinkScreen
}

/** Beside the page's title, so that nothing below moves. */
@Composable
internal fun LinksLooking(store: ChatStore) {
    if (!store.links.looking) return
    Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Pulse(Tone.working, 8)
        BasicText(stringResource(R.string.chat_links_checking), style = Small.copy(color = Tone.working))
    }
}

/** Those that need the user, or what it's about. */
@Composable
internal fun linksAbout(store: ChatStore): String {
    val closed = store.links.all.filter { it.state == ChatLink.State.Login }
    return if (closed.isEmpty()) stringResource(R.string.chat_links_about) else stringResource(R.string.chat_links_login_to, closed.joinToString(", ") { it.title })
}

/** Fork: the services Claude can look in and do things in. */
@Composable
internal fun Links(
    store: ChatStore,
    onScreen: (LinkScreen) -> Unit,
) {
    val links = store.links
    DisposableEffect(links) {
        links.open()
        onDispose { links.close() }
    }
    LifecycleResumeEffect(links) {
        links.back()
        onPauseOrDispose {}
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (links.all.isEmpty()) {
            Meaning(stringResource(if (links.looking) R.string.chat_links_looking else if (links.silent) R.string.chat_links_silent else R.string.chat_links_none))
        } else {
            if (links.silent) Meaning(stringResource(R.string.chat_links_silent))
            Group { for (link in links.all) key(link.name) { LinkRow(link) { onScreen(LinkScreen.One(link.name)) } } }
        }
        if (links.silent) Pills(Modifier.padding(horizontal = 4.dp)) { Pill(stringResource(R.string.chat_links_again)) { links.lookAgain() } }
        Group { Action(stringResource(R.string.chat_links_add), about = stringResource(R.string.chat_links_add_about)) { onScreen(LinkScreen.Add) } }
        if (ChatWho.Codex in store.there) Meaning(stringResource(R.string.chat_links_codex))
    }
}

@Composable
private fun LinkRow(
    link: ChatLink,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    LinkMark(link, 36)
    Column(Modifier.weight(1f)) {
        BasicText(link.title, style = Sans.copy(color = if (link.isOn) Palette.foreground else Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        // What's as it should be has no color: those that need a look are to be seen.
        if (link.state == ChatLink.State.On && link.does.isNotEmpty()) BasicText(inShort(link.does), style = Small, maxLines = 1, overflow = TextOverflow.Ellipsis) else LinkState(link.state)
    }
}

private val Small @Composable get() = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint)

@Composable
private fun LinkState(state: ChatLink.State) {
    val (color, words) =
        when (state) {
            ChatLink.State.On -> null to R.string.chat_link_on
            ChatLink.State.Connecting -> Tone.working to R.string.chat_link_connecting
            ChatLink.State.Login -> Tone.waiting to R.string.chat_link_login
            ChatLink.State.Failed -> Tone.bad to R.string.chat_link_failed
            ChatLink.State.Off -> null to R.string.chat_link_off
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (state == ChatLink.State.Connecting) Pulse(Tone.working, 8) else if (color != null) Spot(color)
        BasicText(stringResource(words), style = if (color == null) Small else Small.copy(color = color))
    }
}

@Composable
private fun does(of: Collection<Does>): String {
    val words = SHOWN.filter { it.first in of }.map { stringResource(it.second) }
    return words.joinToString(", ").replaceFirstChar { it.uppercase() }
}

/** What matters of it, on one line. */
@Composable
private fun inShort(of: Set<Does>): String {
    val some = of.mapTo(HashSet()) { if (it == Does.Find || it == Does.Look) Does.Look else if (it == Does.Send) it else Does.Edit }
    return if (some == setOf(Does.Look)) stringResource(R.string.chat_link_only_looks) else does(some)
}

private val READS = listOf(Does.Find to R.string.chat_link_finds, Does.Look to R.string.chat_link_looks)
private val CHANGES = listOf(Does.Create to R.string.chat_link_creates, Does.Save to R.string.chat_link_saves, Does.Edit to R.string.chat_link_edits, Does.Send to R.string.chat_link_sends, Does.Delete to R.string.chat_link_deletes)
private val SHOWN = READS + CHANGES

/** As the phone's app of the same service has it, so that it's known at once; a letter for one there's no app of. */
@Composable
private fun LinkMark(
    link: ChatLink,
    size: Int,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape((size * 0.28f).dp)
    val off = Modifier.alpha(if (link.isOn) 1f else 0.45f)
    if (link.title.startsWith("Claude")) return Box(off) { WhoMark(ChatWho.Claude, size, null) }
    val icon by produceState(icons[link.title], link.title) { if (value == null) value = withContext(Dispatchers.IO) { iconOf(context, link.title)?.also { icons[link.title] = it } } }
    icon?.let { return Image(it, null, off.size(size.dp).clip(shape)) }
    Box(off.size(size.dp).clip(shape).background(Color(ChatFace.COLORS[Math.floorMod(link.title.hashCode(), ChatFace.COLORS.size)])), contentAlignment = Alignment.Center) {
        BasicText(link.title.take(1).uppercase(), style = Sans.copy(fontSize = (size * 0.55f).sp, fontWeight = FontWeight.SemiBold, color = Color.White))
    }
}

private val icons = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

/** Whose names on the phone are in the phone's language, or not the service's. */
private val APPS =
    mapOf(
        "gmail" to "com.google.android.gm",
        "google calendar" to "com.google.android.calendar",
        "google drive" to "com.google.android.apps.docs",
        "google docs" to "com.google.android.apps.docs.editors.docs",
        "google sheets" to "com.google.android.apps.docs.editors.sheets",
        "google slides" to "com.google.android.apps.docs.editors.slides",
        "telegram" to "org.telegram.messenger",
        "notion" to "notion.id",
        "slack" to "com.Slack",
        "github" to "com.github.android",
    )

private fun iconOf(
    context: Context,
    title: String,
): ImageBitmap? {
    val pm = context.packageManager
    return runCatching {
        val known = APPS[title.lowercase()]?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() }
        val drawn = known ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL).firstOrNull { it.loadLabel(pm).toString().equals(title, ignoreCase = true) }?.loadIcon(pm)
        drawn?.let { icon ->
            val bitmap = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            // To its edges rather than in the phone's shape: here all have the same.
            val layers = (icon as? AdaptiveIconDrawable)?.let { listOfNotNull(it.background, it.foreground) }.orEmpty()
            val more = if (layers.isEmpty()) 0 else ICON / 4
            for (layer in layers.ifEmpty { listOf(icon) }) {
                layer.setBounds(-more, -more, ICON + more, ICON + more)
                layer.draw(canvas)
            }
            bitmap.asImageBitmap()
        }
    }.getOrNull()
}

private const val ICON = 144

@Composable
internal fun LinkSheet(
    store: ChatStore,
    screen: LinkScreen,
    onScreen: (LinkScreen) -> Unit,
    onDismiss: () -> Unit,
) {
    key(screen) {
        val links = store.links
        val context = LocalContext.current

        fun browse(url: String) {
            if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) toast(context, R.string.chat_link_no_browser)
        }

        fun account() {
            links.goToAccount()
            browse(ChatLinks.ACCOUNT_PAGE)
            onDismiss()
        }
        when (screen) {
            is LinkScreen.One -> links.all.firstOrNull { it.name == screen.name }?.let { link -> Sheet(link.title, onDismiss) { One(store, link, ::browse, ::account) { onScreen(LinkScreen.Remove(link.name)) } } }
            is LinkScreen.Remove -> links.all.firstOrNull { it.name == screen.name }?.let { link ->
                Sheet(stringResource(R.string.chat_link_remove_ask, link.title), onDismiss) {
                    Meaning(stringResource(R.string.chat_link_remove_about))
                    Pills(Modifier.padding(top = 10.dp)) {
                        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
                        Pill(stringResource(R.string.chat_delete), filled = true, color = Tone.bad) {
                            onDismiss()
                            links.remove(link) { wrong -> if (wrong != null) toast(context, R.string.chat_link_not_removed) }
                        }
                    }
                }
            }
            LinkScreen.Add ->
                Sheet(stringResource(R.string.chat_links_add), onDismiss) {
                    Action(stringResource(R.string.chat_link_catalog), about = stringResource(R.string.chat_link_catalog_about)) { account() }
                    Action(stringResource(R.string.chat_link_address), about = stringResource(R.string.chat_link_address_about)) { onScreen(LinkScreen.ByAddress) }
                }
            LinkScreen.ByAddress -> ByAddress(links, onDismiss)
        }
    }
}

@Composable
private fun One(
    store: ChatStore,
    link: ChatLink,
    browse: (String) -> Unit,
    account: () -> Unit,
    onRemove: () -> Unit,
) {
    val links = store.links
    val context = LocalContext.current
    var opening by remember { mutableStateOf(false) }
    Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LinkMark(link, 44)
        Column {
            LinkState(link.state)
            if (link.address.isNotEmpty()) BasicText(link.address, style = Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    when (link.state) {
        ChatLink.State.Login -> {
            Meaning(stringResource(R.string.chat_link_login_about))
            Pills(Modifier.padding(vertical = 6.dp)) {
                Pill(stringResource(R.string.chat_login), filled = true, enabled = links.ready && !opening) {
                    opening = true
                    links.login(link) { url ->
                        opening = false
                        if (url != null) browse(url) else toast(context, R.string.chat_link_no_login)
                    }
                }
            }
        }
        ChatLink.State.Failed -> {
            Meaning(stringResource(if (link.from == ChatLink.From.Phone && '.' !in link.address) R.string.chat_link_failed_program else R.string.chat_link_failed_about))
            Pills(Modifier.padding(vertical = 6.dp)) { Pill(stringResource(R.string.chat_link_again), filled = true) { links.reconnect(link) } }
        }
        else -> {}
    }
    Switch(stringResource(R.string.chat_link_use), link.isOn, stringResource(R.string.chat_link_use_about)) { on -> links.turn(link, on) { done -> if (!done) toast(context, R.string.chat_set_failed) } }
    val reads = link.does.filter { does -> READS.any { it.first == does } }
    val changes = link.does - reads.toSet()
    if (reads.isNotEmpty()) Can(stringResource(R.string.chat_link_reads), does(reads))
    if (changes.isNotEmpty()) Can(stringResource(R.string.chat_link_changes), does(changes))
    when (link.from) {
        ChatLink.From.Account -> Action(stringResource(R.string.chat_link_manage), about = stringResource(R.string.chat_link_manage_about), onClick = account)
        ChatLink.From.Phone -> Action(stringResource(R.string.chat_delete), Palette.red, onClick = onRemove)
        ChatLink.From.Other -> {}
    }
}

@Composable
private fun Can(
    title: String,
    what: String,
) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 8.dp)) {
    BasicText(title, style = Sans)
    BasicText(what, style = Small)
}

@Composable
private fun ByAddress(
    links: ChatLinks,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_link_address), onDismiss) {
    val url = rememberTextFieldState()
    val key = rememberTextFieldState()
    var adding by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val field = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(url, "https://mcp.example.com/mcp", field, lines = 1, plain = true)
        Field(key, stringResource(R.string.chat_link_key), field, lines = 1, plain = true)
    }
    Box(Modifier.padding(top = 10.dp)) { Meaning(stringResource(R.string.chat_link_trust)) }
    wrong?.let { BasicText(stringResource(R.string.chat_link_not_added, it), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Tone.bad)) }
    Pills(Modifier.padding(top = 10.dp)) {
        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
        Pill(stringResource(R.string.chat_link_add), filled = true, enabled = !adding && ChatLink.addressOf(url.text.toString()) != null) {
            adding = true
            wrong = null
            links.add(url.text.toString(), key.text.toString()) {
                adding = false
                wrong = it
                if (it == null) onDismiss()
            }
        }
    }
}
