package dev.omalauncher.ui.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.theme.Palette

/** Fork: the markdown Claude writes; what isn't known stays as written. */
internal sealed interface Block {
    /** The list item it goes on with, under its words. */
    val of: Item? get() = null

    data class Heading(
        val level: Int,
        val text: String,
    ) : Block

    data class Paragraph(
        val text: String,
        override val of: Item? = null,
    ) : Block

    data class Item(
        val mark: String,
        val depth: Int,
        val text: String,
    ) : Block

    /** Its words are markdown of their own. */
    data class Quote(
        val text: String,
        override val of: Item? = null,
    ) : Block

    data class Code(
        val language: String,
        val text: String,
        override val of: Item? = null,
    ) : Block

    data class Table(
        val rows: List<List<String>>,
        /** For each column whether it's numbers, put at its end: -1 is the start, 0 the middle. */
        val sides: List<Int> = emptyList(),
        override val of: Item? = null,
    ) : Block

    data class Picture(
        val path: String,
        override val of: Item? = null,
    ) : Block

    data object Rule : Block
}

// "## About C#" keeps its sign: what closes a heading has a space before it.
private val HEADING = Regex("^\\s{0,3}(#{1,6})\\s+(.*?)(?:\\s+#+)?\\s*$")
private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")

/** Phone's files have spaces and brackets in their names. */
private const val TARGET = "((?:[^()\\n]++|\\([^()\\n]*+\\))+)"
private val PICTURE = Regex("!\\[([^\\]\\n]*)\\]\\($TARGET\\)")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

// Three marks with words and three more after them are code in a line.
private val FENCE = Regex("^(\\s*)(`{3,}|~{3,})\\s*([^`\\s]*)[^`]*$")
private val TABLE_LINE = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

/** All of an answer is read anew with each word that comes, and most lines have nothing to look closer at. */
private fun fenceIn(line: String) = if ("```" in line || "~~~" in line) FENCE.find(line) else null

private fun indent(line: String) = line.takeWhile { it == ' ' || it == '\t' }.fold(0) { n, c -> n + if (c == '\t') 4 else 1 }

/** The way to a file of Linux's a link names, or null. */
private fun fileOf(target: String): String? =
    target(target).removePrefix("file://").takeIf { it.startsWith("/") || it.startsWith("~/") }?.let { it.replace("%20", " ").replaceFirst(Regex("^~"), "/root") }

/** Without brackets around it and a title after it. */
private fun target(raw: String) = raw.trim().replace(Regex("\\s+(\"[^\"]*\"|'[^']*')$"), "").removeSurrounding("<", ">")

