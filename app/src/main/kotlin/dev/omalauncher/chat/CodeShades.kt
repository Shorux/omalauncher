package dev.omalauncher.chat

/** Fork: what there's to tell apart in a text of code; few kinds, so that it stays quiet. */
internal enum class Shade {
    Comment,

    /** In quotes. */
    Text,

    /** The language's own, and what a value is named. */
    Word,

    /** Numbers and the like. */
    Value,

    Plus,
    Minus,
}

internal class Shaded(
    val from: Int,
    val to: Int,
    val shade: Shade,
)

/** Reads a program roughly, the way an eye does: wrong here and there, but quick, and never at a loss. */
internal object CodeShades {
    private class Grammar(
        words: String,
        values: String = "true false null",
        /** What a comment to the line's end begins with. */
        val line: List<String> = listOf("//"),
        /** Only after a space. */
        val spaced: Boolean = false,
        val block: Boolean = true,
        val quotes: String = "\"'",
        /** Quotes that may end in another line. */
        val long: String = "",
        val triple: Boolean = false,
        /** In ' there's one sign; it has other uses, too. */
        val chars: Boolean = false,
        /** What has a colon after it is a name, also in quotes. */
        val keys: Boolean = false,
        val shell: Boolean = false,
        val anyCase: Boolean = false,
    ) {
        val words = words.split(' ').toHashSet()
        val values = values.split(' ').toHashSet()
    }

    private class Out {
        val all = ArrayList<Shaded>()

        fun add(
            from: Int,
            to: Int,
            shade: Shade,
        ) {
            val last = all.lastOrNull()
            if (last != null && last.shade == shade && last.to == from) all[all.lastIndex] = Shaded(last.from, to, shade) else if (to > from) all += Shaded(from, to, shade)
        }
    }

    private val KOTLIN =
        Grammar(
            "package import class interface object fun val var if else when for while do return break continue is in as by this super throw try catch finally private internal public protected override open abstract sealed data enum companion suspend inline const lateinit typealias where init constructor get set out vararg operator infix annotation expect actual",
            triple = true,
            chars = true,
        )
    private val JS =
        Grammar(
            "import export from default class extends implements interface type enum function const let var if else for while do switch case break continue return new delete typeof instanceof in of this super throw try catch finally async await yield static get set public private protected readonly as declare namespace abstract keyof satisfies",
            "true false null undefined NaN Infinity",
            quotes = "\"'`",
            long = "`",
        )

    /** Languages with braces are much the same to the eye. */
    private val BRACES =
        Grammar(
            "package import include using namespace module use mod crate class struct interface trait impl enum union record func fn fun function def var let const val mut static final public private protected internal override virtual abstract extends implements extern if else for foreach while do switch case match when default break continue return goto new delete this self super throw throws try catch finally defer go chan select map range type typedef where as in is async await yield unsafe pub ref move loop guard " +
                "void int long short byte char float double bool boolean string unsigned signed auto size_t",
            "true false null nil nullptr None Some Ok Err",
            quotes = "\"'`",
            long = "`",
            triple = true,
            chars = true,
        )
    private val PYTHON =
        Grammar(
            "import from as class def lambda if elif else for while break continue return yield pass raise try except finally with in is and or not global nonlocal del assert async await match case",
            "True False None self cls",
            line = listOf("#"),
            block = false,
            triple = true,
        )
    private val SHELL =
        Grammar(
            "if then else elif fi for while until do done case esac in function return exit export local readonly declare source set unset trap shift break continue exec eval alias sudo",
            "true false",
            line = listOf("#"),
            spaced = true,
            block = false,
            long = "\"'",
            shell = true,
        )
    private val JSON = Grammar("", keys = true)
    private val SQL =
        Grammar(
            "select from where insert into values update set delete create table index view drop alter add column primary key foreign references unique not and or in is like between join left right inner outer full on as group by order having limit offset distinct union all case when then else end with exists default begin commit rollback if returning constraint cascade",
            "null true false",
            line = listOf("--"),
            anyCase = true,
        )
    private val CONFIG = Grammar("", "true false null yes no on off", line = listOf("#"), spaced = true, block = false)
    private val STYLE = Grammar("important", "", line = emptyList())

