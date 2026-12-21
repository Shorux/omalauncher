package dev.omalauncher.ui.chat

import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.Palette
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** Fork: what pages grow out of and go back into, as in Claude Duet: the row or the button that was pressed. */
internal class Grown {
    class Place(
        val corner: Dp,
        /** Of a button; a row has none of its own, and its words are seen till the page is over them. */
        val color: Color?,
    ) {
        var at: LayoutCoordinates? = null
    }

    val places = HashMap<Any, Place>()
    private var pressed: Any? = null
    private var pressedAt = 0L

    fun press(key: Any?) {
        pressed = key
        pressedAt = SystemClock.uptimeMillis()
    }

    /** Once, and only while it can still be what the page came of. */
    fun take(): Any? = pressed.takeIf { SystemClock.uptimeMillis() - pressedAt < 1000 }.also { pressed = null }
}

internal val LocalGrown = staticCompositionLocalOf<Grown?> { null }

/** Call [press] as it opens its page. */
internal class Seed(
    private val grown: Grown?,
    private val key: Any?,
    val modifier: Modifier,
) {
    fun press() = grown?.press(key) ?: Unit
}

@Composable
internal fun rememberSeed(
    key: Any?,
    corner: Dp,
    color: Color? = null,
    grown: Grown? = LocalGrown.current,
): Seed {
    if (grown == null || key == null) return remember { Seed(null, null, Modifier) }
    val place = remember(grown, key, color) { Grown.Place(corner, color) }
    DisposableEffect(place) {
        onDispose { if (grown.places[key] === place) grown.places.remove(key) }
    }
    return remember(place) {
        Seed(grown, key, Modifier.onGloballyPositioned {
            place.at = it
            grown.places[key] = place
        })
    }
}

/** Where a page begins, within the host. */
private class Outset(
    val rect: Rect,
    val corner: Dp,
    val color: Color?,
)

private class Card(
    private val rect: Rect,
    private val radius: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ) = Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/** Fast at first and long to settle: most of the way is gone in the first third. */
private val Settles = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val OPENS_MS = 380
private const val CLOSES_MS = 300

/**
 * [page] over what's [under] it: it grows out of the place in [grown] that was pressed, and goes back into its own, which
 * is by one of [keysOf]. By the back gesture it gives way under the finger first. It's laid out once, whole, and only its
 * window grows. What's under it isn't there while it's covered.
 */