internal fun blocks(source: String): List<Block> {
    val out = ArrayList<Block>()
    val paragraph = ArrayList<String>()
    // The items what comes may belong to, the outermost first, each with how far in its mark is.
    val within = ArrayList<Pair<Int, Block.Item>>()
    var of: Block.Item? = null

    fun flush() {
        if (paragraph.isNotEmpty()) out += Block.Paragraph(paragraph.joinToString("\n"), of)
        paragraph.clear()
    }

    /** What begins so far in goes on with the item it's under; nothing further in than an item ends the list. */
    fun belong(at: Int) {
        while (within.isNotEmpty() && at < within.last().first + 2) within.removeAt(within.lastIndex)
        of = within.lastOrNull()?.second
    }
    val lines = source.lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i++]
        val fence = fenceIn(line)
        if (fence != null) {
            flush()
            belong(indent(line))
            val (before, mark, language) = fence.destructured
            val code = ArrayList<String>()
            while (i < lines.size && !(lines[i].trim().startsWith(mark) && lines[i].trim().all { it == mark[0] })) code += lines[i++]
            i++
            // In a list it's as far in as the list is.
            out += Block.Code(language, code.joinToString("\n") { l -> l.drop(l.take(before.length).takeWhile { it == ' ' || it == '\t' }.length) }, of)
            continue
        }
        if (line.isBlank()) {
            flush()
            continue
        }
        val heading = if ('#' in line) HEADING.find(line) else null
        if (heading != null) {
            flush()
            within.clear()
            out += Block.Heading(heading.groupValues[1].length, heading.groupValues[2])
            continue
        }
        if (RULE.matches(line)) {
            flush()
            within.clear()
            out += Block.Rule
            continue
        }
        if ('|' in line && i < lines.size && '|' in lines[i] && TABLE_LINE.matches(lines[i])) {
            flush()
            belong(indent(line))
            val rows = arrayListOf(cells(line))
            val sides = cells(lines[i++]).map { if (!it.endsWith(":")) -1 else if (it.startsWith(":")) 0 else 1 }
            while (i < lines.size && '|' in lines[i] && lines[i].isNotBlank()) rows += cells(lines[i++])
            out += Block.Table(rows, if (sides.all { it < 0 }) emptyList() else sides, of)
            continue
        }
        if (line.trimStart().startsWith(">")) {
            flush()
            belong(indent(line))
            val quote = arrayListOf(line)
            while (i < lines.size && lines[i].trimStart().startsWith(">")) quote += lines[i++]
            out += Block.Quote(quote.joinToString("\n") { it.trimStart().removePrefix(">").removePrefix(" ").trimEnd() }, of)
            continue
        }
        val pictures = if ("![" !in line) emptyList() else PICTURE.findAll(line).mapNotNull { m -> fileOf(m.groupValues[2])?.let { m to it } }.toList()
        // They're seen under the words they're among.
        val words = if (pictures.isEmpty()) line else pictures.asReversed().fold(line) { l, (m, _) -> l.removeRange(m.range) }.trimEnd()
        val item = ITEM.find(words.ifBlank { line })
        if (item != null) {
            flush()
            val (before, mark, text) = item.destructured
            belong(indent(before))
            val box = if (text.startsWith("[ ] ")) "☐" else if (text.startsWith("[x] ", ignoreCase = true)) "☑" else null
            val one = Block.Item(box ?: if (mark[0].isDigit()) mark else "•", within.size.coerceAtMost(4), if (box == null) text else text.drop(4))
            within += indent(before) to one
            out += one
            for ((_, path) in pictures) out += Block.Picture(path, one)
            continue
        }
        if (pictures.isNotEmpty()) {
            if (paragraph.isEmpty()) belong(indent(line))
            if (words.isNotBlank()) paragraph += words.trim()
            flush()
            for ((_, path) in pictures) out += Block.Picture(path, of)
            continue
        }
        val last = out.lastOrNull()
        // A list item's next line.
        if (paragraph.isEmpty() && last is Block.Item && line.startsWith("  ") && lines[i - 2].isNotBlank()) {
            val more = last.copy(text = last.text + "\n" + line.trim())
            out[out.lastIndex] = more
            within[within.lastIndex] = within.last().first to more
            continue
        }
        if (paragraph.isEmpty()) {
            belong(indent(line))
            // Far in, and not in a list, is code.
            if (of == null && indent(line) >= 4) {
                val code = arrayListOf(line)
                while (i < lines.size && indent(lines[i]) >= 4 && lines[i].isNotBlank()) code += lines[i++]
                out += Block.Code("", code.joinToString("\n").trimIndent())
                continue
            }
        }
        paragraph += line.trim()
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

private val HALF_LINK = Regex("!?\\[([^\\]\\n]*)(\\]\\([^)\\n]*)?$")
private val HALF_MARK = Regex("^\\s*([-+]|\\d{1,3}[.)]|#{1,6}|>|[*_]{1,3}|`{1,2}|~{1,2})\\s*$")

/**
 * [source] while it's being written, as it will look once what it has begun is whole: else signs come and go, and lines
 * jump, with each bold word, link and table.
 */
