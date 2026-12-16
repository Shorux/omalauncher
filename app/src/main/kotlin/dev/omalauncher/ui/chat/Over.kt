package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.omalauncher.theme.Palette

/** Fork: the talk has the whole screen; its heading and the field are over it, and its words fade as they go under them. */
internal data class Room(
    /** As much as what's over the talk covers of it. */
    val top: Dp,
    val bottom: Dp,
)

/** Read only where it's laid: it changes with each frame of the keyboard's way. */
internal val LocalRoom = compositionLocalOf { Room(0.dp, 0.dp) }

private enum class Part { Head, Foot, Talk }

@Composable
internal fun Over(
    modifier: Modifier,
    head: @Composable () -> Unit,
    foot: @Composable () -> Unit,
    /** The field has all the room: the talk under it stays as it was laid out, and is where it was afterwards. */
    whole: Boolean,
    talk: @Composable () -> Unit,
) {
    val kept = remember { IntArray(1) }
    val ground = Palette.background
    val bottom = WindowInsets.systemBars.union(WindowInsets.ime)
    SubcomposeLayout(modifier) { limits ->
        val wide = Constraints(minWidth = limits.maxWidth, maxWidth = limits.maxWidth, maxHeight = limits.maxHeight)
        val above = subcompose(Part.Head) { Box(Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f }.fadesBelow(ground)) { head() } }.single().measure(wide)
        val below =
            subcompose(Part.Foot) { Box(Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }.fadesAround(ground, whole, bottom)) { foot() } }
                .single()
                .measure(wide.copy(maxHeight = (limits.maxHeight - above.height).coerceAtLeast(0)))
        if (!whole || kept[0] == 0) kept[0] = below.height
        val room = Room(above.height.toDp(), kept[0].toDp())
        val under =
            subcompose(Part.Talk) { Box(Modifier.semantics { isTraversalGroup = true }) { CompositionLocalProvider(LocalRoom provides room, content = talk) } }
                .single()
                .measure(Constraints.fixed(limits.maxWidth, limits.maxHeight))
        layout(limits.maxWidth, limits.maxHeight) {
            under.place(0, 0)
            above.place(0, 0)
            // A card as high as the screen isn't faded by the heading.
            below.place(0, limits.maxHeight - below.height)
        }
    }
}

/** How far under the heading words are still faded: the talk's first ones begin below it. */
internal val FADE = 20.dp

private fun Modifier.fadesBelow(ground: Color) =
    drawBehind {
        drawRect(ground)
        val fade = FADE.toPx()
        // Not evenly: a straight one has an edge to the eye where it begins.
        val brush = Brush.verticalGradient(0f to ground, 0.35f to ground.copy(alpha = 0.8f), 0.7f to ground.copy(alpha = 0.25f), 1f to ground.copy(alpha = 0f), startY = size.height, endY = size.height + fade)
        drawRect(brush, Offset(0f, size.height), Size(size.width, fade))
    }.pointerInput(Unit) {}

/** Nothing is to be seen between the cards, where only scraps of lines would be; the talk comes out again below the field. */
private fun Modifier.fadesAround(
    ground: Color,
    whole: Boolean,
    bottom: WindowInsets,
) = drawBehind {
    if (whole) return@drawBehind drawRect(ground)
    val from = -FADE.toPx()
    val solid = 16.dp.toPx()
    // Behind the field, where its going isn't seen.
    val out = (size.height - bottom.getBottom(this) - FOOT.toPx() - 28.dp.toPx()).coerceAtLeast(solid)
    drawRect(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.55f to ground.copy(alpha = 0.6f), 1f to ground, startY = from, endY = solid), Offset(0f, from), Size(size.width, solid - from))
    drawRect(ground, Offset(0f, solid), Size(size.width, out - solid))
    drawRect(Brush.verticalGradient(0f to ground.copy(alpha = 0.55f), 1f to ground.copy(alpha = 0.85f), startY = out, endY = size.height), Offset(0f, out), Size(size.width, size.height - out))
}

/** Under the field, and what's in its place. */
internal val FOOT = 10.dp

/** Of what lies over the talk. In a light theme it's lighter than the ground, as paper on paper is. */
internal val Raised: Color
    @Composable get() = if (Palette.isLight) lerp(Palette.background, Color.White, 0.8f) else Container.compositeOver(Palette.background)

/** A card over the talk: neither its words nor touches go through, as words behind words are only in the way. */
@Composable
internal fun Modifier.raised(
    radius: Dp = 20.dp,
    color: Color = Raised,
    lifted: Boolean = true,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return then(if (lifted) Modifier.shadow(6.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f)) else Modifier)
        .clip(shape)
        .background(color)
        .border(1.dp, Palette.foreground.copy(alpha = 0.12f), shape)
        .pointerInput(Unit) {}
}

/** Its [title] is in the screen's middle, and beside it only when it's too long for that. */
@Composable
internal fun Heading(
    modifier: Modifier,
    before: @Composable () -> Unit,
    title: @Composable () -> Unit,
    after: @Composable () -> Unit,
) = Layout(listOf(before, title, after), modifier) { (first, middle, last), limits ->
    val loose = Constraints(maxHeight = limits.maxHeight)
    val left = first.map { it.measure(loose) }
    val right = last.map { it.measure(loose) }
    val from = left.sumOf { it.width }
    val to = limits.maxWidth - right.sumOf { it.width }
    val words = middle.single().measure(Constraints(maxWidth = (to - from).coerceAtLeast(0), maxHeight = limits.maxHeight))
    val height = (left + right + words).maxOf { it.height }
    layout(limits.maxWidth, height) {
        var x = 0
        for (one in left) {
            one.placeRelative(x, (height - one.height) / 2)
            x += one.width
        }
        words.placeRelative(((limits.maxWidth - words.width) / 2).coerceAtMost(to - words.width).coerceAtLeast(from), (height - words.height) / 2)
        x = to
        for (one in right) {
            one.placeRelative(x, (height - one.height) / 2)
            x += one.width
        }
    }
}
