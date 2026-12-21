package dev.omalauncher.ui.chat

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.theme.Palette
import kotlin.math.PI
import kotlin.math.sin

/** Fork: a message goes to the talk from where it was written, or from the words offered that were tapped, as in Claude Duet. */
internal class Flight {
    class Way(
        val from: Rect,
    ) {
        /** Where it's laid, which moves meanwhile, as the field and what's under it change. */
        var to: Offset? = null

        /** By how much it's drawn away from there. */
        var by = Offset.Zero
    }

    private var from: Rect? = null
    private var at = 0L
    private var bound: Pair<Any, Way>? = null

    fun begin(where: LayoutCoordinates?) {
        from = where?.takeIf { it.isAttached }?.boundsInWindow()?.takeIf { it.width > 0 && it.height > 0 } ?: return
        at = SystemClock.uptimeMillis()
    }

    /** The first message to come after it is the one. */
    fun bind(key: Any): Way? {
        val where = from ?: return null
        from = null
        if (SystemClock.uptimeMillis() - at > SOON_MS) return null
        return Way(where).also { bound = key to it }
    }

    fun of(key: Any): Way? = bound?.takeIf { it.first == key }?.second

    private companion object {
        const val SOON_MS = 1200
    }
}

internal val LocalFlight = staticCompositionLocalOf<Flight?> { null }

/** Where it is, for [Flight.begin]. */
internal class Whence {
    var at: LayoutCoordinates? = null
    val modifier = Modifier.onGloballyPositioned { at = it }
}

/** What of a message is seen to go, a bubble within its row: it says where that ends. */
@Composable
internal fun Modifier.lands(key: Any): Modifier {
    val flight = LocalFlight.current
    val way = remember { flight?.of(key) } ?: return this
    return onGloballyPositioned { way.to = it.positionInWindow() - way.by }
}

/** The whole row goes: a bubble alone would be cut by it. */
@Composable
internal fun Modifier.flies(way: Flight.Way): Modifier {
    val gone = remember { Animatable(0f) }
    LaunchedEffect(Unit) { gone.animateTo(1f, spring(0.88f, 300f, 0.002f)) }
    return graphicsLayer {
        val left = 1f - gone.value
        val to = way.to
        way.by = if (to == null) Offset.Zero else (way.from.topLeft - to) * left
        // Not seen where it ends before it's known how far that is.
        alpha = if (to == null && left > 0.5f) 0f else 1f
        translationX = way.by.x
        translationY = way.by.y
    }
}

/** Over what came while the user was away: the word, and a wave that draws itself from it to both sides. */
@Composable
internal fun NewsLine() {
    val drawn = remember { Animatable(0f) }
    // Once the page it's on has come.
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(700, delayMillis = 300, easing = FastOutSlowInEasing)) }
    val color = Palette.accent
    val soft = color.copy(alpha = 0.55f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(8.dp).drawBehind { wave(soft, size.width, -1f, drawn.value) })
        BasicText(stringResource(R.string.chat_news), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = color))
        Box(Modifier.weight(1f).height(8.dp).drawBehind { wave(soft, 0f, 1f, drawn.value) })
    }
}

private fun DrawScope.wave(
    color: Color,
    from: Float,
    way: Float,
    drawn: Float,
) {
    val far = size.width * drawn
    if (far <= 0f) return
    val long = 14.dp.toPx()
    val high = 2.dp.toPx()
    val step = 1.5.dp.toPx()
    val path = Path().apply { moveTo(from, center.y) }
    var x = 0f
    while (x < far) {
        x = (x + step).coerceAtMost(far)
        path.lineTo(from + way * x, center.y + high * sin(2 * PI * x / long).toFloat())
    }
    drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
}