internal fun settled(source: String): String {
    val lines = source.split('\n')
    val fence =
        lines.fold(null as String?) { open, line ->
            if (open == null) fenceIn(line)?.groupValues?.get(2) else open.takeUnless { line.trim().startsWith(it) && line.trim().all { c -> c == it[0] } }
        }
    // Code is as it is; only its end may be half there.
    if (fence != null) return if (lines.size > 1 && lines.last().trim().let { it.isNotEmpty() && it.length < fence.length && it.all { c -> c == fence[0] } }) lines.dropLast(1).joinToString("\n") else source
    var last = lines.last()
    val before = lines.dropLast(1)
    if (HALF_MARK.matches(last)) return before.joinToString("\n")
    val rows = if (last.isBlank()) before else lines
    val table = rows.takeLastWhile { it.trimStart().startsWith("|") }
    // Until the line under its head is there it's only a line of words.
    if (table.size == 1 || table.size == 2 && !(TABLE_LINE.matches(table[1]) && cells(table[0]).size == cells(table[1]).size)) return rows.dropLast(table.size).joinToString("\n")
    if (table.isNotEmpty()) return source
    // Of the paragraph: what's begun in a line may end in the next.
    val words = (before.takeLastWhile { it.isNotBlank() } + last).joinToString("\n").replace(Regex("(`+)(.+?)\\1(?!`)", RegexOption.DOT_MATCHES_ALL), "")
    val code = Regex("(?<!`)`[^`]*$").containsMatchIn(words)
    val bold = Regex("\\*\\*").findAll(if (code) words.substringBeforeLast('`') else words).count() % 2 == 1
    last = if (!code) HALF_LINK.replace(last) { if (it.value.startsWith("!")) "" else it.groupValues[1] } else if (last.endsWith('`')) last.dropLast(1) else "$last`"
    if (bold) {
        last = last.trimEnd()
        // Only begun, or half ended.
        last = if (last.endsWith("**")) last.dropLast(2) else if (last.endsWith('*')) "$last*" else "$last**"
    }
    return (before + last).joinToString("\n")
}

private val INLINE =
    Regex(
        // A sign that's meant as one.
        "\\\\([\\\\`*_{}\\[\\]()#+\\-.!|~<>])" +
            "|(`+)(.+?)\\2(?!`)" +
            "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*(?!\\*)" +
            "|(?<![\\p{L}\\p{N}_])__(?![a-z_]+__)(?=\\S)(.+?)(?<=\\S)__(?![\\p{L}\\p{N}_])" +
            "|(?<![\\w*])\\*([^\\s*](?:[^*\\n]*[^\\s*])?)\\*(?![\\w*])" +
            "|(?<!\\w)_([^\\s_](?:[^_\\n]*[^\\s_])?)_(?!\\w)" +
            "|~~(.+?)~~" +
            "|!?\\[([^\\]\\n]*)\\]\\($TARGET\\)" +
            "|<(https?://[^>\\s]+)>" +
            "|(https?://(?:[^\\s<>()\\[\\]]++|\\([^\\s<>()\\[\\]]*+\\))+)",
        RegexOption.DOT_MATCHES_ALL,
    )

internal fun styled(
    text: String,
    accent: Color,
    codeBackground: Color,
    onFile: (String) -> Unit,
): AnnotatedString = buildAnnotatedString { spans(text, accent, codeBackground, onFile) }

/** A file's path, with the lines Claude names after it. */
/** With a space in it only a file of the phone's: elsewhere that's a command and what's given to it. */
private val FILE = Regex("^(~|/root|/tmp|/sdcard|/etc|/usr|/var|/opt|/home)/[^\\s:*{}<>$|…]+(:\\d+(-\\d+)?)?$|^/sdcard/[^:*{}<>$|…\\n]+\\.[\\p{L}\\d]{1,8}$")
private val LINE_OF = Regex("(:\\d+(-\\d+)?|#L\\d+(-L?\\d+)?)$")
private val WEB = Regex("^(https?://|mailto:|tel:|sms:|tg:|geo:|market:)\\S+$")
private val OTHER = Regex("^(#|\\w+:)")

