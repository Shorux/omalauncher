package dev.omalauncher.ui.chat

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.ui.Palette

/** Fork: the markdown Claude writes; what isn't known stays as written. */
internal sealed interface Block {
    data class Heading(
        val level: Int,
        val text: String,
    ) : Block

    data class Paragraph(
        val text: String,
    ) : Block

    data class Item(
        val mark: String,
        val depth: Int,
        val text: String,
    ) : Block

    data class Quote(
        val text: String,
    ) : Block

    data class Code(
        val language: String,
        val text: String,
    ) : Block

    data class Table(
        val rows: List<List<String>>,
    ) : Block

    data class Picture(
        val path: String,
    ) : Block

    data object Rule : Block
}

private val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*$")
private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")
private val PICTURE = Regex("^\\s*!\\[[^\\]]*\\]\\(((?:/|~/)[^)\\s]+)\\)\\s*$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val FENCE = Regex("^\\s*(```+|~~~+)\\s*([^`\\s]*).*$")
private val TABLE_LINE = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

internal fun blocks(source: String): List<Block> {
    val out = ArrayList<Block>()
    val paragraph = ArrayList<String>()

    fun flush() {
        if (paragraph.isNotEmpty()) out += Block.Paragraph(paragraph.joinToString("\n"))
        paragraph.clear()
    }
    val lines = source.lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i++]
        val fence = FENCE.find(line)
        if (fence != null) {
            flush()
            val mark = fence.groupValues[1]
            val code = ArrayList<String>()
            while (i < lines.size && !(lines[i].trim().startsWith(mark) && lines[i].trim().all { it == mark[0] })) code += lines[i++]
            i++
            out += Block.Code(fence.groupValues[2], code.joinToString("\n"))
            continue
        }
        if (line.isBlank()) {
            flush()
            continue
        }
        val heading = HEADING.find(line)
        if (heading != null) {
            flush()
            out += Block.Heading(heading.groupValues[1].length, heading.groupValues[2])
            continue
        }
        val picture = PICTURE.find(line)
        if (picture != null) {
            flush()
            out += Block.Picture(picture.groupValues[1].replaceFirst(Regex("^~"), "/root"))
            continue
        }
        if (RULE.matches(line)) {
            flush()
            out += Block.Rule
            continue
        }
        if ('|' in line && i < lines.size && '|' in lines[i] && TABLE_LINE.matches(lines[i])) {
            flush()
            val rows = arrayListOf(cells(line))
            i++
            while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) rows += cells(lines[i++])
            out += Block.Table(rows)
            continue
        }
        if (line.trimStart().startsWith(">")) {
            flush()
            val quote = arrayListOf(line)
            while (i < lines.size && lines[i].trimStart().startsWith(">")) quote += lines[i++]
            out += Block.Quote(quote.joinToString("\n") { it.trimStart().removePrefix(">").trim() })
            continue
        }
        val item = ITEM.find(line)
        if (item != null) {
            flush()
            val (indent, mark, text) = item.destructured
            val depth = (indent.replace("\t", "    ").length / 2).coerceAtMost(4)
            val box = if (text.startsWith("[ ] ")) "☐" else if (text.startsWith("[x] ", ignoreCase = true)) "☑" else null
            out += Block.Item(box ?: if (mark[0].isDigit()) mark else "•", depth, if (box == null) text else text.drop(4))
            continue
        }
        val last = out.lastOrNull()
        // A list item's next line.
        if (paragraph.isEmpty() && last is Block.Item && line.startsWith("  ") && lines[i - 2].isNotBlank()) {
            out[out.lastIndex] = last.copy(text = last.text + "\n" + line.trim())
            continue
        }
        paragraph += line.trimEnd()
    }
    flush()
    return out
}

private fun cells(line: String): List<String> =
    line
        .trim()
        .removePrefix("|")
        .removeSuffix("|")
        .replace("\\|", "\u0000")
        .split('|')
        .map { it.trim().replace('\u0000', '|').replace(Regex("<br\\s*/?>"), "\n") }

private val INLINE =
    Regex(
        "(`+)(.+?)\\1(?!`)" +
            "|\\*\\*(.+?)\\*\\*(?!\\*)" +
            "|(?<![\\w*])\\*([^\\s*](?:[^*\\n]*[^\\s*])?)\\*(?![\\w*])" +
            "|(?<!\\w)_([^\\s_](?:[^_\\n]*[^\\s_])?)_(?!\\w)" +
            "|~~(.+?)~~" +
            "|\\[([^\\]\\n]+)\\]\\(([^)\\s]+)[^)]*\\)" +
            "|(https?://[^\\s<>()\\[\\]]*[^\\s<>()\\[\\].,;:!?'\"»])",
        RegexOption.DOT_MATCHES_ALL,
    )

internal fun styled(
    text: String,
    accent: Color,
    codeBackground: Color,
    onFile: (String) -> Unit,
): AnnotatedString = buildAnnotatedString { spans(text, accent, codeBackground, onFile) }

/** A file's path, with the line Claude names after it. */
private val FILE = Regex("^(~|/root|/tmp|/sdcard|/etc)/[^\\s:]*[^\\s:/](:\\d+)?$")

private fun file(
    path: String,
    style: TextLinkStyles,
    onFile: (String) -> Unit,
) = LinkAnnotation.Clickable(path, style) { onFile(path.replace(Regex(":\\d+$"), "").replaceFirst(Regex("^~"), "/root")) }

