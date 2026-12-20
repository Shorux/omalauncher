package dev.omalauncher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette

/** Fork: long-press menus as on Pixel: rows with icons on a raised card, its tail pointing at what was pressed. */
internal val HoldFill: Color get() = Palette.background

/** An open folder's thin line: a lighter fill alone got lost on a dark wallpaper. */
private val HoldLine: Color get() = Palette.border.copy(alpha = 0.6f).compositeOver(Palette.background)

internal fun Modifier.holdCard(): Modifier {
    val shape = LauncherStyle.shape(16.dp)
    return shadow(6.dp, shape).background(HoldFill, shape).border(1.dp, HoldLine, shape).clip(shape)
}

@Composable
internal fun HoldRow(
    icon: ImageVector,
    label: String,
    color: Color = Palette.foreground,
    trail: @Composable RowScope.() -> Unit = {},
    onClick: () -> Unit,
) = HoldRow(rememberVectorPainter(icon), label, color, trail = trail, onClick = onClick)

// Fork: the author's Icons are painters since 2.0.0 (pixel icons), ours in HoldIcons stay vectors.
@Composable
internal fun HoldRow(
    icon: Painter?,
    label: String,
    color: Color = Palette.foreground,
    lead: (@Composable () -> Unit)? = null,
    trail: @Composable RowScope.() -> Unit = {},
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(LauncherStyle.shape(13.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (icon != null) Image(icon, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(color)) else lead?.invoke()
        }
        Spacer(Modifier.width(14.dp))
        BasicText(label, Modifier.weight(1f).padding(end = 14.dp), style = Mono.copy(color = color, fontSize = TextSize.Large), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trail()
    }
}

/** The tail, its tip at [tip]; [down]: it points down, from a menu above. */
private fun DrawScope.tail(
    tip: Offset,
    down: Boolean,
    color: Color,
    line: Color,
) {
    val w = HoldTailWidth.toPx() / 2f
    val h = HoldTailHeight.toPx() * if (down) -1f else 1f
    val round = 0.22f
    val sides =
        Path().apply {
            moveTo(tip.x - w, tip.y + h)
            lineTo(tip.x - w * round, tip.y + h * round)
            quadraticTo(tip.x, tip.y - h * round * 0.4f, tip.x + w * round, tip.y + h * round)
            lineTo(tip.x + w, tip.y + h)
        }
    drawPath(sides, color)
    drawPath(sides, line, style = Stroke(1.dp.toPx()))
}

@Composable
internal fun HoldTail(down: Boolean) {
    val color = HoldFill
    val line = HoldLine
    Canvas(Modifier.size(HoldTailWidth, HoldTailHeight)) { tail(Offset(size.width / 2f, if (down) size.height else 0f), down, color, line) }
}

internal val HoldTailHeight = 9.dp
internal val HoldTailWidth = 22.dp

/** Closest the tail comes to a card's edge, past its round corner. */
internal fun Density.tailInset() = (16.dp.toPx() * LauncherStyle.cornerScale) + HoldTailWidth.toPx() / 2f

/** A widget's own menu (owl's Popup) in the same look; with [above] it points at the node that holds it. */
@Composable
internal fun HoldPopup(
    above: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val place = remember(above, density) { HoldPopupPlace(above, density) }
    Popup(popupPositionProvider = place, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val there = remember { Animatable(0f) }
        LaunchedEffect(Unit) { there.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 620f)) }
        val fill = HoldFill
        val line = HoldLine
        Box(
            Modifier
                .graphicsLayer {
                    alpha = (there.value * 1.6f).coerceIn(0f, 1f)
                    scaleX = 0.8f + 0.2f * there.value
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(if (size.width > 0f) place.tipX / size.width else 0.5f, if (place.down) 1f else 0f)
                }.pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                .padding(HoldPopupRoom)
                .drawWithContent {
                    // Over the card: its shadow and its line would cross the tail.
                    drawContent()
                    if (!above) return@drawWithContent
                    val x = place.tipX - HoldPopupRoom.toPx()
                    val out = HoldTailHeight.toPx() - 1.5.dp.toPx()
                    tail(Offset(x, if (place.down) size.height + out else -out), place.down, fill, line)
                }.pointerInput(Unit) { detectTapGestures {} },
        ) { content() }
    }
}

/** Around the card, in its window: the shadow and the tail. */
private val HoldPopupRoom = 14.dp

private class HoldPopupPlace(
    private val above: Boolean,
    private val density: Density,
) : PopupPositionProvider {
    var down by mutableStateOf(above)
        private set
    var tipX by mutableStateOf(0f)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val (w, h) = popupContentSize.width to popupContentSize.height
        val room = with(density) { HoldPopupRoom.roundToPx() }
        // Beside the node, the window's own margin laid over it but for the tail's length.
        val lap = if (above) with(density) { (HoldPopupRoom - HoldTailHeight - 3.dp).roundToPx() } else with(density) { (HoldPopupRoom - 6.dp).roundToPx() }
        val up = anchorBounds.top - h + lap
        val under = anchorBounds.bottom - lap
        down = if (above) up >= 0 || under + h > windowSize.height else !(under + h <= windowSize.height || up < 0)
        val start = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left - room else anchorBounds.right - w + room
        val x = (if (above) anchorBounds.center.x - w / 2 else start).coerceAtMost(windowSize.width - w).coerceAtLeast(0)
        val inset = with(density) { tailInset() } + room
        tipX = (anchorBounds.center.x - x).toFloat().let { if (w > 2 * inset) it.coerceIn(inset, w - inset) else w / 2f }
        return IntOffset(x, (if (down) up else under).coerceAtMost(windowSize.height - h).coerceAtLeast(0))
    }
}