private fun file(
    path: String,
    style: TextLinkStyles,
    onFile: (String) -> Unit,
) = LinkAnnotation.Clickable(path, style) { onFile(path.replace(LINE_OF, "").replaceFirst(Regex("^~"), "/root")) }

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
            g[1].isNotEmpty() -> append(g[1])
            g[3].isNotEmpty() -> {
                val style = SpanStyle(fontFamily = FontFamily.Monospace, background = code, fontSize = 0.92.em)
                val words = g[3].trim()
                val linked = TextLinkStyles(style.copy(color = accent))
                when {
                    FILE.matches(words) -> withLink(file(words, linked, onFile)) { append(words) }
                    WEB.matches(words) -> withLink(LinkAnnotation.Url(words, linked)) { append(words) }
                    else -> withStyle(style) { append(words) }
                }
            }
            g[4].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { spans(g[4], accent, code, onFile) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { spans(g[5], accent, code, onFile) }
            g[6].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[6], accent, code, onFile) }
            g[7].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[7], accent, code, onFile) }
            g[8].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { spans(g[8], accent, code, onFile) }
            g[10].isNotEmpty() -> {
                val to = target(g[10])
                val name = g[9].ifBlank { to.substringAfterLast('/') }
                val path = fileOf(g[10])
                when {
                    WEB.matches(to) -> withLink(LinkAnnotation.Url(to, link)) { spans(name, accent, code, onFile) }
                    path != null -> withLink(file(path, link, onFile)) { spans(name, accent, code, onFile) }
                    // Nowhere to go to from here.
                    OTHER.containsMatchIn(to) || to.isEmpty() -> spans(name, accent, code, onFile)
                    // From the chat's folder.
                    else -> withLink(file(to.replace("%20", " "), link, onFile)) { spans(name, accent, code, onFile) }
                }
            }
            g[11].isNotEmpty() -> withLink(LinkAnnotation.Url(g[11], link)) { append(g[11]) }
            g[12].isNotEmpty() -> {
                // What ends the sentence isn't its.
                val url = g[12].trimEnd('.', ',', ':', ';', '!', '?', '\'', '"', '»', '”', '*', '_', '…')
                withLink(LinkAnnotation.Url(url, link)) { append(url) }
                append(g[12].substring(url.length))
            }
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var i = 0
        while (i < blocks.size) {
            val at = i++
            val block = blocks[at]
            // Pictures one after another are beside each other.
            val row = if (block is Block.Picture) arrayListOf(block.path) else null
            while (row != null && (blocks.getOrNull(i) as? Block.Picture)?.takeIf { it.of == block.of } != null) row += (blocks[i++] as Block.Picture).path
            if (row != null && row.size > 1) Box(Modifier.padding(start = block.of?.let { (it.depth * 16).dp + markWidth(it, style) } ?: 0.dp)) { PictureRow(row) } else FoundBlock(key, at) { Drawn(block, style) }
        }
    }
}

/** As wide as the mark of an item needs, in text of any size. */
@Composable
private fun markWidth(
    item: Block.Item,
    style: TextStyle,
): Dp = with(LocalDensity.current) { style.fontSize.toDp() } * if (item.mark == "•") 1.125f else 1.75f

@Composable
private fun Drawn(
    block: Block,
    style: TextStyle,
) {
    val of = block.of
    if (of == null) return Plain(block, style)
    Box(Modifier.padding(start = (of.depth * 16).dp + markWidth(of, style))) { Plain(block, style) }
}

@Composable
private fun Plain(
    block: Block,
    style: TextStyle,
) {
    val accent = Palette.accent
    val code = Palette.foreground.copy(alpha = 0.1f)
    when (block) {
        is Block.Heading -> {
            val size = when (block.level) { 1 -> 22.sp; 2 -> 20.sp; else -> 17.sp }
            Inline(block.text, style.copy(fontSize = size, lineHeight = size * 1.3f, fontWeight = FontWeight.Bold), accent, code, Modifier.padding(top = 4.dp).semantics { heading() })
        }
        is Block.Paragraph -> Inline(block.text, style, accent, code)
        is Block.Item ->
            Row(Modifier.padding(start = (block.depth * 16).dp)) {
                BasicText(block.mark, Modifier.widthIn(min = markWidth(block, style)), style = style.copy(color = accent), softWrap = false)
                Inline(block.text, style, accent, code, Modifier.weight(1f))
            }
        is Block.Quote -> {
            val inside = remember(block.text) { blocks(block.text) }
            val faint = style.copy(color = style.color.copy(alpha = style.color.alpha * 0.85f))
            Column(Modifier.fillMaxWidth().bar(accent).padding(start = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (one in inside) Drawn(one, faint) }
        }
        is Block.Picture -> Thumbnail(block.path)
        is Block.Code -> CodeCard(block.language.ifEmpty { stringResource(R.string.chat_code) }, block.text, language = block.language)
        is Block.Table -> TableCard(block, style, accent, code)
        Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.foreground.copy(alpha = 0.15f)))
    }
}