    private enum class Kind(
        names: String,
        val grammar: Grammar? = null,
    ) {
        Kotlin("kotlin kt kts", KOTLIN),
        Js("javascript js jsx mjs cjs typescript ts tsx mts", JS),
        Braces("java c h cpp cc hpp c++ cs csharp go golang rust rs swift dart php groovy gradle scala owl zig proto glsl", BRACES),
        Python("python python3 py pyw", PYTHON),
        Shell("shell sh bash zsh fish ash pkgbuild", SHELL),
        Json("json jsonc json5 jsonl webmanifest", JSON),
        Sql("sql sqlite postgresql psql mysql", SQL),
        Config("toml ini conf cfg properties yaml yml env dotenv editorconfig desktop"),
        Html("html htm xml svg xhtml vue plist"),
        Css("css scss less"),
        Diff("diff patch"),
        ;

        val names = names.split(' ')
    }

    private val KINDS = Kind.entries.flatMap { kind -> kind.names.map { it to kind } }.toMap()

    private val NAMED =
        mapOf("pkgbuild" to "sh", ".bashrc" to "sh", ".bash_profile" to "sh", ".zshrc" to "sh", ".profile" to "sh", ".gitconfig" to "ini", ".editorconfig" to "ini", ".env" to "ini", "makefile" to "sh", "justfile" to "sh")
    private val RUN_BY = Regex("^#!.*?(python|node|deno|bun|bash|zsh|sh)\\d*\\b")

    fun knows(language: String) = language.lowercase() in KINDS

    /** Of the file at [path], by its name, or by what its first line says runs it. */
    fun languageOf(
        path: String,
        first: String,
    ): String? {
        val name = path.substringAfterLast('/').lowercase()
        NAMED[name]?.let { return it }
        name.substringAfterLast('.', "").takeIf(::knows)?.let { return it }
        return when (RUN_BY.find(first)?.groupValues?.get(1)) {
            null -> null
            "python" -> "py"
            "node", "deno", "bun" -> "js"
            else -> "sh"
        }
    }

    /** Whether lines that begin with a star are a comment in it. */
    fun stars(language: String) = KINDS[language.lowercase()].let { it == Kind.Css || it?.grammar?.block == true && it != Kind.Sql }

    /** In order, none over another. */
    fun of(
        language: String,
        text: String,
    ): List<Shaded> {
        val kind = KINDS[language.lowercase()] ?: return emptyList()
        val out = Out()
        when (kind) {
            Kind.Config -> config(text, out)
            Kind.Html -> html(text, out)
            Kind.Css -> css(text, 0, text.length, out)
            Kind.Diff -> diff(text, out)
            else -> scan(text, 0, text.length, kind.grammar!!, out)
        }
        return out.all
    }

    private fun lineEnd(
        t: String,
        from: Int,
        to: Int,
    ) = t.indexOf('\n', from).let { if (it < 0 || it > to) to else it }

    private fun after(
        t: String,
        mark: String,
        from: Int,
        to: Int,
    ) = t.indexOf(mark, from).let { if (it < 0 || it + mark.length > to) to else it + mark.length }

    /** Where what's in the quotes that open at [at] ends, its own with it, or -1 when the line does before. */
    private fun close(
        t: String,
        at: Int,
        to: Int,
        long: Boolean,
        plain: Boolean,
    ): Int {
        var i = at + 1
        while (i < to) {
            when (t[i]) {
                '\\' -> if (!plain) i++
                t[at] -> return i + 1
                '\n' -> if (!long) return -1
            }
            i++
        }
        return if (long) to else -1
    }

    private fun Char.ofName() = isLetterOrDigit() || this == '_'

