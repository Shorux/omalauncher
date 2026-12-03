package dev.omalauncher.chat

/** Fork: what makes one text of another, the way a diff shows it: "+ ", "- " and a few lines around. */
internal class LineDiff(
    /** Each run of its lines is under one of [GAP] and the numbers of the next line, as it was and as it is. */
    val numbered: String,
    val added: Int,
    val removed: Int,
) {
    val text: String get() = numbered.lineSequence().drop(1).joinToString("\n") { if (it.startsWith(GAP)) GAP else it }

    companion object {
        const val GAP = "⋯"
        private const val AROUND = 2
        private const val MAX_STEPS = 800
        const val MAX_LINE = 400

        fun lines(text: String) = if (text.isEmpty()) emptyList() else text.removeSuffix("\n").split('\n')

        fun of(
            before: String,
            after: String,
        ): LineDiff {
            val a = lines(before)
            val b = lines(after)
            var head = 0
            while (head < a.size && head < b.size && a[head] == b[head]) head++
            var tail = 0
            while (tail < a.size - head && tail < b.size - head && a[a.size - 1 - tail] == b[b.size - 1 - tail]) tail++
            val marks = ArrayList<Pair<Char, String>>()
            for (i in 0 until head) marks += ' ' to a[i]
            marks += middle(a.subList(head, a.size - tail), b.subList(head, b.size - tail))
            for (i in a.size - tail until a.size) marks += ' ' to a[i]
            val shown = BooleanArray(marks.size)
            marks.forEachIndexed { i, (mark, _) -> if (mark != ' ') for (n in (i - AROUND).coerceAtLeast(0)..(i + AROUND).coerceAtMost(marks.size - 1)) shown[n] = true }
            val out = ArrayList<String>()
            var before = 1
            var now = 1
            for (i in marks.indices) {
                val mark = marks[i].first
                if (shown[i]) {
                    if (i == 0 || !shown[i - 1]) out += "$GAP $before $now"
                    out += mark + " " + marks[i].second.take(MAX_LINE)
                }
                if (mark != '+') before++
                if (mark != '-') now++
            }
            return LineDiff(out.joinToString("\n"), marks.count { it.first == '+' }, marks.count { it.first == '-' })
        }

        /** Myers' shortest way from [a] to [b]; when they have too little in common, all of one for all of the other. */
        fun middle(
            a: List<String>,
            b: List<String>,
        ): List<Pair<Char, String>> {
            val all = a.map { '-' to it } + b.map { '+' to it }
            if (a.isEmpty() || b.isEmpty()) return all
            val most = minOf(a.size + b.size, MAX_STEPS)
            val reach = IntArray(2 * most + 3)
            val mid = most + 1
            val trace = ArrayList<IntArray>()
            for (d in 0..most) {
                // What step d starts from: diagonals -d-1..d+1.
                trace += reach.copyOfRange(mid - d - 1, mid + d + 2)
                for (k in -d..d step 2) {
                    var x = if (k == -d || k != d && reach[mid + k - 1] < reach[mid + k + 1]) reach[mid + k + 1] else reach[mid + k - 1] + 1
                    while (x < a.size && x - k < b.size && a[x] == b[x - k]) x++
                    reach[mid + k] = x
                    if (x >= a.size && x - k >= b.size) return back(a, b, trace)
                }
            }
            return all
        }

        private fun back(
            a: List<String>,
            b: List<String>,
            trace: List<IntArray>,
        ): List<Pair<Char, String>> {
            val out = ArrayList<Pair<Char, String>>()
            var x = a.size
            var y = b.size
            for (d in trace.indices.reversed()) {
                val from = trace[d]

                fun at(k: Int) = from[k + d + 1]
                val k = x - y
                val down = k == -d || k != d && at(k - 1) < at(k + 1)
                val px = if (d == 0) 0 else if (down) at(k + 1) else at(k - 1)
                val py = if (d == 0) 0 else px - (if (down) k + 1 else k - 1)
                while (x > px && y > py) {
                    out += ' ' to a[--x]
                    y--
                }
                if (d == 0) break
                if (down) out += '+' to b[--y] else out += '-' to a[--x]
            }
            return out.asReversed().toList()
        }
    }
}
