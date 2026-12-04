package dev.omalauncher.chat

import android.content.Context
import dev.omalauncher.R
import org.json.JSONObject

/** Fork: why Claude's server gave no answer. Claude Code says it in English and for who runs it in a terminal. */
internal enum class ChatTrouble(
    val words: Int,
) {
    Login(R.string.chat_trouble_login),
    Lost(R.string.chat_trouble_lost),
    Net(R.string.chat_trouble_net),
    Busy(R.string.chat_trouble_busy),
    Full(R.string.chat_trouble_full),
    Big(R.string.chat_trouble_big),
    Missing(R.string.chat_trouble_missing),
    ;

    /** It passes with the connection. */
    val ofNet get() = this == Lost || this == Net

    /** Going on from here comes to the same. */
    val stays get() = this == Login || this == Full || this == Big || this == Missing

    companion object {
        private val NET = Regex("Can't reach|Unable to connect|[Cc]onnection|timed out|\\((ENOTFOUND|ECONN|ETIMEDOUT|EAI_AGAIN|ENET|EHOST)")

        private val MISSING = Regex("^\\S+: .*\\bclaude: (command )?not found")

        /** Null for what's best told as it is. The words are the same in the stream and in a transcript. */
        fun of(said: String): ChatTrouble? =
            when {
                "run /login" in said || said.startsWith("Failed to authenticate. API Error: 401") || said.startsWith("Codex: not logged in") -> Login
                MISSING.containsMatchIn(said) -> Missing
                said.startsWith("Prompt is too long") -> Full
                said.startsWith("Request too large") -> Big
                !said.startsWith("API Error: ") -> null
                "mid-response" in said -> Lost
                Regex("^API Error: 5\\d\\d\\b").containsMatchIn(said) || "Overloaded" in said -> Busy
                NET.containsMatchIn(said.take(160)) -> Net
                else -> null
            }

        /** By what the chat says of it. */
        fun told(
            context: Context,
            text: String,
        ): ChatTrouble? = entries.firstOrNull { one -> context.getString(one.words).let { words -> ChatWho.entries.any { text.startsWith(it.said(words)) } } }

        /** While it tries again by itself. */
        fun again(retry: JSONObject): Int =
            when {
                retry.optInt("error_status") >= 500 || retry.optString("error") == "overloaded" -> R.string.chat_retrying_busy
                retry.isNull("error_status") -> R.string.chat_retrying_net
                else -> R.string.chat_retrying
            }
    }
}
