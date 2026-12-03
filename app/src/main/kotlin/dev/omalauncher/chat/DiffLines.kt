package dev.omalauncher.chat

/** Fork: a line of a diff, for reading. */
internal class DiffLine(
    /** '+', '-', ' ' for one that stays, or [GAP] where some aren't shown. */
    val mark: Char,
    val text: String,
    /** Its numbers, as it was and as it is; for a [GAP], the next line's. 0 when that's not known. */
    val before: Int,
    val now: Int,
    val shades: List<Shaded> = emptyList(),
    /** What's different in it from the line it was, or became. */
    val changed: List<IntRange> = emptyList(),
) {
    companion object {
        const val GAP = '⋯'
    }
}

internal sealed interface DiffRow {
    val key: Any

    class Line(
        val line: DiffLine,
        override val key: Any,
    ) : DiffRow

    class Hidden(
        /** To give to [openedRows]. */
        val gap: Int,
        /** 0 when it's not known how many. */
        val count: Int,
        val opens: Boolean,
        override val key: Any,
    ) : DiffRow
}

/** Of a [LineDiff]'s text, or what [toolDetail] makes of an edit, without the path. Colored up to [MAX_SHADED] signs. */
internal fun diffLines(
    edit: List<String>,
    path: String,
): List<DiffLine> {
    val out = ArrayList<DiffLine>()
    var before = 0
    var now = 0
    for (line in edit) {
        val mark = line.firstOrNull() ?: ' '
        if (mark == DiffLine.GAP) {
            val at = line.split(' ').mapNotNull { it.toIntOrNull() }
            before = at.getOrElse(0) { 0 }
            now = at.getOrElse(1) { 0 }
            out += DiffLine(mark, "", before, now)
            continue
        }
        out += DiffLine(mark, line.drop(2), if (mark == '+') 0 else before, if (mark == '-') 0 else now)
        if (before > 0 && mark != '+') before++
        if (now > 0 && mark != '-') now++
    }
    val changed = changedWithin(out)
    val language = CodeShades.languageOf(path, out.firstOrNull { it.mark != DiffLine.GAP && it.now <= 1 }?.text.orEmpty())
    val shades = if (language == null || edit.sumOf { it.length } > MAX_SHADED) emptyMap() else shaded(out, language)
    return out.mapIndexed { i, l -> if (i in changed || i in shades) DiffLine(l.mark, l.text, l.before, l.now, shades[i].orEmpty(), changed[i].orEmpty()) else l }
}

internal const val MAX_SHADED = 40_000

/** Each run of lines is read twice, as it was and as it is, so that what goes on over several lines is seen. */
private fun shaded(
    lines: List<DiffLine>,
    language: String,
): Map<Int, List<Shaded>> {
    val out = HashMap<Int, List<Shaded>>()
    val stars = CodeShades.stars(language)
    var i = 0
    while (i < lines.size) {
        val from = i
        while (i < lines.size && lines[i].mark != DiffLine.GAP) i++
        for (side in "-+") {
            val mine = (from until i).filter { lines[it].mark == side || lines[it].mark == ' ' }
            if (mine.none { lines[it].mark == side } && side == '-') continue
            val all = byLine(CodeShades.of(language, mine.joinToString("\n") { lines[it].text }), mine.map { lines[it].text })
            for ((n, at) in mine.withIndex()) {
                val text = lines[at].text
                // The comment's beginning isn't here.
                out[at] = if (stars && text.trimStart().let { it == "*" || it.startsWith("* ") || it.startsWith("*/") }) listOf(Shaded(0, text.length, Shade.Comment)) else all[n]
            }
        }
        i++
    }
    return out
}

internal fun byLine(
    shades: List<Shaded>,
    lines: List<String>,
): List<List<Shaded>> {
    var at = 0
    var next = 0
    return lines.map { line ->
        val end = at + line.length
        val mine = ArrayList<Shaded>()
        while (next < shades.size && shades[next].to <= at) next++
        var i = next
        while (i < shades.size && shades[i].from < end) {
            val s = shades[i++]
            mine += Shaded((s.from - at).coerceAtLeast(0), (s.to - at).coerceAtMost(line.length), s.shade)
        }
        at = end + 1
        mine
    }
}