/** At its side, as high as what it's drawn for: what's inside may be a table, which can't be asked how high it'd be. */
internal fun Modifier.bar(color: Color) = drawBehind { drawRoundRect(color, Offset.Zero, Size(3.dp.toPx(), size.height), CornerRadius(1.5.dp.toPx())) }

/** A paragraph of the message [key], with the words looked for marked and come to. */
@Composable
internal fun FoundBlock(
    key: Long,
    block: Int,
    content: @Composable () -> Unit,
) {
    val finding = LocalFinding.current
    val here = finding?.at?.let { it.key == key && it.block == block } == true
    val words = finding?.words?.takeIf { it.length >= FIND_FROM && finding.what.quote == null }?.let { FoundWords(it, here) }
    val at = finding?.at
    val place = if (finding == null || at == null || !here) Modifier else Modifier.onGloballyPositioned { finding.place = at to it }
    val glowing = glowingIn(finding, key, block)
    val whole = glowing != null && glowing.unsure(key, block)
    Box(if (whole && finding != null) place.glowWhole(finding) else place) { CompositionLocalProvider(LocalFoundWords provides words, LocalGlowing provides glowing.takeIf { !whole }, content = content) }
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
    val glow = rememberGlowText()
    BasicText(shown, modifier.glow(glow), style = style, onTextLayout = glow.onLayout)
}

/** Where there's more to the side, it goes out softly: cut off at a space it'd look whole. */
internal fun Modifier.sideways(scroll: ScrollState) =
    graphicsLayer { compositingStrategy = if (scroll.canScrollForward) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            if (scroll.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - 28.dp.toPx(), size.width), blendMode = BlendMode.DstIn)
        }.horizontalScroll(scroll)

/** Longer than that it's words, not lines of a program or a table. */
private const val WORDS = 160

@Composable
internal fun CodeCard(
    /** Over the text with a button to copy it; without one there's only the text, to select. */
    title: String?,
    text: String,
    /** Whether long lines go on in the next one at first. */
    wraps: Boolean = title == null,
    /** Colored as that, if it's known. */
    language: String? = null,
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    var wrapped by remember { mutableStateOf(wraps) }
    // Some of its lines don't fit.
    var folds by remember { mutableStateOf(false) }
    val tap = rememberTap()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.07f))) {
        if (title != null) {
            FlowRow(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                DisableSelection { BasicText(title, Modifier.padding(end = 8.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint), maxLines = 1) }
                // Its buttons' names aren't words of the text.
                DisableSelection { Row {
                    if (if (wrapped) folds else scroll.maxValue in 1 until Int.MAX_VALUE) {
                        CodeAction(stringResource(if (wrapped) R.string.chat_code_lines else R.string.chat_code_wrap)) {
                            tap()
                            wrapped = !wrapped
                        }
                    }
                    CodeAction(stringResource(R.string.chat_copy)) { copyText(context, text) }
                } }
            }
        }
        Box((if (wrapped) Modifier else Modifier.sideways(scroll)).padding(start = 14.dp, end = 14.dp, top = if (title == null) 14.dp else 0.dp, bottom = 14.dp)) {
            val shown = colored(text, language)
            val glow = rememberGlowText()
            if (title == null) SelectionContainer { BasicText(shown, style = CodeStyle, softWrap = wrapped) } else BasicText(withFound(shown), Modifier.glow(glow), style = CodeStyle, softWrap = wrapped, onTextLayout = { glow.onLayout(it); folds = it.lineCount > text.count { c -> c == '\n' } + 1 })
        }
    }
}

