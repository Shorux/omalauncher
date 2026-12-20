package dev.omalauncher.ui.home

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.apps.OfferedShortcut
import dev.omalauncher.apps.shortcutMenu
import dev.omalauncher.ui.HoldIcons
import dev.omalauncher.ui.HoldRow
import dev.omalauncher.ui.HoldTail
import dev.omalauncher.ui.HoldTailHeight
import dev.omalauncher.ui.Icons
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.holdCard
import dev.omalauncher.ui.holdsKeys
import dev.omalauncher.SettingsPage
import dev.omalauncher.ui.tailInset
import dev.omalauncher.widgets.AgentCommand
import dev.omalauncher.widgets.AndroidWidget
import dev.omalauncher.widgets.AppWidgets
import dev.omalauncher.widgets.Folder
import dev.omalauncher.widgets.HomeItem
import dev.omalauncher.widgets.Shortcut
import dev.omalauncher.widgets.WidgetItem
import dev.omalauncher.widgets.app
import dev.omalauncher.widgets.editWidgetCommand
import dev.omalauncher.widgets.lang.OwlKind
import dev.omalauncher.widgets.newOwlCommand
import kotlin.math.roundToInt

/** Fork: a tile held on home, [at] in the window; [token] is new each time it's picked. */
internal class Hold(
    val item: HomeItem,
    val at: Rect,
    val token: Any,
)

/** Says where the selected tile is, for [HoldMenu], which is drawn over the dock and the prompt bar too. */
@Composable
internal fun HoldAnchor(
    item: HomeItem,
    placed: Modifier,
    state: LauncherState,
) {
    var at by remember(item.key) { mutableStateOf<Rect?>(null) }
    val token = remember(item.key) { Any() }
    Box(placed.onGloballyPositioned { at = Rect(it.positionInWindow(), it.size.toSize()) })
    val rect = at ?: return
    DisposableEffect(item, rect) {
        val hold = Hold(item, rect, token)
        state.hold = hold
        onDispose { if (state.hold === hold) state.hold = null }
    }
}

private class HoldAction(
    val icon: Painter,
    val label: String,
    val danger: Boolean = false,
    val run: () -> Unit,
)

@Composable
internal fun HoldMenu(
    runtime: Runtime,
    state: LauncherState,
) {
    val now = state.hold
    var kept by remember { mutableStateOf<Hold?>(null) }
    LaunchedEffect(now) { if (now != null) kept = now }
    val hold = now ?: kept ?: return
    val item = hold.item
    val app = (item as? Shortcut)?.component?.let { runtime.androidApps.pinned(it, item.profile) }
    val (menu, offered) =
        offeredShortcuts(hold.token) { app?.let { shortcutMenu(runtime, it, page = { item.page }, onOpen = { state.closeFolder() }) } }
    // Whole at once: the shortcuts take a moment to load.
    val up = now != null && offered != null
    val there = remember(hold.token) { Animatable(0f) }
    LaunchedEffect(there, up) {
        if (up) {
            there.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 620f))
        } else if (now == null) {
            there.animateTo(0f, tween(110))
            kept = null
        }
    }
    val shown by remember(there) { derivedStateOf { there.value > 0.001f } }
    if (!up && !shown) return
    val actions = holdActions(runtime, state, item)
    fun done(then: () -> Unit) {
        if (state.hold == null) return
        state.editing = null
        then()
    }
    val density = LocalDensity.current
    HoldCards(
        at = hold.at.let { if (item is Shortcut || item is Folder) iconIn(it, with(density) { 64.dp.toPx() }) else it },
        // A widget has its frame, with a handle where the tail would point.
        tail = item is Shortcut || item is Folder,
        there = { there.value },
        near = if (menu == null || offered.isNullOrEmpty()) null else { { for (s in offered) HoldShortcut(s, { done { menu.open(s) } }, { done { menu.pin(s) } }) } },
    ) {
        for (a in actions) HoldRow(a.icon, a.label, if (a.danger) Palette.red else Palette.foreground) { done(a.run) }
    }
}

/** The icon's own square, in the middle of its cell, so the tail reaches the icon. */
private fun iconIn(
    cell: Rect,
    icon: Float,
): Rect {
    if (!LauncherStyle.bareAppIcons) return cell
    val side = minOf(icon, cell.width, cell.height)
    return Rect(cell.center - Offset(side / 2f, side / 2f), Size(side, side))
}

@Composable
private fun HoldShortcut(
    s: OfferedShortcut,
    onOpen: () -> Unit,
    onPin: () -> Unit,
) {
    val pin = stringResource(R.string.fork_hold_pin, s.label)
    HoldRow(
        null,
        s.label,
        lead = { ShortcutIcon(s) },
        trail = {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onPin).semantics { contentDescription = pin },
                contentAlignment = Alignment.Center,
            ) { Image(Icons.Plus, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Palette.accent)) }
        },
        onClick = onOpen,
    )
}