private fun AnnotatedString.Builder.spans(
    text: String,
    accent: Color,
    code: Color,
    onFile: (String) -> Unit,
) {
    val link = TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))
    var at = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(at, m.range.first))
        at = m.range.last + 1
        val g = m.groupValues
        when {
            g[2].isNotEmpty() -> {
                val style = SpanStyle(fontFamily = FontFamily.Monospace, background = code, fontSize = 0.92.em)
                val path = g[2].trim()
                if (FILE.matches(path)) withLink(file(path, TextLinkStyles(style.copy(color = accent)), onFile)) { append(path) } else withStyle(style) { append(path) }
            }
            g[3].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { spans(g[3], accent, code, onFile) }
            g[4].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[4], accent, code, onFile) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[5], accent, code, onFile) }
            g[6].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { spans(g[6], accent, code, onFile) }
            g[7].isNotEmpty() ->
                if (g[8].startsWith("http://") || g[8].startsWith("https://")) {
                    withLink(LinkAnnotation.Url(g[8], link)) { spans(g[7], accent, code, onFile) }
                } else if (FILE.matches(g[8])) {
                    withLink(file(g[8], link, onFile)) { append(g[7]) }
                } else {
                    withStyle(SpanStyle(color = accent)) { append(g[7]) }
                }
            g[9].isNotEmpty() -> withLink(LinkAnnotation.Url(g[9], link)) { append(g[9]) }
            else -> append(m.value)
        }
    }
    append(text.substring(at))
}

@Composable
internal fun Markdown(
    source: String,
    style: TextStyle,
    /** The message's it is of. */
    key: Long = 0,
) {
    val blocks = remember(source) { blocks(source) }
    val accent = Palette.accent
    val code = Palette.foreground.copy(alpha = 0.1f)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((i, block) in blocks.withIndex()) FoundBlock(key, i) {
            when (block) {
                is Block.Heading -> {
                    val size = when (block.level) { 1 -> 22.sp; 2 -> 20.sp; else -> 17.sp }
                    Inline(block.text, style.copy(fontSize = size, lineHeight = size * 1.3f, fontWeight = FontWeight.Bold), accent, code, Modifier.padding(top = 4.dp))
                }
                is Block.Paragraph -> Inline(block.text, style, accent, code)
                is Block.Item ->
                    Row(Modifier.padding(start = (block.depth * 16).dp)) {
                        BasicText(block.mark, Modifier.width(if (block.mark == "•") 18.dp else 28.dp), style = style.copy(color = accent))
                        Inline(block.text, style, accent, code, Modifier.weight(1f))
                    }
                is Block.Quote ->
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(accent))
                        Inline(block.text, style.copy(color = style.color.copy(alpha = 0.8f)), accent, code, Modifier.padding(start = 12.dp))
                    }
                is Block.Picture -> Thumbnail(block.path)
                is Block.Code -> CodeCard(block.language, block.text)
                is Block.Table -> TableCard(block.rows, style, accent, code)
                Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.foreground.copy(alpha = 0.15f)))
            }
        }
    }
}

/** A paragraph of the message [key], with the words looked for marked and come to. */
@Composable
internal fun FoundBlock(
    key: Long,
    block: Int,
    content: @Composable () -> Unit,
) {
    val finding = LocalFinding.current
    val here = finding?.at?.let { it.key == key && it.block == block } == true
    val words = finding?.words?.takeIf { it.length >= FIND_FROM }?.let { FoundWords(it, here) }
    val place =
        if (finding == null || !here) {
            Modifier
        } else {
            Modifier.bringIntoViewRequester(finding.place).onSizeChanged {
                finding.width = it.width
                finding.height = it.height
            }
        }
    Box(place) { CompositionLocalProvider(LocalFoundWords provides words, content = content) }
}

@Composable
private fun Inline(
    text: String,
    style: TextStyle,
    accent: Color,
    code: Color,
    modifier: Modifier = Modifier,
) {
    val openFile = LocalOpenFile.current
    val found = LocalFoundWords.current
    val onAccent = Palette.background
    val shown = remember(text, accent, code, openFile, found, onAccent) { styled(text, accent, code, openFile).let { if (found == null) it else it.marked(found, accent, onAccent) } }
    BasicText(shown, modifier, style = style)
}

@Composable
internal fun CodeCard(
    /** Over the text with a button to copy it; without one there's only the text, to select. */
    title: String?,
    text: String,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f))) {
        if (title != null) Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(title, Modifier.weight(1f), style = Sans.copy(fontSize = 12.sp, color = Faint), maxLines = 1)
            Box(Modifier.clip(RoundedCornerShape(20.dp)).clickable { copyText(context, text) }.padding(horizontal = 12.dp, vertical = 10.dp)) {
                BasicText(stringResource(R.string.chat_copy), style = Sans.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Palette.accent))
            }
        }
        Box(Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = if (title == null) 14.dp else 0.dp, bottom = 14.dp)) {
            if (title == null) SelectionContainer { BasicText(text, style = CodeStyle, softWrap = false) } else BasicText(withFound(text), style = CodeStyle, softWrap = false)
        }
    }
}

@Composable
private fun TableCard(
    rows: List<List<String>>,
    style: TextStyle,
    accent: Color,
    code: Color,
) {
    val columns = rows.maxOf { it.size }
    // Up to three columns share the width; more scroll sideways.
    val scrolls = columns > 3
    val cell = style.copy(fontSize = 14.sp, lineHeight = 19.sp)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.05f))) {
        Column(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()) {
            rows.forEachIndexed { r, row ->
                Row(Modifier.background(if (r == 0) Palette.foreground.copy(alpha = 0.06f) else Color.Transparent)) {
                    for (c in 0 until columns) {
                        Inline(
                            row.getOrElse(c) { "" },
                            if (r == 0) cell.copy(fontWeight = FontWeight.SemiBold) else cell,
                            accent,
                            code,
                            (if (scrolls) Modifier.width(150.dp) else Modifier.weight(1f)).padding(horizontal = if (columns == 3) 8.dp else 12.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }
    }
}
