package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatDevice
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Fork: the drawer of the main screens, after the Claude app's: it slides out over the screen, which goes back a little,
 * gets round corners and darkens. It moves as a [Sheet] does, and Compose finishes the motion at once where Android's animations are turned off.
 */
@Stable
internal class Drawer(
    private val scope: CoroutineScope,
) {
    /** 0 is away, 1 is all of it. */
    val at = Animatable(0f)

    var open by mutableStateOf(false)
        private set

    val shown by derivedStateOf { open || at.value > 0f }

    /** [speed] in drawers a second. */
    fun to(
        open: Boolean,
        speed: Float = 0f,
    ) {
        this.open = open
        scope.launch { at.animateTo(if (open) 1f else 0f, spring(Spring.DampingRatioNoBouncy, 380f, 0.0005f), speed) }
    }

    fun drag(by: Float) {
        scope.launch { at.snapTo((at.value + by).coerceIn(0f, 1f)) }
    }

    fun letGo(speed: Float) = to(if (speed > FAST) true else if (speed < -FAST) false else at.value > 0.5f, speed)

    private companion object {
        const val FAST = 1f
    }
}

@Composable
internal fun rememberDrawer(): Drawer {
    val scope = rememberCoroutineScope()
    return remember { Drawer(scope) }
}

/** [inside] slides out over [content] from a drag to the end anywhere on it, as Android keeps the edge itself for going back. */
@Composable
internal fun DrawerHost(
    drawer: Drawer,
    enabled: Boolean,
    inside: @Composable () -> Unit,
    content: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = minOf(maxWidth - 56.dp, 360.dp)
    val px = with(LocalDensity.current) { wide.toPx() }
    val on = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val shown = drawer.shown
    val drag = rememberDraggableState { drawer.drag(on * it / px) }
    Box(Modifier.fillMaxSize().draggable(drag, Orientation.Horizontal, enabled = enabled || shown, onDragStopped = { drawer.letGo(on * it / px) })) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (shown) Modifier.background(Color.Black).clearAndSetSemantics {} else Modifier)
                .graphicsLayer {
                    val p = drawer.at.value
                    if (p > 0f) {
                        scaleX = 1f - 0.07f * p
                        scaleY = 1f - 0.07f * p
                        shape = RoundedCornerShape((28 * p).dp)
                        clip = true
                    }
                }.background(Palette.background),
        ) { content() }
        if (shown) {
            val close = stringResource(R.string.chat_drawer_close)
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = 0.6f * drawer.at.value) }
                    .clickable(interactionSource = null, indication = null, role = Role.Button) { drawer.to(false) }
                    .semantics { contentDescription = close },
            )
            val name = stringResource(R.string.chat_drawer)
            val shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
            Box(
                Modifier
                    .width(wide)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = on * (drawer.at.value - 1f) * size.width }
                    .clip(shape)
                    .background(Palette.background)
                    .border(1.dp, Palette.foreground.copy(alpha = 0.14f), shape)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .semantics { paneTitle = name },
            ) { inside() }
            PredictiveBackHandler(drawer.open) { events ->
                try {
                    // It gives way a little under the finger, and goes when that's let go.
                    events.collect { drawer.at.snapTo(1f - 0.2f * it.progress) }
                    drawer.to(false)
                } catch (e: CancellationException) {
                    drawer.to(true)
                    throw e
                }
            }
        }
    }
}

/** All of it is there before the drawer is out whole, and while the back gesture holds it. */
private fun Modifier.comes(
    i: Int,
    out: () -> Float,
) = graphicsLayer { alpha = ((out() - 0.25f - 0.03f * i.coerceAtMost(RECENT + 1)) / 0.3f).coerceIn(0f, 1f) }

private const val RECENT = 6
private const val RECENT_MORE = 12

