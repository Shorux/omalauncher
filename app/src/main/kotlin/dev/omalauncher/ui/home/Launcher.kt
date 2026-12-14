package dev.omalauncher.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import dev.omalauncher.linux.ComputerLink
import dev.omalauncher.ui.settings.LinkComputerScreen
import dev.omalauncher.Runtime
import dev.omalauncher.theme.Style
import dev.omalauncher.theme.StyleStore
import dev.omalauncher.widgets.HomeStore
import dev.omalauncher.widgets.checkSecretsCommand
import dev.omalauncher.widgets.editWidgetCommand
import dev.omalauncher.widgets.publishWidgetCommand
import dev.omalauncher.widgets.reviewSharedWidgetCommand
import dev.omalauncher.widgets.render.Backdrop
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.omalauncher.R
import dev.omalauncher.widgets.render.LocalBackdrop
import dev.omalauncher.widgets.render.LocalHomeCovered
import dev.omalauncher.widgets.render.LocalInputFocus
import dev.omalauncher.widgets.render.LocalMenuOpened
import dev.omalauncher.ui.EdgeGap
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.LeftToRight
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.PanelGap
import dev.omalauncher.ui.ReadingWidth
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.frame
import dev.omalauncher.ui.holdsKeys
import dev.omalauncher.ui.keysRoot
import dev.omalauncher.ui.setup.FirstScreens
import dev.omalauncher.ui.store.ShareWidgetScreen
import dev.omalauncher.ui.store.SharedWidgetScreen
import dev.omalauncher.ui.wallpaperCrop

@Composable
fun LauncherRoot(
    runtime: Runtime,
    state: LauncherState,
) {
    state.bindScope()
    val ready = runtime.launcherReady
    // With our live wallpaper active the window is transparent and Android draws the wallpaper behind it.
    val showOwnBackground = !ready || !runtime.themes.liveWallpaperActive && runtime.themes.wallpaper == null
    Box(
        Modifier
            .fillMaxSize()
            .then(if (showOwnBackground) Modifier.background(Palette.background) else Modifier)
            .keysRoot(),
    ) {
        if (ready) DesktopScreen(runtime, state) else FirstScreens(runtime)
    }
}

