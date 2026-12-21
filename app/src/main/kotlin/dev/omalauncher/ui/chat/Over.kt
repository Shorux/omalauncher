package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.IntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.theme.Palette

/** Fork: the talk has the whole screen; its heading and the field are over it, and its words go under them. */
internal data class Room(
    /** As much as what's over the talk covers of it. */
    val top: Dp,
    val bottom: Dp,
)

/** Read only where it's laid: it changes with each frame of the keyboard's way. */
internal val LocalRoom = compositionLocalOf { Room(0.dp, 0.dp) }

/** How high the foot is now, in pixels: less than [Room.bottom] while it gives way. */
internal val LocalFoot = staticCompositionLocalOf<IntState> { mutableIntStateOf(0) }

private enum class Part { Head, Foot, Talk }

@Composable
internal fun Over(
    modifier: Modifier,
    head: @Composable () -> Unit,
    foot: @Composable () -> Unit,
    /** The field has all the room: the talk under it stays as it was laid out, and is where it was afterwards. */
    whole: Boolean,
    /** The foot is smaller for a while, and the talk stays where it is. */
    less: Boolean = false,
    talk: @Composable () -> Unit,
) {
    val kept = remember { IntArray(1) }
    val now = remember { mutableIntStateOf(0) }
    val ground = Palette.background
    val desk = Desk
    val edge = Palette.foreground.copy(alpha = 0.1f)
    val bottom = WindowInsets.systemBars.union(WindowInsets.ime)
    SubcomposeLayout(modifier) { limits ->
        val wide = Constraints(minWidth = limits.maxWidth, maxWidth = limits.maxWidth, maxHeight = limits.maxHeight)
        val above = subcompose(Part.Head) { Box(Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f }.deskOver(desk, edge)) { head() } }.single().measure(wide)
        val below =
            subcompose(Part.Foot) { Box(Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }.palerBelow(ground, whole, bottom)) { foot() } }
                .single()
                .measure(wide.copy(maxHeight = (limits.maxHeight - above.height).coerceAtLeast(0)))
        if (!whole && !less || kept[0] == 0) kept[0] = below.height
        now.intValue = below.height
        val room = Room(above.height.toDp(), kept[0].toDp())
        val under =
            subcompose(Part.Talk) { Box(Modifier.semantics { isTraversalGroup = true }) { CompositionLocalProvider(LocalRoom provides room, LocalFoot provides now, content = talk) } }
                .single()
                .measure(Constraints.fixed(limits.maxWidth, limits.maxHeight))
        layout(limits.maxWidth, limits.maxHeight) {
            under.place(0, 0)
            // Its corners lie over a card as high as the screen, too.
            above.place(0, 0, 1f)
            below.place(0, limits.maxHeight - below.height)
        }
    }
}

/** How far under the heading the talk's first words begin, below its corners. */
internal val FADE = 20.dp

/** What the talk lies on as a sheet of paper, with round corners, as in the Claude app: a little darker than it. */
internal val Desk: Color
    @Composable get() = lerp(Palette.background, Color.Black, if (Palette.isLight) 0.05f else 0.4f)

/** Of the buttons by a title, on the [Desk]: the paper's own colour in a light theme, a step lighter than it in a dark one, as in the Claude app. */
internal val OnDesk: Color
    @Composable get() = if (Palette.isLight) Palette.background else Raised

/** The sheet of paper on the [Desk] that a page's title doesn't scroll with. */
@Composable
internal fun Modifier.paper(): Modifier {
    val edge = Palette.foreground.copy(alpha = 0.1f)
    return clip(RoundedCornerShape(topStart = PAPER, topEnd = PAPER)).background(Palette.background).drawWithContent {
        drawContent()
        // Only its upper edge: at the sides it goes to the screen's.
        clipRect(bottom = PAPER.toPx()) { drawRoundRect(edge, Offset(0f, 0.5.dp.toPx()), Size(size.width, PAPER.toPx() * 3), CornerRadius(PAPER.toPx()), Stroke(1.dp.toPx())) }
    }
}

/** A page that opens over the others: the way back, its title in the middle, and the rest on a sheet of paper, as in a chat. */
@Composable
internal fun PaperPage(
    title: String,
    onBack: () -> Unit,
    about: String? = null,
    /** [title] is a file's name and [about] its folder: what tells them from others is at their ends. */
    file: Boolean = false,
    after: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) = Column(Modifier.fillMaxSize().background(Desk).windowInsetsPadding(WindowInsets.statusBars)) {
    Heading(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
        before = { RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, background = OnDesk, glyph = 18, onClick = onBack) },
        title = {
            Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(title, Modifier.semantics { heading() }, style = Sans.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center), maxLines = if (file) 1 else 2, overflow = if (file) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis)
                if (about != null) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 17.sp, color = Faint), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            }
        },
        after = after,
        between = false,
    )
    Box(Modifier.weight(1f).fillMaxWidth().paper(), content = content)
}

/** The talk's words go under its corners, and no further. */
private fun Modifier.deskOver(
    desk: Color,
    edge: Color,
) = drawBehind {
    drawRect(desk)
    val r = CornerRadius(PAPER.toPx())
    val paper = RoundRect(0f, size.height, size.width, size.height + r.y, topLeftCornerRadius = r, topRightCornerRadius = r)
    drawPath(
        Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, size.height, size.width, size.height + r.y))
            addRoundRect(paper)
        },
        desk,
    )
    // Only its upper edge: at the sides it goes to the screen's.
    clipRect(0f, size.height, size.width, size.height + r.y) {
        drawRoundRect(edge, Offset(0f, size.height + 0.5.dp.toPx()), Size(size.width, r.y * 3), r, Stroke(1.dp.toPx()))
    }
}.pointerInput(Unit) {}

private val PAPER = 28.dp

/** The talk is seen beside the cards and between them, as in the Claude app; it's paler only below the field, by the system's bar. */
private fun Modifier.palerBelow(
    ground: Color,
    whole: Boolean,
    bottom: WindowInsets,
) = drawBehind {
    if (whole) return@drawBehind drawRect(ground)
    goesUnder(ground, size.height - bottom.getBottom(this) - FOOT.toPx(), 0.55f, 0.85f)
}

/** What's under a field that ends at [end] goes away behind it, down to the screen's edge; above it there's nothing over it. */
internal fun DrawScope.goesUnder(
    ground: Color,
    end: Float,
    atField: Float = 1f,
    atEdge: Float = 1f,
) {
    val from = (end - 28.dp.toPx()).coerceAtLeast(0f)
    if (end > from) drawRect(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 1f to ground.copy(alpha = atField), startY = from, endY = end), Offset(0f, from), Size(size.width, end - from))
    if (size.height > end) drawRect(Brush.verticalGradient(0f to ground.copy(alpha = atField), 1f to ground.copy(alpha = atEdge), startY = end, endY = size.height), Offset(0f, end), Size(size.width, size.height - end))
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

/** Its [title] is in the middle of what the buttons leave it, and of the screen where they're at one side only. */
@Composable
internal fun Heading(
    modifier: Modifier,
    before: @Composable () -> Unit,
    title: @Composable () -> Unit,
    after: @Composable () -> Unit,
    /** What's in [after] are buttons, not words that come and go. */
    between: Boolean = true,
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
        val middleOf = if (between && from > 0 && to < limits.maxWidth) from + to else limits.maxWidth
        words.placeRelative(((middleOf - words.width) / 2).coerceAtMost(to - words.width).coerceAtLeast(from), (height - words.height) / 2)
        x = to
        for (one in right) {
            one.placeRelative(x, (height - one.height) / 2)
            x += one.width
        }
    }
}