    private fun scan(
        t: String,
        from: Int,
        to: Int,
        g: Grammar,
        out: Out,
    ) {
        var i = from
        // What ends the text a command is given below it.
        var until: String? = null
        while (i < to) {
            val c = t[i]
            val before = if (i > from) t[i - 1] else '\n'
            val start = i
            when {
                until != null && c == '\n' -> {
                    val end = Regex("\\n[\\t ]*" + Regex.escape(until) + "[ \\t]*(?=\\n|$)").find(t, i)
                    i = (end?.range?.first ?: to).coerceAtMost(to).coerceAtLeast(i + 1)
                    out.add(start, i, Shade.Text)
                    until = null
                }
                g.block && t.startsWith("/*", i) -> {
                    i = after(t, "*/", i + 2, to)
                    out.add(start, i, Shade.Comment)
                }
                g.line.any { t.startsWith(it, i) } && (!g.spaced || before.isWhitespace()) -> {
                    i = lineEnd(t, i, to)
                    out.add(start, i, Shade.Comment)
                }
                g.shell && t.startsWith("<<", i) && i + 2 < to && t[i + 2] != '<' -> {
                    val m = HERE.find(t.substring(i, lineEnd(t, i, to)))
                    until = m?.groupValues?.get(1)
                    i += m?.value?.length ?: 2
                }
                c in g.quotes -> {
                    val one = c.toString().repeat(3)
                    if (g.triple && c != '`' && t.startsWith(one, i)) {
                        i = after(t, one, i + 3, to)
                        out.add(start, i, Shade.Text)
                    } else {
                        val end = close(t, i, to, c in g.long, plain = g.shell && c == '\'')
                        when {
                            // A lifetime, or an apostrophe.
                            c == '\'' && (end < 0 || g.chars && end - i > 4 && t[i + 1] != '\\') -> i++
                            end < 0 -> {
                                i = lineEnd(t, i, to)
                                out.add(start, i, Shade.Text)
                            }
                            else -> {
                                i = end
                                out.add(start, i, if (g.keys && named(t, i, to)) Shade.Word else Shade.Text)
                            }
                        }
                    }
                }
                g.shell && c == '$' && i + 1 < to -> {
                    i++
                    if (t[i] == '{') i = after(t, "}", i, lineEnd(t, i, to)) else if (t[i].ofName()) while (i < to && t[i].ofName()) i++ else if (t[i] in "@*#?!$") i++
                    if (i > start + 1) out.add(start, i, Shade.Value)
                }
                c.isDigit() -> {
                    while (i < to && (t[i].ofName() || t[i] == '.' && i + 1 < to && t[i + 1].isDigit())) i++
                    // A hash, or the end of a flag.
                    if (before != '-' || !g.shell) out.add(start, i, Shade.Value)
                }
                c.isLetter() || c == '_' || c == '@' && i + 1 < to && t[i + 1].isLetter() && !before.ofName() && !g.shell && !g.anyCase -> {
                    i++
                    while (i < to && t[i].ofName()) i++
                    if (c == '@') {
                        out.add(start, i, Shade.Value)
                    } else if (before != '.' && before != '$' && !(g.shell && (before in "-/" || i < to && t[i] in "-./="))) {
                        val word = t.substring(start, i).let { if (g.anyCase) it.lowercase() else it }
                        if (word in g.words) out.add(start, i, Shade.Word) else if (word in g.values) out.add(start, i, Shade.Value)
                    }
                }
                else -> i++
            }
        }
    }

    private val HERE = Regex("^<<-?\\s*[\"']?([A-Za-z_]\\w*)[\"']?")

    private fun named(
        t: String,
        from: Int,
        to: Int,
    ): Boolean {
        var i = from
        while (i < to && t[i].isWhitespace()) i++
        return i < to && t[i] == ':'
    }

    private val KEY = Regex("^\\s*(?:- +)*(\"[^\"]*\"|'[^']*'|[\\p{L}\\p{N}_.$/@+-][\\p{L}\\p{N}_.$/@+ -]*?)\\s*(?:=|:(?=\\s|$))")

    private fun config(
        t: String,
        out: Out,
    ) {
        var at = 0
        while (at <= t.length) {
            val end = lineEnd(t, at, t.length)
            val line = t.substring(at, end)
            val words = line.trim()
            var next = end + 1
            if (words.startsWith("#") || words.startsWith(";")) {
                out.add(at, end, Shade.Comment)
            } else if (words.startsWith("[") && words.substringBefore(" #").trimEnd().endsWith("]") && '"' !in words && ',' !in words) {
                val from = at + line.indexOf('[')
                out.add(from, at + line.lastIndexOf(']') + 1, Shade.Word)
            } else {
                val key = KEY.find(line)
                key?.groups?.get(1)?.range?.let { out.add(at + it.first, at + it.last + 1, Shade.Word) }
                val from = at + (key?.range?.last?.plus(1) ?: 0)
                val open = listOf("\"\"\"", "'''").map { it to t.indexOf(it, from) }.firstOrNull { it.second in from until end }
                if (open == null) {
                    scan(t, from, end, CONFIG, out)
                } else {
                    val close = after(t, open.first, open.second + 3, t.length)
                    out.add(open.second, close, Shade.Text)
                    next = lineEnd(t, close, t.length) + 1
                }
            }
            at = next
        }
    }