@Composable
private fun DesktopScreen(
    runtime: Runtime,
    state: LauncherState,
) {
    val context = LocalContext.current
    BackHandler {
        when {
            state.shared != null -> state.shared = null
            state.sharing != null -> state.sharing = null
            runtime.widgets.openScreen != null -> runtime.widgets.openScreen = null
            state.pulled != null -> state.closePull()
            else -> state.close()
        }
    }

    if (!runtime.themes.liveWallpaperActive) {
        runtime.themes.wallpaper?.let { bmp ->
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                val src = wallpaperCrop(bmp.width, bmp.height, size.width.toInt(), size.height.toInt(), state.wallpaperOffset)
                drawImage(
                    bmp,
                    srcOffset = IntOffset(src.left, src.top),
                    srcSize = IntSize(src.width(), src.height()),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
    if (!state.faceShowing) SystemBarFrames()
    val covered = remember(state) { { state.homeCovered || runtime.widgets.openScreen != null } }
    val backdrop = remember(runtime, state) { Backdrop({ runtime.themes.background }, { state.wallpaperOffset }) }
    CompositionLocalProvider(LocalHomeCovered provides covered, LocalBackdrop provides backdrop) {
        // Fork: home blurs behind the drawer as it opens, as on Android 12 and later.
        HomeScreen(
            runtime,
            state,
            Modifier.fillMaxSize().graphicsLayer {
                blurBy(28.dp * state.drawer.value.coerceIn(0f, 1f))
            },
        )
    }

    val panelShown by remember(state) { derivedStateOf { state.drawer.value > 0.01f } }
    val drawerOpen by remember(state) { derivedStateOf { state.drawer.value >= 0.99f } }
    LaunchedEffect(panelShown) { if (!panelShown) state.query = "" }

    fun launch(hit: AppHit) {
        val staysUntilCovered = hit is AppHit.Linux && runtime.opensBuiltInTerminal(hit.app)
        if (!hit.opensAnimated && !staysUntilCovered) {
            state.query = ""
            state.closeNow()
        }
        hit.open(runtime)
    }

    val handlers =
        remember(runtime, state, context) {
            AppHandlers(
                launch = ::launch,
                pin = { hit ->
                    when (hit) {
                        is AppHit.Linux -> runtime.widgets.shortcuts.addLinux(hit.app, state.currentPage)
                        is AppHit.Android -> runtime.widgets.shortcuts.addAndroid(hit.app, state.currentPage)
                        is AppHit.Shortcut -> runtime.widgets.shortcuts.addAndroidShortcut(hit.shortcut, state.currentPage)
                        is AppHit.Owl -> runtime.widgets.shortcuts.addOwl(hit.spec, state.currentPage)
                        is AppHit.Store -> runtime.widgets.shortcuts.addStore(hit.label, state.currentPage)
                    }
                    state.close()
                },
                info = { app ->
                    state.closeNow()
                    runtime.androidApps.openInfo(app)
                },
                uninstall = { app -> runtime.androidApps.uninstall(app) },
                uninstallLinux = { app, removal -> state.uninstalling = app to removal },
                remove = { shortcut ->
                    runtime.androidApps.remove(shortcut)
                    runtime.widgets.shortcuts.removeAndroidShortcut(shortcut)
                },
                shortcuts = { app -> shortcutMenu(runtime, app, page = { state.currentPage }, onOpen = state::closeNow, onPinned = state::close) },
                edit = { spec ->
                    if (!runtime.builtInTerminal) state.closeNow()
                    state.withAgent(runtime, "Edit ${spec.name}") { editWidgetCommand(it, spec) }
                },
                voice = { spec ->
                    state.closeNow()
                    runtime.editByVoice(spec)
                },
                share = { spec ->
                    state.closeNow()
                    state.sharing = spec
                },
                removeOwl = { spec -> runtime.widgets.removeWidget(spec) },
                widgets = { app ->
                    state.close()
                    runtime.widgets.appWidgets.only = app.component.packageName
                    runtime.widgets.appWidgets.picking = state.currentPage
                },
            )
        }

    LaunchedEffect(state) { runtime.linuxWindowShown.collect { state.closeNow() } }
    LaunchedEffect(handlers) { runtime.widgets.appHandlers = handlers }

    val drawer = runtime.widgets.drawerPanel()
    val shownPanels by remember(state, drawer) {
        derivedStateOf { setOfNotNull(drawer?.takeIf { state.drawer.value > 0f }, state.pulled?.takeIf { state.pull.value > 0f }) }
    }
    LaunchedEffect(shownPanels) { runtime.widgets.shownPanels = shownPanels }
    LaunchedEffect(state) {
        runtime.widgets.panelCloses.collect { name ->
            if (name == state.pulled) state.closePull() else if (name == runtime.widgets.drawerPanel()) state.close()
        }
    }

    // Fork: the dock is its own layer under the drawer, pinned above the bar's resting place: it doesn't rise with the
    // keyboard, and the drawer slides over it and covers it instead of stopping above it.
    if (LauncherStyle.recentApps && homeSide() == null && (!runtime.terminals.typing || runtime.terminals.keyboardLeaving)) {
        val dockLocked = runtime.terminals.locked
        val barRoom = with(LocalDensity.current) { state.barHeight.toDp() }
        Box(
            Modifier
                .fillMaxSize()
                .safePadding()
                .padding(bottom = barRoom),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(Modifier.graphicsLayer {
                if (!panelShown) translationX = state.barShift() * size.width
                alpha = state.besideFolder()
                // Fork: the dock blurs behind the drawer, and under an open folder, with the rest of home.
                blurBy(maxOf(28.dp * state.drawer.value.coerceIn(0f, 1f), FOLDER_BLUR * state.folderShown().coerceIn(0f, 1f)))
            }) {
                CompositionLocalProvider(LocalBackdrop provides backdrop) {
                    // Compose's focus search doesn't go between the strip and home's tiles.
                    RecentStrip(
                        runtime,
                        Modifier
                            .closesFolder(state)
                            .homeSwipe(runtime, state, enabled = !dockLocked)
                            .lockedTaps(dockLocked)
                            .focusRequester(state.stripEntry)
                            .focusGroup(),
                        home = state.homeEntry,
                    )
                }
            }
        }
    }

    if (panelShown) {
        val opacity = drawer?.let { runtime.widgets.panelInstance(it)?.second?.panelOpacity() } ?: 0.97f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = state.drawer.value.coerceAtMost(1f)
                    // A full-screen offscreen buffer each frame of the slide was most of a slow tablet's GPU time.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .background(Palette.background.copy(alpha = opacity))
                .focusProperties { canFocus = false }
                .clickable { state.close() }
                .drawerSwipe(state),
        )
    }
    val locked = runtime.terminals.locked
    val side = homeSide()
    // Fork: as at the author since 12.2026, the side rail and the drawer's column are apart, so the drawer opens beside a rail too.
    val railShown = side != null && !panelShown
    if (side != null && railShown && !runtime.terminals.typing) {
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            LeftToRight {
                SideRail(runtime, state, handlers, side, Modifier.fillMaxSize().graphicsLayer { translationX = state.barShift() * size.width }.safePadding().lockedTaps(locked))
            }
        }
    }
    // Fork: with the drawer open the prompt bar rises to the top of the screen, above the list, and the list slides
    // down into the room the bar left; both follow the drawer's progress.
    var columnHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var barHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // How far the list slides in: the screen's height, not the room above the keyboard, which jumps as the keyboard leaves.
    val slideDistance = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val imeBottom = WindowInsets.ime
    val navBottom = WindowInsets.navigationBars
    Column(
        Modifier
            .fillMaxSize()
            .safePadding()
            // Fork: no imePadding here. The keyboard used to squeeze this whole column every frame it slid, so the
            // list jumped and the bar's rise (read a frame late from this size) shook; now the column keeps its size,
            // the bar's offset is one continuous formula, and the keyboard only trims the list's bottom.
            .onSizeChanged { columnHeight = it.height }
            .then(if (side != null) Modifier.wrapContentWidth().widthIn(max = ReadingWidth) else Modifier),
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer { translationY = barHeight * state.drawer.value.coerceIn(0f, 1f) }
                .padding(bottom = with(LocalDensity.current) { keyboardLift(imeBottom, navBottom).toDp() }),
        ) {
            val slide =
                Modifier.graphicsLayer {
                    val progress = state.drawer.value
                    // Fork: as on Pixel, the list stays solid and slides with the finger instead of fading over home.
                    alpha = (progress * 3f).coerceAtMost(1f)
                    // ModulateAlpha took a Galaxy Tab A8's slide from 40 ms a frame to 21.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    translationY = (1f - progress) * slideDistance
                }
            val release = remember(state) { { state.promptRequest = PromptRequest.Release } }
            // Composing and measuring the drawer's list on each opening held a Galaxy Tab A8's first frame for 120-220 ms.
            var drawerKept by remember(drawer) { mutableStateOf(false) }
            LaunchedEffect(drawer, panelShown) {
                if (!panelShown) {
                    delay(DRAWER_AHEAD_MS)
                    snapshotFlow { state.homeMoving() }.first { !it }
                }
                drawerKept = true
            }
            if ((panelShown || drawerKept) && drawer != null) {
                val keys = if (panelShown) Modifier.holdsKeys(enters = false, traps = false) else Modifier
                val hidden = remember(state) { { state.drawer.value <= 0.01f } }
                CompositionLocalProvider(LocalMenuOpened provides release) {
                    UpPanel(runtime, state, drawer, hidden, Modifier.placedWhile { panelShown }.then(slide).then(keys))
                }
            }
        }
        if (!railShown && (!runtime.terminals.typing || runtime.terminals.keyboardLeaving)) {
            // The bar rides up with the drawer. Its swipe is read by this holder, which stays where the bar rests until
            // the drawer is fully open, so the bar moving under the finger can't eat the drag; once open the holder
            // goes up too, so the risen bar takes taps where it shows.
            val rise = (columnHeight - barHeight).coerceAtLeast(0).toFloat()
            Column(
                Modifier
                    .onSizeChanged { barHeight = it.height }
                    .graphicsLayer {
                        if (!panelShown) translationX = state.barShift() * size.width
                        // The holder that reads the swipe moves only once the drawer is open, so a bar moving under
                        // the finger can't eat the drag.
                        translationY = if (drawerOpen) -rise else 0f
                    }
                    .closesFolder(state)
                    .homeSwipe(runtime, state, enabled = !locked)
                    .lockedTaps(locked),
            ) {
                Column(
                    Modifier.graphicsLayer {
                        alpha = state.besideFolder()
                        blurBy(FOLDER_BLUR * state.folderShown().coerceIn(0f, 1f) * (1f - state.drawer.value.coerceIn(0f, 1f)))
                        // Where the bar shows: from its resting place to the top in step with the drawer, less wherever
                        // the holder already is. Not with the keyboard: it comes and goes at its own time, and its
                        // height on top of the drawer's progress made the bar lurch halfway.
                        val p = state.drawer.value.coerceIn(0f, 1f)
                        val shown = -rise * p
                        val holder = if (drawerOpen) -rise else 0f
                        translationY = shown - holder
                    },
                ) {
                    CompositionLocalProvider(LocalBackdrop provides backdrop) {
                        PromptBar(runtime, state)
                    }
                }
            }
        }
    }

    // Fork: menus as on Pixel, for a tile and for home itself, in place of the author's HomeMenu.
    HoldMenu(runtime, state)
    HoldHomeMenu(runtime, state)
    AndroidWidgetPicker(runtime)
    PulledPanel(runtime, state)
    ThemesOverlay(runtime, state)
    FileErrors(listOf(StyleStore.FILE to runtime.style.errors, HomeStore.FILE to runtime.widgets.home.errors) + runtime.gestureProblems())
}

