package dev.omalauncher.ui.home

import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import dev.omalauncher.R
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.omalauncher.ui.laysOutTextBeforeKeys
import dev.omalauncher.widgets.Folder
import dev.omalauncher.widgets.HomeItem
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.ui.menuFrame
import dev.omalauncher.ui.holdsKeys
import dev.omalauncher.apps.initials

@Composable
fun FolderTile(
    folder: Folder,
    icons: List<ImageBitmap?>,
    labels: List<String>,
    focused: Boolean,
    modifier: Modifier,
    onTap: () -> Unit,
    dot: Boolean = false,
) {
    val spoken = folder.name?.let { stringResource(R.string.home_folder_named, it) } ?: stringResource(R.string.home_folder)
    BoxWithConstraints(
        modifier
            .tileFrame(focused)
            .clearAndSetSemantics { contentDescription = spoken }
            .pointerInput(folder.key) { detectTapGestures(onTap = { onTap() }) }
            .padding(if (LauncherStyle.bareAppIcons) 0.dp else 4.dp),
    ) {
        val showLabel = showsLabel() && !LauncherStyle.bareAppIcons
        val badge = tileIconSize(showLabel, full = true)
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            // Fork: as on Pixel, a round badge the size of an app icon with four small icons inside.
            val mini = badge * 0.32f
            Column(
                Modifier.notificationDot(dot).size(badge).clip(LauncherStyle.shape(badge / 2)).background(Palette.surface.copy(alpha = 0.9f)),
                verticalArrangement = Arrangement.spacedBy(badge * 0.05f, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (row in 0 until 2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(badge * 0.05f)) {
                        for (col in 0 until 2) {
                            val i = row * 2 + col
                            Box(Modifier.size(mini), contentAlignment = Alignment.Center) {
                                labels.getOrNull(i)?.let { AppGlyph(it, icons.getOrNull(i), mini) }
                            }
                        }
                    }
                }
            }
            if (showLabel) TileLabel(folder.name.orEmpty())
        }
    }
}

@Composable
private fun AppGlyph(
    label: String,
    icon: ImageBitmap?,
    size: Dp,
) {
    if (icon != null) {
        Image(icon, label, Modifier.size(size), colorFilter = if (LauncherStyle.monochromeIcons) ColorFilter.tint(Palette.accent) else null)
    } else {
        BasicText(initials(label), style = Mono.copy(color = Palette.accent, fontSize = (size.value * 0.45f).sp))
    }
}

internal class FolderGeometry(
    private val width: Int,
    height: Int,
    clear: GridPad,
    private val cellW: Float,
    private val cellH: Float,
    gap: Int,
    private val count: Int,
    density: Density,
) {
    private val pad = with(density) { 16.dp.roundToPx() }
    private val margin = with(density) { 16.dp.roundToPx() }
    private val head = with(density) { 40.dp.roundToPx() }
    private val clearTop = clear.top
    private val clearBottom = height - clear.bottom

    private fun rowsWith(cols: Int) = ((count + cols - 1) / cols).coerceAtLeast(1)

    private fun scaleWith(cols: Int) =
        minOf(
            1f,
            (width - 2 * margin - 2 * pad) / (cols * cellW),
            (clearBottom - clearTop - 2 * pad - head) / (rowsWith(cols) * cellH),
        )

    val cols =
        ceil(sqrt(count.toFloat())).toInt().coerceIn(2, 4).let { usual ->
            (usual..maxOf(usual, count)).maxBy(::scaleWith)
        }
    private val rows = rowsWith(cols)
    private val scale = scaleWith(cols)
    private val w = cellW * scale
    private val h = cellH * scale
    private val gap = gap

    val panel: IntRect =
        run {
            val pw = (cols * w).roundToInt() + 2 * pad
            val ph = (rows * h).roundToInt() + 2 * pad + head
            val left = (width - pw) / 2
            val top = ((height - ph) / 2).coerceAtMost(clearBottom - ph).coerceAtLeast(clearTop)
            IntRect(left, top, left + pw, top + ph)
        }

    val header: IntRect get() = IntRect(panel.left, panel.top, panel.right, panel.top + pad + head)

    fun app(i: Int): IntRect {
        val left = panel.left + pad + (i % cols) * w
        val top = panel.top + pad + head + (i / cols) * h
        return IntRect((left + gap / 2f).roundToInt(), (top + gap / 2f).roundToInt(), (left + w - gap / 2f).roundToInt(), (top + h - gap / 2f).roundToInt())
    }

    fun actionsAt(
        i: Int,
        size: IntSize,
        gap: Int,
    ): IntOffset {
        val above = panel.top - size.height - gap
        val below = panel.bottom + gap
        return IntOffset(
            app(i).left.coerceAtMost(panel.right - size.width).coerceAtLeast(0),
            when {
                above >= 0 -> above
                below + size.height <= clearBottom -> below
                else -> clearTop
            },
        )
    }
}

