package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fork: what a message answers: one said before, or some words of it. It's said to Claude before the message's own words. */
@Immutable
data class ChatQuote(
    val text: String,
    /** The user's own, not Claude's. */
    val own: Boolean,
    /** Only these words of it are meant. */
    val part: Boolean = false,
    /** When that was said. */
    val from: String = "",
    /** What's around those words: the same ones may be in many places, and Claude may have only a summary of the chat by now. */
    val around: String = "",
) {
    fun before(words: String): String {
        val place =
            when {
                around.isNotEmpty() -> "\n" + (if (from.isEmpty()) PLACE else "$FROM$from, $PLACE_IN") + "\n" + lined("|", around)
                from.isNotEmpty() -> "\n$FROM$from."
                else -> ""
            }
        val said = HEADS.getValue(own to part) + "\n" + lined(">", text) + place
        return if (words.isEmpty()) said else "$said\n\n$words"
    }

    /** By what the message it's from is found: a line of it without what isn't in its text. */
    val mark: String get() = longest(text)

    /** And a line of what's around it. */
    val near: String get() = longest(around)

    /** Its lines as they are in a text. */
    val bare: List<String> get() = bare(text).filter { it.isNotEmpty() }

    private fun bare(of: String) = of.lines().map { it.replace(BULLET, "").removePrefix("…").removeSuffix("…").trim() }

    private fun longest(of: String) = bare(of).maxBy { it.length }.take(80)

    private fun lined(
        sign: String,
        words: String,
    ) = words.lines().joinToString("\n") { if (it.isEmpty()) sign else "$sign $it" }

    companion object {
        /** A whole message is named by how it begins: Claude has the rest. */
        private const val WHOLE = 300
        private const val PART = 3000

        private const val FROM = "Сообщение от "
        private const val PLACE = "Это место:"
        private const val PLACE_IN = "это место в нём:"
        private val WHERE = Regex("(?:$FROM(\\d\\d\\.\\d\\d\\.\\d{4}, \\d\\d:\\d\\d)(?:\\.|, $PLACE_IN)|$PLACE)")

        fun time(at: Long): String = if (at <= 0) "" else SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.ROOT).format(Date(at))

        private val HEADS =
            mapOf(
                (false to false) to "В ответ на твоё сообщение:",
                (false to true) to "В ответ на слова из твоего сообщения:",
                (true to false) to "В ответ на моё сообщение:",
                (true to true) to "В ответ на слова из моего сообщения:",
            )

        private val BULLET = Regex("^(?:-|\\d{1,3}[.)]|[☐☑])\\s+")
        private val COMMAND = Regex("^/[\\w:-]+(?:\\s|$)")

        fun of(
            text: String,
            own: Boolean,
            part: Boolean = false,
            at: Long = 0,
            around: String = "",
        ): ChatQuote? {
            val words = text.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
            if (words.isEmpty()) return null
            val most = if (part) PART else WHOLE
            val place = around.trim().takeIf { it != words }.orEmpty()
            if (words.length <= most) return ChatQuote(words, own, part, time(at), place)
            val cut = words.take(most)
            return ChatQuote(cut.take(cut.indexOfLast { it.isWhitespace() }.takeIf { it > most / 2 } ?: most).trimEnd() + "…", own, part, time(at), place)
        }

        /** A message's quote, and the words said to it. */
        fun split(message: String): Pair<ChatQuote?, String> {
            val (how, head) = HEADS.entries.firstOrNull { message.startsWith(it.value + "\n>") } ?: return null to message
            val rest = message.substring(head.length + 1).lines()
            val lines = rest.takeWhile { it.startsWith(">") }
            val where = rest.getOrNull(lines.size)?.let(WHERE::matchEntire)
            val after = rest.drop(lines.size + if (where == null) 0 else 1)
            val around = if (where == null) emptyList() else after.takeWhile { it.startsWith("|") }
            val quote = ChatQuote(plain(lines), how.first, how.second, where?.groupValues?.get(1).orEmpty(), plain(around))
            val words = after.drop(around.size)
            // Claude Code keeps only the beginning of a message in some places, and that can end within this.
            return quote to if (words.firstOrNull().isNullOrEmpty()) words.joinToString("\n").trimStart('\n') else ""
        }

        private fun plain(lines: List<String>) = lines.joinToString("\n") { it.drop(1).removePrefix(" ") }

        /** The user's words of a message, without its quote and files. */
        fun without(message: String) = split(message.substringBefore(ChatThread.FILES_MARK)).second

        /** A command is one only at a message's beginning. */
        fun said(
            quote: ChatQuote?,
            words: String,
        ) = if (quote != null && COMMAND.containsMatchIn(words)) words + "\n\n" + quote.before("") else quote.with(words)
    }
}

internal fun ChatQuote?.with(words: String) = this?.before(words) ?: words

/** What's looked for in a chat: anywhere, or what [quote] is from, said before the message [before]. */
class ChatFind(
    val words: String,
    val quote: ChatQuote? = null,
    val before: Long? = null,
)