@Composable
private fun holdActions(
    runtime: Runtime,
    state: LauncherState,
    item: HomeItem,
): List<HoldAction> {
    val engine = runtime.widgets
    val context = LocalContext.current
    val list = ArrayList<HoldAction>()
    val spec = if (item is WidgetItem) item.spec else (item as? Shortcut)?.owl?.let(engine.specs::app)
    if (spec != null) {
        list += HoldAction(rememberVectorPainter(HoldIcons.Edit), stringResource(R.string.fork_hold_edit)) { state.withAgent(runtime, "Edit ${spec.name}") { editWidgetCommand(it, spec) } }
        if (runtime.voice.canTalk) list += HoldAction(rememberVectorPainter(HoldIcons.Mic), stringResource(R.string.fork_hold_voice)) { runtime.editByVoice(spec) }
        if (!engine.isAgentWidget(spec)) list += HoldAction(rememberVectorPainter(HoldIcons.Share), stringResource(R.string.fork_hold_share)) { state.sharing = spec }
    }
    val app = (item as? Shortcut)?.component?.let { runtime.androidApps.pinned(it, item.profile) }
    if (app != null) {
        list += HoldAction(rememberVectorPainter(HoldIcons.Info), stringResource(R.string.fork_hold_info)) { runtime.androidApps.openInfo(app) }
        if (AppWidgets.offers(app.component.packageName)) {
            list +=
                HoldAction(rememberVectorPainter(HoldIcons.Widgets), stringResource(R.string.fork_widgets_title)) {
                    engine.appWidgets.only = app.component.packageName
                    engine.appWidgets.picking = item.page
                }
        }
    }
    if (item is AndroidWidget && engine.appWidgets.reconfigurable(item.id)) {
        list += HoldAction(Icons.Gear, stringResource(R.string.fork_hold_widget_settings)) { context.activity()?.let { engine.appWidgets.reconfigure(it, item.id) } }
    }
    if (item is Folder) list += HoldAction(rememberVectorPainter(HoldIcons.Edit), stringResource(R.string.fork_hold_rename)) { state.nameFolder(item.key) }
    list +=
        HoldAction(Icons.Close, stringResource(if (item is Folder) R.string.fork_hold_remove_folder else R.string.fork_hold_remove), danger = item is Folder) {
            when (item) {
                is WidgetItem -> engine.removeWidget(item.spec)
                is Shortcut, is Folder -> engine.shortcuts.remove(item.key)
                is AndroidWidget -> engine.appWidgets.remove(item.key)
            }
            engine.layout.remove(item.key)
        }
    // Android asks to confirm.
    if (app != null && !app.system) list += HoldAction(rememberVectorPainter(HoldIcons.Delete), stringResource(R.string.fork_hold_uninstall), danger = true) { runtime.androidApps.uninstall(app) }
    return list
}

private tailrec fun Context.activity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

/** Home's own menu, where an empty place was held. */
@Composable
internal fun HoldHomeMenu(
    runtime: Runtime,
    state: LauncherState,
) {
    val open = state.homeMenuOpen
    val there = remember { Animatable(0f) }
    LaunchedEffect(open) { if (open) there.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 620f)) else there.animateTo(0f, tween(110)) }
    val shown by remember { derivedStateOf { there.value > 0.001f } }
    if (!open && !shown) return
    val at = remember(open) { if (open) state.pressedAt else null }
    var last by remember { mutableStateOf(state.pressedAt) }
    LaunchedEffect(at) { if (at != null) last = at }
    val agent = runtime.agents.default
    val linux = linuxPhase(runtime) == LinuxPhase.Installed
    fun done(then: () -> Unit) {
        if (!state.homeMenuOpen) return
        state.homeMenuOpen = false
        then()
    }
    if (open) Box(Modifier.fillMaxSize().pointerInput(state) { detectTapGestures(onPress = { state.homeMenuOpen = false }) })
    HoldCards(
        at = Rect(at ?: last, Size(1f, 1f)),
        tail = false,
        there = { there.value },
        near = {
            BasicText(
                agent?.let { stringResource(R.string.fork_hold_create_with, it.name) } ?: stringResource(R.string.fork_hold_create),
                Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
                style = Mono.copy(color = Palette.muted, fontSize = TextSize.Body),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val make = { label: String, command: (String) -> AgentCommand ->
                    done { if (linux) state.withAgent(runtime, "New $label", command) else state.show(SettingsPage.Linux) }
                }
                HoldMake(HoldIcons.Widgets, stringResource(R.string.fork_hold_widget), Modifier.weight(1f)) { make("widget") { newOwlCommand(it, OwlKind.Widget) } }
                HoldMake(HoldIcons.Apps, stringResource(R.string.fork_hold_app), Modifier.weight(1f)) { make("app") { newOwlCommand(it, OwlKind.App) } }
                HoldMake(HoldIcons.Panel, stringResource(R.string.fork_hold_panel), Modifier.weight(1f)) { make("panel") { newOwlCommand(it, OwlKind.Panel) } }
            }
        },
    ) {
        HoldRow(HoldIcons.Phone, stringResource(R.string.fork_hold_android_widgets)) { done { runtime.widgets.appWidgets.picking = state.currentPage } }
        HoldRow(HoldIcons.Bag, stringResource(R.string.fork_hold_store)) { done { state.show(SettingsPage.Store) } }
        HoldRow(HoldIcons.Palette, stringResource(R.string.fork_hold_theme)) { done { state.show(SettingsPage.Style) } }
        HoldRow(
            Icons.Gear,
            stringResource(R.string.fork_hold_settings),
            trail = { if ((runtime.updates.pending?.count ?: 0) > 0) Box(Modifier.padding(end = 18.dp).size(8.dp).background(Palette.red, CircleShape)) },
        ) { done { state.show() } }
    }
}