@Composable
internal fun FolderPanel(
    folder: Folder,
    geometry: FolderGeometry,
    render: @Composable (HomeItem, Modifier, Boolean) -> Unit,
    carried: String? = null,
    selected: String? = null,
    actions: @Composable (HomeItem, Modifier) -> Unit = { _, _ -> },
    naming: Boolean = false,
    onName: (String) -> Unit = {},
    onNamed: () -> Unit = {},
    // Fork: 0..1 while the folder opens or closes: the dimming fades in place, only the panel zooms.
    open: Float = 1f,
    // Fork: the folder's icon on home; the panel grows out of it and shrinks back into it, as on Pixel.
    origin: IntRect? = null,
) {
    val density = LocalDensity.current
    val p = geometry.panel
    val o = open.coerceIn(0f, 1f)
    // The panel starts as a disc the icon's size at the icon and grows into place; its apps show once it has room.
    val icon = with(density) { origin?.let { minOf(60.dp.toPx(), it.width.toFloat(), it.height.toFloat()) } ?: (p.width * 0.88f) }
    val from = (icon / p.width.coerceAtLeast(1)).coerceIn(0.05f, 1f)
    val start = origin?.center ?: p.center
    val grow =
        Modifier.graphicsLayer {
            val s = from + (1f - from) * open
            scaleX = s
            scaleY = s
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(p.center.x / size.width, p.center.y / size.height)
            translationX = (start.x - p.center.x) * (1f - open)
            translationY = (start.y - p.center.y) * (1f - open)
        }
    val scale = LauncherStyle.cornerScale.takeIf { it > 0f } ?: 1f
    val round = with(density) { (minOf(p.width, p.height) / 2f).toDp() } / scale
    val radius = round + (20.dp - round) * o
    Box(Modifier.fillMaxSize().zIndex(4f).background(Palette.overlay.copy(alpha = FOLDER_SCRIM * o)).holdsKeys()) {
    Box(Modifier.fillMaxSize().then(grow)) {
        Box(
            Modifier
                .offset { IntOffset(p.left, p.top) }
                .size(with(density) { p.width.toDp() }, with(density) { p.height.toDp() })
                .graphicsLayer { alpha = (o * 5f).coerceAtMost(1f) }
                .menuFrame(radius),
        )
    }
    Box(Modifier.fillMaxSize().then(grow).graphicsLayer { alpha = ((open - 0.35f) / 0.5f).coerceIn(0f, 1f) }) {
        val hd = geometry.header
        Box(
            Modifier
                .offset { IntOffset(hd.left, hd.top) }
                .size(with(density) { hd.width.toDp() }, with(density) { hd.height.toDp() })
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item, textAlign = TextAlign.Center)
            if (naming) {
                var text by remember(folder.key) { mutableStateOf(folder.name.orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
                val focus = remember { FocusRequester() }
                var focused by remember { mutableStateOf(false) }
                val focusManager = LocalFocusManager.current
                LaunchedEffect(Unit) { focus.requestFocus() }
                DisposableEffect(Unit) { onDispose(onNamed) }
                BasicTextField(
                    value = text,
                    onValueChange = {
                        if (it.text != text.text) onName(it.text)
                        text = it
                    },
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(Palette.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier =
                        Modifier
                            .laysOutTextBeforeKeys()
                            .fillMaxWidth()
                            .focusRequester(focus)
                            .onFocusChanged {
                                if (focused && !it.isFocused) onNamed()
                                focused = it.isFocused
                            },
                )
            } else {
                BasicText(
                    folder.name ?: stringResource(R.string.home_folder_tap_to_name),
                    style = if (folder.name == null) style.copy(color = Palette.muted) else style,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        folder.apps.forEachIndexed { i, app ->
            if (app.key == carried) return@forEachIndexed
            val r = geometry.app(i)
            key(app.key) {
                val at = animateIntOffsetAsState(IntOffset(r.left, r.top))
                render(
                    app,
                    Modifier
                        .offset { at.value }
                        .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() }),
                    app.key == selected,
                )
            }
        }
        val sel = folder.apps.indexOfFirst { it.key == selected }
        if (sel >= 0) {
            val r = geometry.app(sel)
            actions(
                folder.apps[sel],
                Modifier
                    .offset { IntOffset(r.left, r.top) }
                    .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() }),
            )
        }
    }
    }
}
