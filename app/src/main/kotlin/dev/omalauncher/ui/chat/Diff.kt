package dev.omalauncher.ui.chat

import android.util.LruCache
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.omalauncher.R
import dev.omalauncher.chat.ChatUndone
import dev.omalauncher.chat.DiffLine
import dev.omalauncher.chat.DiffRow
import dev.omalauncher.chat.FileChange
import dev.omalauncher.chat.LineDiff
import dev.omalauncher.chat.diffLines
import dev.omalauncher.chat.fits
import dev.omalauncher.chat.openedRows
import dev.omalauncher.theme.Palette
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fork: how changes of files are read; what was chosen for one is so for those after it. */
internal object DiffLook {
    /** Long lines go on under themselves: on a phone, most are long. */
    var wraps by mutableStateOf(true)
}

private fun groundOf(
    line: DiffLine,
    tones: Tone.Code,
) = if (line.mark == '+') tones.plusGround else if (line.mark == '-') tones.minusGround else Color.Transparent

@Composable
private fun words(line: DiffLine): AnnotatedString {
    val tones = Tone.code
    return remember(line, tones) { AnnotatedString(line.text).shaded(line.shades, tones, line.changed, markOf(if (line.mark == '+') tones.plusMark else tones.minusMark, tones.words)) }
}

/** Said, as the color under it can't be heard. */
@Composable
private fun Sign(
    mark: Char,
    modifier: Modifier = Modifier,
) {
    val tones = Tone.code
    val about = if (mark == ' ') null else stringResource(if (mark == '+') R.string.chat_line_added else R.string.chat_line_removed)
    BasicText(if (mark == '-') "−" else mark.toString(), modifier.clearAndSetSemantics { if (about != null) contentDescription = about }, style = CodeStyle.copy(color = if (mark == '+') tones.plus else tones.minus))
}

private const val MAX_LINES = 200

/** A file's path, then its lines taken out and put in. */
@Composable
internal fun Change(detail: String) {
    val all = remember(detail) { detail.lines() }
    val lines = remember(all) { diffLines(all.drop(1).take(MAX_LINES), all.first()) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f))) {
        val openFile = LocalOpenFile.current
        BasicText(folderName(all.first()), Modifier.fillMaxWidth().clickable { openFile(all.first()) }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Faint))
        val scroll = rememberScrollState()
        BoxWithConstraints {
            val whole = maxWidth
            Column(Modifier.sideways(scroll).widthIn(min = whole).width(IntrinsicSize.Max).padding(bottom = 10.dp)) {
                for (line in lines) {
                    if (line.mark == DiffLine.GAP) {
                        BasicText(LineDiff.GAP, Modifier.padding(horizontal = 14.dp, vertical = 2.dp), style = CodeStyle.copy(color = Faint))
                        continue
                    }
                    Row(Modifier.fillMaxWidth().background(groundOf(line, Tone.code)).padding(horizontal = 14.dp, vertical = 1.dp)) {
                        Sign(line.mark, Modifier.padding(end = 8.dp))
                        BasicText(words(line), style = CodeStyle.copy(color = Tone.code.words), softWrap = false)
                    }
                }
            }
        }
        if (all.size - 1 > MAX_LINES) BasicText(stringResource(R.string.chat_lines_more, all.size - 1 - MAX_LINES), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Faint))
    }
}

private class Edits(
    /** Of each time it was changed. */
    val lines: List<List<DiffLine>>,
)

private val known = LruCache<List<String>, Edits>(40)

private fun edits(change: FileChange) = known[change.edits] ?: Edits(change.edits.map { diffLines(it.lines().drop(1), change.path) }).also { known.put(change.edits, it) }

/** Read in no more than a frame or two. */
private const val AT_ONCE = 4_000

private const val MAX_FILE = 600_000L