@Composable
internal fun DrawerInside(
    store: ChatStore,
    /** How far it's out: what's in it comes one after another. */
    out: () -> Float = { 1f },
    onChat: (SavedChat) -> Unit,
    onView: () -> Unit,
    onPlans: () -> Unit,
    onComputers: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onNew: () -> Unit,
) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
    val past = store.schedule.past
    val view = store.view
    val chats = store.saved.filter { it.id !in past && (!view.unreadOnly || it.id in store.unread) && (view.who == null || store.whoOf(it.id) == view.who) }.sortedByDescending { it.at }
    var most by remember { mutableIntStateOf(RECENT) }
    BasicText(stringResource(R.string.chat_app), Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 14.dp).semantics { heading() }, style = Serif.copy(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        item(key = "recent") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Quiet(stringResource(R.string.chat_drawer_recent), Modifier.weight(1f))
                IconButton(ChatIcons.Filter, stringResource(R.string.chat_view), CircleShape, dot = view.filters, color = Faint, background = Color.Transparent, onClick = onView)
            }
        }
        if (store.listed && chats.isEmpty()) item(key = "none") { EmptyNote(stringResource(if (view.unreadOnly) R.string.chat_no_unread else R.string.chat_none), null) }
        itemsIndexed(chats.take(most), key = { _, it -> it.id }) { i, chat -> Box(Modifier.comes(i, out)) { RecentChat(store, chat) { onChat(chat) } } }
        if (chats.size > most) {
            item(key = "more") {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { most += RECENT_MORE }.heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    BasicText(stringResource(R.string.chat_drawer_more), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Faint))
                }
            }
        }
        item(key = "else") { Quiet(stringResource(R.string.chat_drawer_else), Modifier.padding(top = 20.dp, bottom = 4.dp)) }
        item(key = "plans") { Box(Modifier.comes(RECENT, out)) { Way(ChatIcons.Clock, stringResource(R.string.chat_scheduled), onPlans) } }
        item(key = "computers") { Box(Modifier.comes(RECENT + 1, out)) { Way(ChatIcons.Laptop, stringResource(R.string.chat_computers), onComputers) } }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(ChatIcons.Gear, stringResource(R.string.chat_set), CircleShape, onClick = onSettings)
        Box(
            Modifier.weight(1f).clip(CircleShape).background(Container).clickable(role = Role.Button, onClick = onSearch).heightIn(min = 48.dp).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) { BasicText(stringResource(R.string.chat_drawer_find), style = Sans.copy(fontSize = held(16, 1.4f), lineHeight = held(23, 1.4f), color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        IconButton(ChatIcons.Compose, stringResource(R.string.chat_new), CircleShape, color = Palette.background, background = Palette.foreground, onClick = onNew)
    }
}

/** What a part of a list is called, quieter than what's in it. */
@Composable
internal fun Quiet(
    text: String,
    modifier: Modifier = Modifier,
) = BasicText(text, modifier.padding(horizontal = 12.dp).semantics { heading() }, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))

@Composable
private fun Way(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.foreground))
    BasicText(text, Modifier.padding(vertical = 6.dp), style = Sans.copy(fontSize = held(16, 1.6f), lineHeight = held(23, 1.6f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RecentChat(
    store: ChatStore,
    chat: SavedChat,
    onClick: () -> Unit,
) {
    val session = store.open.firstOrNull { it.id == chat.id }
    val waits = session != null && session.asks.isNotEmpty()
    val works = !waits && (session?.busy == true || chat.id in store.elsewhere)
    val unread = chat.id in store.unread
    val state = if (waits) stringResource(R.string.chat_waits) else if (works) stringResource(R.string.chat_elsewhere).takeIf { session?.busy != true } ?: doing(session!!) else if (unread) stringResource(R.string.chat_unread) else null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).semantics { if (state != null) stateDescription = state }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(chat.title.ifEmpty { stringResource(R.string.chat_new) }, Modifier.weight(1f), style = Sans.copy(fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (waits) Spot(Tone.waiting) else if (works) Pulse(size = 8) else if (unread) Spot(Tone.good)
        val device = store.devices.of(chat.cwd)
        when {
            store.schedule.kept.values.any { chat.id in it.chats } -> Kind(ChatIcons.Clock, stringResource(R.string.chat_scheduled))
            device != null -> Kind(ChatIcons.Laptop, stringResource(R.string.chat_on_device, device.name))
            else -> Kind(ChatIcons.Phone, stringResource(R.string.chat_kind_phone))
        }
    }
}

@Composable
private fun Kind(
    icon: ImageVector,
    about: String,
) = Image(icon, about, Modifier.size(18.dp), colorFilter = ColorFilter.tint(Faint))

/** The user's computers with Claude on them; one of them shows its chats. */
@Composable
internal fun Computers(
    store: ChatStore,
    onChats: (ChatDevice) -> Unit,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_computers), onDismiss) {
    val all = store.devices.all
    var asked by remember { mutableStateOf<String?>(null) }
    if (all.isEmpty()) Meaning(stringResource(R.string.chat_computers_none))
    for (d in all) {
        val about =
            when {
                asked == d.ssh -> stringResource(R.string.chat_computer_looking)
                d.home.isEmpty() -> stringResource(R.string.chat_computer_new)
                d.heard && d.running.isNotEmpty() -> stringResource(R.string.chat_computer_works)
                d.heard -> stringResource(R.string.chat_computer_heard)
                d.ok > 0 -> stringResource(R.string.chat_computer_was, DateUtils.getRelativeTimeSpanString(d.ok * 1000).toString().replaceFirstChar { it.lowercase() })
                else -> null
            }
        val context = LocalContext.current
        val missed = stringResource(if (d.vpn.isNotEmpty()) R.string.chat_device_unreached_vpn else R.string.chat_device_unreached, d.name)
        Action(d.name, icon = ChatIcons.Laptop, about = about) {
            if (d.home.isNotEmpty()) {
                onChats(d)
            } else if (asked == null) {
                asked = d.ssh
                store.devices.learn(d) { got ->
                    asked = null
                    if (got == null) android.widget.Toast.makeText(context, missed, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