    private fun html(
        t: String,
        out: Out,
    ) {
        var i = 0
        while (i < t.length) {
            val start = t.indexOf('<', i)
            if (start < 0) return
            i = start + 1
            if (t.startsWith("<!--", start)) {
                i = after(t, "-->", start, t.length)
                out.add(start, i, Shade.Comment)
                continue
            }
            while (i < t.length && t[i] in "/!?") i++
            if (i >= t.length || !t[i].isLetter()) continue
            val from = i
            while (i < t.length && (t[i].ofName() || t[i] in "-:.")) i++
            val tag = t.substring(from, i).lowercase()
            out.add(start, i, Shade.Word)
            while (i < t.length && t[i] != '>') {
                val at = i
                when {
                    t[i] == '"' || t[i] == '\'' -> {
                        i = close(t, i, t.length, long = true, plain = true)
                        out.add(at, i, Shade.Text)
                    }
                    t[i].isLetter() || t[i] in "@:" -> {
                        while (i < t.length && (t[i].ofName() || t[i] in "-:.@")) i++
                        out.add(at, i, Shade.Value)
                    }
                    else -> i++
                }
            }
            if (i < t.length) out.add(i, ++i, Shade.Word)
            if (t[start + 1] == '/' || t[i - 1] != '>' || tag != "style" && tag != "script") continue
            val end = t.indexOf("</$tag", i, ignoreCase = true).let { if (it < 0) t.length else it }
            if (tag == "style") css(t, i, end, out) else scan(t, i, end, JS, out)
            i = end
        }
    }

    private fun css(
        t: String,
        from: Int,
        to: Int,
        out: Out,
    ) {
        var i = from
        var deep = 0
        // The last sign that isn't a space.
        var last = ';'
        while (i < to) {
            val c = t[i]
            val start = i
            when {
                t.startsWith("/*", i) -> {
                    i = after(t, "*/", i + 2, to)
                    out.add(start, i, Shade.Comment)
                    continue
                }
                c == '"' || c == '\'' -> {
                    i = close(t, i, to, long = false, plain = false).let { if (it < 0) lineEnd(t, i, to) else it }
                    out.add(start, i, Shade.Text)
                }
                c == '@' || c == '!' -> {
                    i++
                    while (i < to && (t[i].ofName() || t[i] == '-')) i++
                    out.add(start, i, Shade.Word)
                }
                deep > 0 && (c.isDigit() || c == '#' && last == ':') -> {
                    i++
                    while (i < to && (t[i].ofName() || t[i] == '%' || t[i] == '.' && i + 1 < to && t[i + 1].isDigit())) i++
                    out.add(start, i, Shade.Value)
                }
                c.isLetter() || c == '-' || c == '_' || c == '$' -> {
                    i++
                    while (i < to && (t[i].ofName() || t[i] == '-')) i++
                    // Not "a:hover {", which is a thing, not a property of it.
                    if (deep > 0 && last in "{;}" && named(t, i, to) && t.substring(i, minOf(to, i + 300)).indexOfFirst { it in ";{}" }.let { it < 0 || t[i + it] != '{' }) out.add(start, i, Shade.Word)
                }
                else -> {
                    if (c == '{') deep++ else if (c == '}') deep--
                    i++
                }
            }
            if (!c.isWhitespace()) last = c
        }
    }

    private fun diff(
        t: String,
        out: Out,
    ) {
        var at = 0
        while (at < t.length) {
            val end = lineEnd(t, at, t.length)
            when {
                t.startsWith("@@", at) || t.startsWith("diff ", at) || t.startsWith("index ", at) || t.startsWith("---", at) || t.startsWith("+++", at) -> out.add(at, end, Shade.Comment)
                t[at] == '+' -> out.add(at, end, Shade.Plus)
                t[at] == '-' -> out.add(at, end, Shade.Minus)
            }
            at = end + 1
        }
    }
}
