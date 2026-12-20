package dev.omalauncher.ui.chat

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.Palette
import kotlin.math.abs

/** Fork: what a quote is from has a faint ground for a moment once it's come to: all of a message, or the very words. */
private const val GROUND = 0.14f

/** As far as it goes beyond the text, over and under it too, see [Steady]. */
internal val AROUND = 6.dp

/** The words of a paragraph that have it. */
@Immutable
internal class Glowing(
    val finding: Finding,
    val words: List<String>,
)

internal val LocalGlowing = compositionLocalOf<Glowing?> { null }

private fun DrawScope.ground(
    finding: Finding,
    beside: Dp,
    over: Dp,
    round: Dp,
) {
    val x = beside.toPx()
    val y = over.toPx()
    drawRoundRect(Palette.foreground.copy(alpha = GROUND * finding.glow.value), Offset(-x, -y), Size(size.width + x * 2, size.height + y * 2), CornerRadius(round.toPx()))
}

/** Of the message [key], when all of it is meant. [inside]: it has a shape of its own. */
@Composable
internal fun Modifier.glow(
    key: Long,
    inside: Boolean = false,
): Modifier {
    val finding = LocalFinding.current ?: return this
    if (finding.at?.key != key || finding.what.quote?.part != false) return this
    return drawBehind { if (inside) ground(finding, 0.dp, 0.dp, 0.dp) else ground(finding, 10.dp, AROUND, 14.dp) }
}

/** What of the paragraph [block] of the message [key] is quoted; null when nothing is. */
internal fun glowingIn(
    finding: Finding?,
    key: Long,
    block: Int,
): Glowing? {
    val at = finding?.at ?: return null
    val quote = finding.what.quote ?: return null
    val lines = quote.bare
    if (!quote.part || at.key != key || abs(block - at.block) >= lines.size) return null
    val text = finding.texts[key]?.second?.getOrNull(block) ?: return null
    // Beside the one that was found the others are, each in its own.
    val words = lines.filter { it in text }
    return if (words.isEmpty()) null else Glowing(finding, words)
}

/** The words are there more than once: which of them is meant isn't known, so it's all of the paragraph. */
internal fun Glowing.unsure(
    key: Long,
    block: Int,
): Boolean {
    val text = finding.texts[key]?.second?.getOrNull(block).orEmpty()
    return words.any { text.indexOf(it) != text.lastIndexOf(it) }
}

internal fun Modifier.glowWhole(finding: Finding) = drawBehind { ground(finding, AROUND, 3.dp, 10.dp) }

/** Under the words of a text as it's laid out. */
internal class GlowText {
    var drawn: TextLayoutResult? = null

    val onLayout: (TextLayoutResult) -> Unit = { drawn = it }

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // A little wider than the words, and lines of them are one shape.
            style = Paint.Style.FILL_AND_STROKE
            strokeJoin = Paint.Join.ROUND
        }

    fun draw(
        scope: DrawScope,
        glowing: Glowing,
    ) = with(scope) {
        val color = Palette.foreground.copy(alpha = GROUND * glowing.finding.glow.value)
        val it = drawn ?: return@with
        val text = it.layoutInput.text.text
        paint.strokeWidth = 6.dp.toPx()
        paint.color = color.toArgb()
        for (words in glowing.words) {
            val at = text.indexOf(words)
            if (at >= 0) drawIntoCanvas { canvas -> canvas.nativeCanvas.drawPath(it.getPathForRange(at, at + words.length).asAndroidPath(), paint) }
        }
    }
}

@Composable
internal fun rememberGlowText() = remember { GlowText() }

@Composable
internal fun Modifier.glow(text: GlowText): Modifier {
    val glowing = LocalGlowing.current ?: return this
    return drawBehind { text.draw(this, glowing) }
}