@Composable
private fun HoldMake(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(LauncherStyle.shape(13.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.accent))
        BasicText(label, style = Mono.copy(fontSize = TextSize.Body), maxLines = 1)
    }
}

/**
 * Two cards beside [at] (in the window), above it where they fit: [near] lies next to it, [far] beyond. They grow out of
 * the tail's tip.
 */
@Composable
private fun HoldCards(
    at: Rect,
    tail: Boolean,
    there: () -> Float,
    near: (@Composable () -> Unit)?,
    far: @Composable () -> Unit,
) {
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    var origin by remember { mutableStateOf(Offset.Zero) }
    val card = @Composable { content: @Composable () -> Unit ->
        Column(
            Modifier
                .holdCard()
                .pointerInput(Unit) { detectTapGestures {} }
                .verticalScroll(rememberScrollState())
                .padding(4.dp),
        ) { content() }
    }
    Layout(
        contents = listOf({ card(far) }, { if (near != null) card(near) }, { HoldTail(down = true) }, { HoldTail(down = false) }),
        modifier = Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }.holdsKeys(enters = false),
    ) { (farPart, nearPart, downTail, upTail), constraints ->
        val margin = 12.dp.roundToPx()
        val between = 4.dp.roundToPx()
        // Over the card's line.
        val lap = 1.5.dp.roundToPx()
        val gap = if (tail) (HoldTailHeight + 3.dp).roundToPx() else 14.dp.roundToPx()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val top = bars.getTop(this) + 4.dp.roundToPx()
        val bottom = height - bars.getBottom(this) - 4.dp.roundToPx()
        val rect = at.translate(-origin.x, -origin.y)
        val parts = farPart + nearPart
        val w = parts.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(216.dp.roundToPx(), 300.dp.roundToPx()).coerceAtMost(width - 2 * margin)
        val wanted = parts.sumOf { it.maxIntrinsicHeight(w) } + (parts.size - 1) * between
        val over = rect.top.roundToInt() - gap - top
        val under = bottom - rect.bottom.roundToInt() - gap
        // A widget nearly as tall as the screen leaves no room beside it.
        val inside = maxOf(over, under) < minOf(wanted, 200.dp.roundToPx())
        val above = wanted <= over || over >= under
        val room = if (inside) bottom - top else if (above) over else under
        fun fit(h: Int) = Constraints(minWidth = w, maxWidth = w, maxHeight = h.coerceAtLeast(0))
        val nearCard: Placeable? = nearPart.firstOrNull()?.measure(fit(room))
        val farCard = farPart.first().measure(fit(room - (nearCard?.let { it.height + between } ?: 0)))
        val h = farCard.height + (nearCard?.let { it.height + between } ?: 0)
        val x = (rect.center.x - w / 2f).roundToInt().coerceIn(margin, width - margin - w)
        val y =
            when {
                inside -> (rect.center.y - h / 2f).roundToInt().coerceIn(top, maxOf(top, bottom - h))
                above -> rect.top.roundToInt() - gap - h
                else -> rect.bottom.roundToInt() + gap
            }
        val inset = tailInset()
        val tipX = rect.center.x.coerceIn(x + inset, x + w - inset)
        val tipY =
            when {
                inside -> rect.center.y
                above -> rect.top - 3.dp.toPx()
                else -> rect.bottom + 3.dp.toPx()
            }
        val tailMark = (if (above) downTail else upTail).first().measure(Constraints())

        fun Placeable.PlacementScope.put(
            p: Placeable,
            px: Int,
            py: Int,
        ) = p.placeWithLayer(px, py) {
            val t = there()
            alpha = (t * 1.6f).coerceIn(0f, 1f)
            scaleX = 0.8f + 0.2f * t
            scaleY = scaleX
            transformOrigin = TransformOrigin((tipX - px) / p.width.coerceAtLeast(1), (tipY - py) / p.height.coerceAtLeast(1))
        }
        layout(width, height) {
            val nearFirst = !above && !inside
            put(farCard, x, if (nearFirst && nearCard != null) y + nearCard.height + between else y)
            if (nearCard != null) put(nearCard, x, if (nearFirst) y else y + farCard.height + between)
            if (tail && !inside) put(tailMark, (tipX - tailMark.width / 2f).roundToInt(), if (above) y + h - lap else y - tailMark.height + lap)
        }
    }
}