/** All that was done to a file. */
@Composable
internal fun DiffPage(change: FileChange) {
    val store = LocalStore.current
    if (change.edits.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val gone = change.what == ChatUndone.What.Deleted
            if (!isImage(change.path) || gone) BasicText(stringResource(R.string.chat_made_unseen), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint))
            if (!gone) if (isImage(change.path)) Thumbnail(change.path) else FileCard(change.path, shares = true)
        }
        return
    }
    val read by produceState(remember(change) { if (change.edits.sumOf { it.length } <= AT_ONCE) edits(change) else known[change.edits] }, change) { if (value == null) value = withContext(Dispatchers.Default) { edits(change) } }
    val edits = read ?: return
    // What's around the changes is in the file, while it's still as they left it.
    val file by produceState<List<String>?>(null, change) {
        value = withContext(Dispatchers.IO) { runCatching { store.file(change.path)?.takeIf { it.length() in 1..MAX_FILE }?.readText()?.let { LineDiff.lines(it) } }.getOrNull() }
    }
    val more = remember(change) { mutableStateMapOf<Int, Int>() }
    val rows by remember(edits) {
        derivedStateOf {
            edits.lines.mapIndexed { n, lines -> openedRows(n, lines, file?.takeIf { fits(lines, it) }, more) }
        }
    }
    val scroll = rememberScrollState()
    val wraps = DiffLook.wraps
    val most = remember(edits) { edits.lines.maxOf { l -> l.maxOfOrNull { maxOf(it.now, it.before) } ?: 0 } }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = CodeStyle
    val sign = remember(density, style) { with(density) { measurer.measure("0", style).size.width.toDp() } }
    // Smaller than the code, by as much as the numbers' letters are.
    val numbers = if (most == 0) 0.dp else sign * most.toString().length * 0.85f + 8.dp
    val gutter = numbers + sign + 14.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val whole = maxWidth
        val wide =
            if (wraps) {
                whole
            } else {
                val longest = remember(rows, density, style) { rows.asSequence().flatten().mapNotNull { (it as? DiffRow.Line)?.line?.text }.sortedByDescending { it.length }.take(3).maxOfOrNull { measurer.measure(it, style, softWrap = false).size.width } ?: 0 }
                maxOf(whole, gutter + with(density) { longest.toDp() } + 16.dp)
            }
        SelectionContainer(if (wraps) Modifier else Modifier.horizontalScroll(scroll)) {
            LazyColumn(Modifier.width(wide), contentPadding = PaddingValues(bottom = 24.dp)) {
                for ((n, edit) in rows.withIndex()) {
                    if (rows.size > 1) item(key = "edit$n") { Pinned(scroll, whole) { BasicText(stringResource(R.string.chat_edit_one, n + 1, rows.size), Modifier.padding(start = 18.dp, end = 18.dp, top = if (n == 0) 6.dp else 20.dp, bottom = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent)) } }
                    items(edit, key = { it.key }) { row ->
                        when (row) {
                            is DiffRow.Line -> LineRow(row.line, numbers, sign, scroll, wraps)
                            is DiffRow.Hidden -> Pinned(scroll, whole) { HiddenRow(row) { more[row.gap] = (more[row.gap] ?: 0) + 1 } }
                        }
                    }
                }
            }
        }
    }
}

/** Stays while the code goes aside under it. */
@Composable
private fun Pinned(
    scroll: ScrollState,
    width: Dp,
    content: @Composable () -> Unit,
) = DisableSelection { Box(Modifier.width(width).graphicsLayer { translationX = scroll.value.toFloat() }) { content() } }

@Composable
private fun HiddenRow(
    row: DiffRow.Hidden,
    onClick: () -> Unit,
) = Box(
    Modifier.fillMaxWidth().background(Palette.foreground.copy(alpha = 0.05f)).then(if (row.opens) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = if (row.opens) 48.dp else 28.dp).padding(horizontal = 18.dp, vertical = 4.dp),
    contentAlignment = Alignment.CenterStart,
) { BasicText(if (row.count == 0) LineDiff.GAP else stringResource(if (row.opens) R.string.chat_lines_more else R.string.chat_lines_same, row.count), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = if (row.opens) FontWeight.Medium else FontWeight.Normal, color = if (row.opens) Palette.accent else Faint)) }

/** What goes on in the next line stays further in than where it began, so that how deep the code is can be seen. */
private fun under(text: String) = (7.8f * (text.takeWhile { it == ' ' || it == '\t' }.length.coerceAtMost(12) + 2)).sp

@Composable
private fun LineRow(
    line: DiffLine,
    numbers: Dp,
    sign: Dp,
    scroll: ScrollState,
    wraps: Boolean,
) {
    val ground = groundOf(line, Tone.code)
    Row(Modifier.fillMaxWidth().background(ground)) {
        DisableSelection {
            // Over the code that goes aside under it.
            Row((if (wraps) Modifier else Modifier.zIndex(1f).graphicsLayer { translationX = scroll.value.toFloat() }.background(ground.compositeOver(Palette.background))).padding(vertical = 1.dp)) {
                if (numbers > 0.dp) {
                    BasicText(
                        (if (line.mark == '-') line.before else line.now).let { if (it > 0) it.toString() else "" },
                        Modifier.width(numbers).clearAndSetSemantics {},
                        style = CodeStyle.copy(fontSize = 11.sp, color = Faint, textAlign = TextAlign.End),
                        softWrap = false,
                    )
                }
                Sign(line.mark, Modifier.padding(start = 8.dp, end = 6.dp).width(sign))
            }
        }
        BasicText(words(line), (if (wraps) Modifier.weight(1f) else Modifier).padding(end = 12.dp, top = 1.dp, bottom = 1.dp), style = CodeStyle.copy(color = Tone.code.words, textIndent = if (wraps) TextIndent(restLine = under(line.text)) else null), softWrap = wraps)
    }
}