@Composable
private fun FileErrors(files: List<Pair<String, List<String>>>) {
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    val shown = files.map { (name, errors) -> name to errors.filterNot { "$name: $it" in hidden } }.filter { it.second.isNotEmpty() }
    if (shown.isEmpty()) return
    Box(Modifier.fillMaxSize().safePadding().padding(PanelGap), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ReadingWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PanelGap)) {
            for ((name, errors) in shown) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .frame(2.dp, Palette.red, Palette.background)
                        .clickable { hidden = hidden + errors.map { "$name: $it" } }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    BasicText(pluralStringResource(R.plurals.home_file_problems, errors.size, name, errors.size), style = Mono.copy(color = Palette.red))
                    for (line in errors.take(MAX_ERRORS)) BasicText(line, style = Mono.copy(fontSize = TextSize.Small))
                    val more = errors.size - MAX_ERRORS
                    BasicText(
                        if (more > 0) pluralStringResource(R.plurals.home_file_problems_more, more, more) else stringResource(R.string.home_file_problems_hide),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                }
            }
        }
    }
}

private const val MAX_ERRORS = 3

private const val DRAWER_AHEAD_MS = 3_000L

// Fork: how far the keyboard reaches above the navigation bar, which safePadding already keeps clear.
private fun androidx.compose.ui.unit.Density.keyboardLift(
    ime: androidx.compose.foundation.layout.WindowInsets,
    nav: androidx.compose.foundation.layout.WindowInsets,
): Float = (ime.getBottom(this) - nav.getBottom(this)).coerceAtLeast(0).toFloat()

