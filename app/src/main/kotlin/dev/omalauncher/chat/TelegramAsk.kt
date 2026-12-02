package dev.omalauncher.chat

import org.json.JSONArray
import org.json.JSONObject

/** Fork: the owner's Telegram, the MCP server tg-user. What it would do is shown in words and whole, not as JSON. */
private const val TELEGRAM = "mcp__tg-user__tg_"

/** Letters of a notification. */
internal const val NOTIFIED = 280

private val LOOKS = setOf("list_chats", "unread", "read_chat", "search", "awaiting_reply", "media", "voice", "topics", "send_prepare", "press_prepare", "send_status")

/** The tool's short name if it changes something there; one not known here does. */
fun telegramAct(tool: String): String? = tool.takeIf { it.startsWith(TELEGRAM) }?.removePrefix(TELEGRAM)?.takeIf { it !in LOOKS }

private val ORDER = listOf("to", "chat", "from_chat", "button", "text", "files")

/** Everything in [input] but the code that ties it to its first step. */
fun telegramFields(input: JSONObject): List<Pair<String, String>> {
    val keys = input.keys().asSequence().filter { it != "code" }.toList()
    return (ORDER.filter { it in keys } + keys.filter { it !in ORDER }.sorted()).mapNotNull { key ->
        val value = input.opt(key)
        val text = if (value is JSONArray) (0 until value.length()).joinToString("\n") { value.opt(it).toString() } else value.toString()
        if (text.isBlank() || value == JSONObject.NULL) null else key to text
    }
}

fun telegramDetail(input: JSONObject): String = telegramFields(input).joinToString("\n") { (key, text) -> if (key in ORDER) text else "$key: $text" }
