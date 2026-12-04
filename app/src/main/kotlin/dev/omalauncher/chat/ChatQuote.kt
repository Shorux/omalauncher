package dev.omalauncher.chat

import androidx.compose.runtime.Immutable

/** Fork: what a message answers: one said before, or some words of it. It's said to Claude before the message's own words. */
@Immutable
data class ChatQuote(
    val text: String,
    /** The user's own, not Claude's. */
    val own: Boolean,
    /** Only these words of it are meant. */
    val part: Boolean = false,
) {
    fun before(words: String): String {
        val said = HEADS.getValue(own to part) + "\n" + text.lines().joinToString("\n") { if (it.isEmpty()) ">" else "> $it" }
        return if (words.isEmpty()) said else "$said\n\n$words"
    }

    /** By what the message it's from is found: a line of it without what isn't in its text. */
    val mark: String get() = text.lines().map { it.replace(BULLET, "").removeSuffix("…").trim() }.maxBy { it.length }.take(80)

    companion object {
        /** A whole message is named by how it begins: Claude has the rest. */
        private const val WHOLE = 300
        private const val PART = 3000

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
        ): ChatQuote? {
            val words = text.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
            if (words.isEmpty()) return null
            val most = if (part) PART else WHOLE
            if (words.length <= most) return ChatQuote(words, own, part)
            val cut = words.take(most)
            return ChatQuote(cut.take(cut.indexOfLast { it.isWhitespace() }.takeIf { it > most / 2 } ?: most).trimEnd() + "…", own, part)
        }

        /** A message's quote, and the words said to it. */
        fun split(message: String): Pair<ChatQuote?, String> {
            val (how, head) = HEADS.entries.firstOrNull { message.startsWith(it.value + "\n>") } ?: return null to message
            val rest = message.substring(head.length + 1).lines()
            val lines = rest.takeWhile { it.startsWith(">") }
            val quote = ChatQuote(lines.joinToString("\n") { it.removePrefix(">").removePrefix(" ") }, how.first, how.second)
            return quote to rest.drop(lines.size).joinToString("\n").trimStart('\n')
        }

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

/** What's looked for in a chat: anywhere, or in what was said before the message [before], by the user or not. */
class ChatFind(
    val words: String,
    val own: Boolean? = null,
    val before: Long? = null,
)