@Composable
private fun ThemesOverlay(
    runtime: Runtime,
    state: LauncherState,
) {
    runtime.widgets.screenInstance()?.let { (spec, inst) ->
        CompositionLocalProvider(LocalInputFocus provides true) {
            WidgetScreenPanel(spec, inst, onDismiss = { runtime.widgets.openScreen = null })
        }
    }
    state.shared?.let { link ->
        if (ComputerLink.Invite.isInvite(link)) {
            LinkComputerScreen(runtime, link, onDismiss = { state.shared = null })
            return@let
        }
        SharedWidgetScreen(
            runtime.widgets,
            link,
            state.currentPage,
            onReview = { path -> state.withAgent(runtime, "Review widget") { reviewSharedWidgetCommand(it, path) } },
            onDismiss = { state.shared = null },
        )
    }
    state.uninstalling?.let { (app, removal) ->
        UninstallLinuxDialog(app, removal, onDismiss = { state.uninstalling = null }) {
            state.uninstalling = null
            runtime.uninstall(app, removal)
        }
    }
    state.sharing?.let { spec ->
        ShareWidgetScreen(
            spec,
            // Only your own: a widget from the store or from someone else isn't yours to submit.
            onPublish =
                if (!runtime.widgets.isOwnWidget(spec)) {
                    null
                } else {
                    {
                        state.sharing = null
                        state.withAgent(runtime, "Publish ${spec.name}") { publishWidgetCommand(it, spec) }
                    }
                },
            onCheck = {
                state.sharing = null
                state.withAgent(runtime, "Check ${spec.name}") { checkSecretsCommand(it, spec) }
            },
            onDismiss = { state.sharing = null },
        )
    }
}

