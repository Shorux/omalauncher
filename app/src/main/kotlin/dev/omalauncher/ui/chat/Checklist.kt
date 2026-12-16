package dev.omalauncher.ui.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatChecklist
import dev.omalauncher.theme.Palette

/**
 * Fork: Claude's plan over its work, as the Claude app draws it: done ones ticked and faint, the one it's at bright
 * with a ring going round while it works, those ahead faint in a dashed ring. The words say it too, not only marks.
 */
@Composable
internal fun Checklist(
    lines: List<ChatChecklist.Line>,
    live: Boolean,
) {
    val done = stringResource(R.string.chat_checklist_done)
    val now = stringResource(R.string.chat_checklist_now)
    val next = stringResource(R.string.chat_checklist_next)
    // The mark grows with the words and stands in the middle of the first line, whatever the font's size: the glyphs are
    // put in the middle of their line (not high in it, as by default), so its middle is that of the letters.
    val density = LocalDensity.current
    val lineHeight = with(density) { LINE.toDp() }
    val markSize = with(density) { MARK.toDp() }
    val style = Sans.copy(fontSize = 15.sp, lineHeight = LINE, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
    Column(Modifier.padding(vertical = 4.dp).fillMaxWidth().outlined().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in lines) {
            val state = line.state
            val about = (if (state == ChatChecklist.State.Done) done else if (state == ChatChecklist.State.Now) now else next) + ": " + line.text
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = about }, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.height(lineHeight), contentAlignment = Alignment.Center) { Mark(state, live, markSize) }
                BasicText(line.text, Modifier.weight(1f), style = style.copy(color = if (state == ChatChecklist.State.Now) Palette.foreground else Faint))
            }
        }
    }
}

@Composable
private fun Mark(
    state: ChatChecklist.State,
    live: Boolean,
    side: Dp,
) {
    val faint = Faint
    val bright = Palette.foreground
    val under = Palette.background
    when (state) {
        ChatChecklist.State.Done -> Box(Modifier.size(side).drawBehind { tick(faint, under) })
        ChatChecklist.State.Next ->
            Box(
                Modifier.size(side).drawBehind {
                    val width = 1.4.dp.toPx()
                    val dash = (Math.PI * (size.minDimension - width) / 16).toFloat()
                    drawCircle(faint, (size.minDimension - width) / 2, style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))))
                },
            )
        ChatChecklist.State.Now -> {
            val turn = if (live) rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing))).value else 0f
            Box(
                Modifier.size(side).drawBehind {
                    val width = 1.6.dp.toPx()
                    val inset = width / 2
                    drawCircle(bright.copy(alpha = 0.25f), (size.minDimension - width) / 2, style = Stroke(width))
                    drawArc(bright, turn - 90f, 270f, false, Offset(inset, inset), Size(size.width - width, size.height - width), style = Stroke(width, cap = StrokeCap.Round))
                },
            )
        }
    }
}

private val LINE = 21.sp
private val MARK = 16.sp

/** A filled ring with a tick cut out of it. */
private fun DrawScope.tick(
    color: Color,
    cut: Color,
) {
    drawCircle(color)
    val s = size.minDimension
    val path =
        androidx.compose.ui.graphics.Path().apply {
            moveTo(s * 0.28f, s * 0.52f)
            lineTo(s * 0.44f, s * 0.67f)
            lineTo(s * 0.73f, s * 0.36f)
        }
    drawPath(path, cut, style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}