/** For lines that took others' place: which of their words are other. Nothing where the whole line is. */
private fun changedWithin(lines: List<DiffLine>): Map<Int, List<IntRange>> {
    val out = HashMap<Int, List<IntRange>>()
    var i = 0
    while (i < lines.size) {
        if (lines[i].mark != '-') {
            i++
            continue
        }
        val gone = i
        while (i < lines.size && lines[i].mark == '-') i++
        val come = i
        while (i < lines.size && lines[i].mark == '+') i++
        for (n in 0 until minOf(come - gone, i - come)) {
            val (a, b) = wordsChanged(lines[gone + n].text, lines[come + n].text) ?: continue
            if (a.isNotEmpty()) out[gone + n] = a
            if (b.isNotEmpty()) out[come + n] = b
        }
    }
    return out
}

private val WORD = Regex("[\\p{L}\\p{N}_]+|\\s+|.")

/** What's only in [before] and what's only in [now], or null if they've too little in common to be one line changed. */
internal fun wordsChanged(
    before: String,
    now: String,
): Pair<List<IntRange>, List<IntRange>>? {
    if (before.isBlank() || now.isBlank() || before.length > LineDiff.MAX_LINE || now.length > LineDiff.MAX_LINE) return null
    val a = ArrayList<IntRange>()
    val b = ArrayList<IntRange>()
    var atA = 0
    var atB = 0
    var same = 0
    for ((mark, word) in LineDiff.middle(WORD.findAll(before).map { it.value }.toList(), WORD.findAll(now).map { it.value }.toList())) {
        if (mark == '-') a += atA until atA + word.length
        if (mark == '+') b += atB until atB + word.length
        if (mark == ' ' && word.isNotBlank()) same += word.length
        if (mark != '+') atA += word.length
        if (mark != '-') atB += word.length
    }
    if (same * 2 < maxOf(before.count { !it.isWhitespace() }, now.count { !it.isWhitespace() })) return null
    return joined(a, before) to joined(b, now)
}

/** With only a space or a sign between them they're one. */
private fun joined(
    ranges: List<IntRange>,
    text: String,
): List<IntRange> {
    val out = ArrayList<IntRange>()
    for (r in ranges) {
        val last = out.lastOrNull()
        if (last != null && (r.first - last.last <= 2 || text.substring(last.last + 1, r.first).isBlank())) out[out.lastIndex] = last.first..r.last else out += r
    }
    return out
}

/** Whether [lines] show the file as it is, so that what's between them can be taken from it. */
internal fun fits(
    lines: List<DiffLine>,
    file: List<String>,
) = lines.any { it.now > 0 } && lines.all { it.mark == '-' || it.mark == DiffLine.GAP || it.now in 1..file.size && file[it.now - 1].take(LineDiff.MAX_LINE) == it.text }

/** As many lines of a gap at a time, next to each of those it's between. */
internal const val GAP_STEP = 12

/** [lines] with what was asked to be seen of the gaps between them: [more] says how many times, for each. */
internal fun openedRows(
    edit: Int,
    lines: List<DiffLine>,
    /** Null when it isn't what they show. */
    file: List<String>?,
    more: Map<Int, Int>,
): List<DiffRow> {
    val out = ArrayList<DiffRow>()
    // The numbers of the line that comes next, as it was and as it is.
    var before = 1
    var now = 1
    var run = 0

    fun gap(
        next: Int,
        end: Boolean,
    ) {
        val id = edit * 10_000 + run++
        val hidden = next - now
        if (hidden <= 0) return
        val step = (more[id] ?: 0) * GAP_STEP
        val shift = before - now
        val first = now

        fun add(range: IntRange) {
            if (file != null) for (n in range) out += DiffRow.Line(DiffLine(' ', file[n - 1].take(LineDiff.MAX_LINE), n + shift, n), "$edit+$n")
        }
        // Nothing is over the first or under the last to go on from.
        val top = if (first == 1) 0 else step
        val bottom = if (end) 0 else step
        // A line saying that there's a line is no shorter than it.
        if (file != null && hidden <= top + bottom + 1) return add(first until next)
        add(first until first + top)
        out += DiffRow.Hidden(id, hidden - top - bottom, file != null, "gap$id")
        add(next - bottom until next)
    }
    for ((i, line) in lines.withIndex()) {
        if (line.mark != DiffLine.GAP) {
            if (line.mark != '+') before++
            if (line.mark != '-') now++
            out += DiffRow.Line(line, "$edit:$i")
        } else if (line.now == 0) {
            if (i > 0) out += DiffRow.Hidden(0, 0, false, "cut$edit:$i")
        } else {
            gap(line.now, end = false)
            before = line.before
            now = line.now
        }
    }
    if (file != null) gap(file.size + 1, end = true)
    return out
}