@Composable
private fun Modifier.safePadding() = windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))

@Composable
private fun SystemBarFrames() {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val status = WindowInsets.statusBars
    val nav = WindowInsets.navigationBars
    with(density) {
        val top = status.getTop(density).toDp()
        val bottom = nav.getBottom(density).toDp()
        // Three-button navigation stands at a side in a phone's landscape.
        val left = nav.getLeft(density, direction).toDp()
        val right = nav.getRight(density, direction).toDp()
        val status = Style.STATUS_BAR
        val navigation = Style.NAVIGATION_BAR
        Box(Modifier.fillMaxSize()) {
            fun Dp.band() = takeIf { it >= 8.dp }
            val across = Modifier.fillMaxWidth()
            top.band()?.let { Band(across.align(Alignment.TopCenter).height(it), status) { w -> Rect(0f, size.height - w, size.width, size.height) } }
            bottom.band()?.let { Band(across.align(Alignment.BottomCenter).height(it), navigation) { w -> Rect(0f, 0f, size.width, w) } }
            val between = Modifier.fillMaxSize().padding(top = top + EdgeGap, bottom = bottom + EdgeGap)
            left.band()?.let { Band(between.wrapContentWidth(AbsoluteAlignment.Left).width(it), navigation) { w -> Rect(size.width - w, 0f, size.width, size.height) } }
            right.band()?.let { Band(between.wrapContentWidth(AbsoluteAlignment.Right).width(it), navigation) { w -> Rect(0f, 0f, w, size.height) } }
        }
    }
}

@Composable
private fun Band(
    modifier: Modifier,
    bar: Style.Bar,
    line: DrawScope.(width: Float) -> Rect,
) {
    val fill = LauncherStyle.barFill(bar) ?: return
    val border = LauncherStyle.barLine(bar)
    val width = LauncherStyle.barLineWidth(bar)
    Box(
        modifier.background(fill).drawBehind {
            if (border == null || width == 0.dp) return@drawBehind
            val r = line(width.toPx())
            drawRect(border, r.topLeft, r.size)
        },
    )
}

@Composable
private fun Modifier.placedWhile(shown: () -> Boolean): Modifier {
    val kept = remember { arrayOfNulls<Constraints>(1) }
    return layout { measurable, constraints ->
        val show = shown()
        if (show || kept[0] == null) kept[0] = constraints
        val placeable = measurable.measure(kept[0]!!)
        layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height)) {
            if (show) placeable.place(0, 0)
        }
    }
}