/** What a tool gave: prose in one line isn't to be read through a slit. */
internal fun isWords(text: String) = text.lineSequence().any { it.length > WORDS }

@Composable
private fun CodeAction(
    text: String,
    onClick: () -> Unit,
) = Box(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
    BasicText(text, style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = Palette.accent), maxLines = 1)
}

/**
 * How wide each column is, of [whole]: as its words want when there's room, by how much they want when they can share it,
 * or, with no less than [least] of each left, wider than the screen. [want] is a column in one line, [word] its longest word.
 */
internal fun columnWidths(
    whole: Int,
    want: List<Int>,
    word: List<Int>,
    least: Int,
    most: Int,
): List<Int> {
    val need = want.indices.map { maxOf(minOf(want[it], least), minOf(word[it], most)) }
    val all = want.sum().coerceAtLeast(1)
    if (all <= whole) return want.map { it + ((whole - all) * it.toLong() / all).toInt() }
    val spare = whole - need.sum()
    if (spare < 0) return want.indices.map { maxOf(minOf(want[it], most), need[it]) }
    val more = want.indices.map { (want[it] - need[it]).coerceAtLeast(0) }
    val sum = more.sum().coerceAtLeast(1)
    return need.indices.map { need[it] + (spare * more[it].toLong() / sum).toInt() }
}

@Composable
private fun TableCard(
    table: Block.Table,
    style: TextStyle,
    accent: Color,
    code: Color,
) {
    val rows = table.rows
    val columns = rows.maxOf { it.size }
    val cell = style.copy(fontSize = 14.sp, lineHeight = 19.sp)
    val line = Palette.foreground.copy(alpha = 0.08f)
    val side = if (columns > 2) 10.dp else 12.dp
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.foreground.copy(alpha = 0.05f))) {
        Layout(
            {
                for ((r, row) in rows.withIndex()) {
                    for (c in 0 until columns) {
                        val align = when (table.sides.getOrElse(c) { -1 }) { 1 -> TextAlign.End; 0 -> TextAlign.Center; else -> TextAlign.Start }
                        Inline(row.getOrElse(c) { "" }, cell.copy(fontWeight = if (r == 0) FontWeight.SemiBold else cell.fontWeight, textAlign = align), accent, code, Modifier.padding(horizontal = side, vertical = 9.dp))
                    }
                }
                Box(Modifier.background(Palette.foreground.copy(alpha = 0.06f)))
                // Rows of several lines each would run together.
                for (r in 2 until rows.size) Box(Modifier.background(line))
            },
            // At least as wide as the card, and as much more as it needs.
            Modifier.fillMaxWidth().sideways(rememberScrollState()),
        ) { parts, limits ->
            val cells = parts.take(rows.size * columns)

            fun widest(of: (Int) -> Int) = (0 until columns).map { c -> rows.indices.maxOf { r -> of(r * columns + c) } }
            val sides = side.roundToPx() * 2
            val widths =
                columnWidths(
                    limits.minWidth,
                    widest { cells[it].maxIntrinsicWidth(Constraints.Infinity) },
                    widest { cells[it].minIntrinsicWidth(Constraints.Infinity) },
                    (if (columns > 3) 120.sp else 84.sp).roundToPx() + sides,
                    200.sp.roundToPx() + sides,
                )
            val drawn = cells.mapIndexed { n, one -> one.measure(Constraints.fixedWidth(widths[n % columns])) }
            val heights = rows.indices.map { r -> (0 until columns).maxOf { c -> drawn[r * columns + c].height } }
            val width = maxOf(widths.sum(), limits.minWidth)
            val head = parts[cells.size].measure(Constraints.fixed(width, heights[0]))
            val lines = parts.drop(cells.size + 1).map { it.measure(Constraints.fixed(width, 1.dp.roundToPx())) }
            layout(width, heights.sum()) {
                head.place(0, 0)
                var y = 0
                for (r in rows.indices) {
                    if (r > 1) lines[r - 2].place(0, y)
                    var x = 0
                    for (c in 0 until columns) {
                        drawn[r * columns + c].place(x, y)
                        x += widths[c]
                    }
                    y += heights[r]
                }
            }
        }
    }
}