@Composable
internal fun GrowHost(
    grown: Grown,
    page: Any?,
    keysOf: (Any) -> List<Any?>,
    onBack: () -> Unit,
    under: @Composable () -> Unit,
    content: @Composable (Any) -> Unit,
) {
    val open = remember { Animatable(if (page == null) 0f else 1f) }
    // How far the back gesture has gone, from which edge, and how far up or down.
    val back = remember { Animatable(0f) }
    var side by remember { mutableFloatStateOf(1f) }
    var lift by remember { mutableFloatStateOf(0f) }
    var last by remember { mutableStateOf(page) }
    var start by remember { mutableStateOf<Outset?>(null) }
    val pressed = remember { arrayOfNulls<Any>(1) }
    val host = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun startOf(keys: List<Any?>): Outset? {
        val box = host[0]?.takeIf { it.isAttached } ?: return null
        for (key in keys) {
            val place = grown.places[key ?: continue] ?: continue
            val at = place.at?.takeIf { it.isAttached } ?: continue
            val rect = box.localBoundingBoxOf(at, clipBounds = true)
            if (rect.width > 1f && rect.height > 1f) return Outset(rect, place.corner, place.color)
        }
        return null
    }
    LaunchedEffect(page) {
        if (page != null) {
            if (last != page || open.value == 0f) {
                val key = grown.take()
                if (last == null || open.value < 1f) {
                    open.snapTo(0f)
                    pressed[0] = key
                    start = startOf(listOf(key))
                }
                last = page
            }
            if (back.value > 0f) launch { back.animateTo(0f, tween(200)) }
            open.animateTo(1f, tween(OPENS_MS, easing = Settles))
        } else {
            val gone = last ?: return@LaunchedEffect
            focus.clearFocus()
            // Its place is where the list lays it, which was just made again.
            val keys = keysOf(gone) + pressed[0]
            var into: Outset? = null
            for (i in 0 until 4) {
                into = startOf(keys)
                if (into != null) break
                withFrameNanos {}
            }
            start = into
            open.animateTo(0f, tween(CLOSES_MS, easing = Settles))
            last = null
            back.snapTo(0f)
        }
    }
    val shown = page ?: last
    val seen by remember { derivedStateOf { open.value < 1f || back.value > 0f } }
    Box(Modifier.fillMaxSize().onGloballyPositioned { host[0] = it }) {
        if (page == null || seen) under()
        if (shown == null) return@Box
        // Darker while the page goes over it, and once a page is asked for, nothing else is.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { if (seen) drawRect(Color.Black, alpha = 0.32f * open.value * (1f - 0.4f * back.value)) }
                .then(if (page != null) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } } else Modifier),
        )
        if (page != null) {
            // Before the page's own, which go first.
            PredictiveBackHandler { events ->
                try {
                    var from = Float.NaN
                    events.collect {
                        side = if (it.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        if (from.isNaN()) from = it.touchY
                        lift = it.touchY - from
                        back.snapTo(it.progress)
                    }
                    onBack()
                } catch (e: CancellationException) {
                    scope.launch { back.animateTo(0f, tween(200)) }
                    throw e
                }
            }
        }
        val ground = Palette.background
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val o = open.value
                    val b = back.value
                    if (o >= 1f && b <= 0f) return@graphicsLayer
                    val held = heldAt(size, b, side, lift, 8.dp.toPx())
                    val from = start
                    val rect = lerp(from?.rect ?: Rect(held.center.x - held.width * 0.46f, held.top + held.height * 0.06f, held.center.x + held.width * 0.46f, held.bottom), held, o)
                    // Its words are never smaller than can be made out; a narrower window shows less of them.
                    val scale = (rect.width / size.width).coerceIn(0.8f, 1f)
                    val left = rect.center.x - scale * size.width / 2
                    // To the screen's own corners, which are about as round.
                    val round = (from?.corner ?: 28.dp).toPx() * (1f - o) + 36.dp.toPx() * o
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = left
                    translationY = rect.top
                    shape = Card(Rect((rect.left - left) / scale, 0f, (rect.right - left) / scale, rect.height / scale), round / scale)
                    clip = true
                    shadowElevation = 10.dp.toPx() * (1f - o + b).coerceIn(0f, 1f) * (o * 4f).coerceAtMost(1f)
                    alpha = if (from == null) (o * 2f).coerceAtMost(1f) else if (from.color != null) 1f else (o / 0.15f).coerceAtMost(1f)
                }.drawBehind {
                    if (!seen) return@drawBehind
                    drawRect(start?.color?.let { lerp(it, ground, (open.value / 0.4f).coerceAtMost(1f)) } ?: ground)
                },
        ) {
            key(shown) {
                // One in another's place just comes up.
                val come = remember { Animatable(if (last != null && last != shown && open.value >= 1f) 0f else 1f) }
                LaunchedEffect(Unit) { come.animateTo(1f, tween(220)) }
                Box(Modifier.fillMaxSize().graphicsLayer {
                    alpha = come.value * if (start == null) 1f else ((open.value - 0.15f) / 0.35f).coerceIn(0f, 1f)
                }) { content(shown) }
            }
        }
    }
}

/** The whole page, or as the gesture holds it: smaller, by the edge the finger goes to, and a little after it up and down. */
private fun heldAt(
    size: Size,
    back: Float,
    side: Float,
    lift: Float,
    margin: Float,
): Rect {
    if (back <= 0f) return Rect(Offset.Zero, size)
    val w = size.width * (1f - 0.1f * back)
    val h = size.height * (1f - 0.1f * back)
    val aside = side * (size.width * 0.05f - margin).coerceAtLeast(0f) * back
    val most = (size.height * 0.05f - margin).coerceAtLeast(0f) * back
    val up = (lift * 0.15f).coerceIn(-most, most)
    return Rect(Offset((size.width - w) / 2 + aside, (size.height - h) / 2 + up), Size(w, h))
}
