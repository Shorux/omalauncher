package dev.omalauncher.chat

import org.json.JSONObject

/** Fork: a connector's tool in words: what it's of, what it does there and to what. */
class ChatConnector(
    val name: String,
    val does: Does?,
    /** When it's not known what it does, the tool's own words. */
    val tool: String,
    val about: String,
) {
    enum class Does(
        vararg val words: String,
    ) {
        // The first of these counts, so what changes something goes before what reads.
        Delete("delete", "remove", "trash"),
        Send("send", "share", "post", "reply", "forward", "press"),
        Edit("update", "edit", "rename", "move", "set", "mark", "restore", "append", "label", "unlabel", "pin"),
        Save("save", "upload"),
        Create("create", "write", "add", "generate", "copy", "duplicate"),
        Find("search", "find", "query"),
        Look("read", "get", "fetch", "list", "view", "unread", "recent", "status", "download", "topics", "media", "voice", "chats", "rules", "awaiting", "docs"),
    }

    companion object {
        private const val MARK = "\u0001"
        private val ABOUT = listOf("query", "title", "name", "note", "chat", "to", "subject", "path", "url")

        /** As [dev.omalauncher.voice.Act.what]. */
        fun pack(
            tool: String,
            input: JSONObject,
        ): String = tool + MARK + (ABOUT.firstNotNullOfOrNull { key -> (input.opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() } } ?: "").lineSequence().first().take(60)

        fun titleOf(server: String) = if (server == "tg-user") "Telegram" else server.replace('_', ' ').replace('-', ' ').replaceFirstChar { it.uppercase() }

        fun doesOf(tool: String) = doesOf(tool.split('_', '-'))

        private fun doesOf(words: List<String>) = Does.entries.firstOrNull { does -> words.any { it.lowercase() in does.words } }

        fun of(what: String): ChatConnector? {
            if (!what.startsWith("mcp__") || MARK !in what) return null
            val parts = what.substringBefore(MARK).removePrefix("mcp__").split("__", limit = 2)
            val server = parts[0].removePrefix("claude_ai_")
            val words = parts.getOrElse(1) { "" }.split('_', '-').filter { it.isNotEmpty() }
            return ChatConnector(
                titleOf(server),
                doesOf(words),
                words.joinToString(" "),
                what.substringAfter(MARK),
            )
        }
    }
}
