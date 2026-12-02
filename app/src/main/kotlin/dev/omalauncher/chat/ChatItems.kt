package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.Steps
import dev.omalauncher.voice.firstString
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/** Fork: what a chat with Claude shows, built the same way from its live stream and from its saved transcript. */
@Immutable
sealed interface ChatItem {
    val key: Long

    data class User(
        override val key: Long,
        val text: String,
        val files: List<String>,
        val at: Long = 0,
    ) : ChatItem

    data class Reply(
        override val key: Long,
        val text: String,
        /** Of its last words. */
        val at: Long = 0,
    ) : ChatItem

    /** Thoughts and tool calls in a row are one card that opens, as in Orca's chat. */
    data class Tools(
        override val key: Long,
        val steps: List<ChatStep>,
    ) : ChatItem

    data class Note(
        override val key: Long,
        val text: String,
        val error: Boolean = false,
        val canContinue: Boolean = false,
    ) : ChatItem
}

/** A tool call, or a thought when [act] is null: its words are [detail]. */
@Immutable
data class ChatStep(
    val id: String,
    val act: Act?,
    val detail: String,
    val result: String? = null,
    val failed: Boolean = false,
    /** When it began, if it was seen to. */
    val at: Long = 0,
)

class ChatThread(
    private val items: MutableList<ChatItem>,
) {
    private var lastKey = 0L

    /** Keys of what was read from a transcript come from its lines, so reading it again, or more of it, keeps them. */
    private var line = 0L
    private var lineAt = 0L

    private fun now() = if (line == 0L) System.currentTimeMillis() else lineAt
    private val used = HashSet<Long>()

    private fun key(): Long {
        if (line == 0L) return ++lastKey
        var key = line
        while (!used.add(key)) key--
        return key
    }

    fun user(text: String) {
        val parts = text.split(FILES_MARK, limit = 2)
        val files = parts.getOrNull(1)?.lines()?.filter { it.startsWith("/") }.orEmpty() + VOICE_PICTURE.findAll(parts[0]).map { it.groupValues[1] }
        val words = parts[0].replace(VOICE_NOTE, "").replace(VOICE_PICTURE, "").trim()
        items += ChatItem.User(key(), if (words.isEmpty() && files.isEmpty()) parts[0].trim() else words, files, now())
    }

    /** A new paragraph: the reply goes on after a pause for thought, or starts. */
    fun newText() {
        dropEmpty()
        val last = items.lastOrNull()
        if (last is ChatItem.Reply) {
            if (last.text.isNotBlank()) items[items.lastIndex] = last.copy(text = last.text.trimEnd() + "\n\n")
        } else {
            items += ChatItem.Reply(key(), "", now())
        }
    }

    fun text(more: String) {
        if (more.isEmpty()) return
        val last = items.lastOrNull()
        if (last is ChatItem.Reply) items[items.lastIndex] = last.copy(text = last.text + more, at = now()) else items += ChatItem.Reply(key(), more, now())
    }

    fun newThought(at: Long = 0) = step(ChatStep("thought${++thoughts}", null, "", at = at))

    fun thought(more: String) {
        val last = items.lastOrNull()
        val step = (last as? ChatItem.Tools)?.steps?.last()
        if (last is ChatItem.Tools && step != null && step.act == null) {
            items[items.lastIndex] = last.copy(steps = last.steps.dropLast(1) + step.copy(detail = step.detail + more))
        } else {
            step(ChatStep("thought${++thoughts}", null, more))
        }
    }

    private var thoughts = 0

    fun tool(
        id: String,
        name: String,
        input: JSONObject,
        at: Long = 0,
    ) = step(ChatStep(id, chatAct(name, input), toolDetail(name, input), at = at))

    private fun step(step: ChatStep) {
        dropEmpty()
        val last = items.lastOrNull()
        if (last is ChatItem.Tools) {
            if (last.steps.none { it.id == step.id }) items[items.lastIndex] = last.copy(steps = last.steps + step)
        } else {
            items += ChatItem.Tools(key(), listOf(step))
        }
    }

    fun result(
        id: String,
        text: String,
        failed: Boolean,
    ) {
        for (i in items.indices.reversed()) {
            val item = items[i] as? ChatItem.Tools ?: continue
            val at = item.steps.indexOfFirst { it.id == id }
            if (at < 0) continue
            val steps = item.steps.toMutableList()
            steps[at] = steps[at].copy(result = text.trim().take(MAX_DETAIL), failed = failed)
            items[i] = item.copy(steps = steps)
            return
        }
    }

    fun note(
        text: String,
        error: Boolean = false,
        canContinue: Boolean = false,
    ) {
        dropEmpty()
        items += ChatItem.Note(key(), text, error, canContinue)
    }

    /** Replies that came to nothing, and thoughts Claude keeps to itself. */
    fun dropEmpty() {
        val last = items.lastOrNull()
        if (last is ChatItem.Reply && last.text.isBlank()) items.removeAt(items.lastIndex)
        if (last is ChatItem.Tools && last.steps.last().let { it.act == null && it.detail.isBlank() }) {
            if (last.steps.size == 1) items.removeAt(items.lastIndex) else items[items.lastIndex] = last.copy(steps = last.steps.dropLast(1))
        }
    }

    /** A line of ~/.claude/projects/<project>/<session>.jsonl. */
    fun saved(
        line: JSONObject,
        stopped: String,
    ) {
        this.line = -(line.optString("uuid").hashCode().toLong() and 0xffffffffL) * 1000 - 1
        lineAt = runCatching { Instant.parse(line.optString("timestamp")).toEpochMilli() }.getOrDefault(0L)
        if (line.optBoolean("isMeta") || line.optBoolean("isSidechain") || line.optBoolean("isCompactSummary")) return
        when (line.optString("type")) {
            "user" -> userContent(line.optJSONObject("message")?.opt("content"), stopped)
            "assistant" ->
                for (block in line.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                    when (block.optString("type")) {
                        // Said to nobody, when a chat goes on after it was cut off.
                        "text" -> if (block.optString("text") != "No response requested.") {
                            newText()
                            text(block.optString("text"))
                        }
                        "thinking" ->
                            if (block.optString("thinking").isNotBlank()) {
                                newThought()
                                thought(block.optString("thinking"))
                            }
                        "tool_use" -> tool(block.optString("id"), block.optString("name"), block.optJSONObject("input") ?: JSONObject())
                    }
                }
            // Written while Claude was working.
            "attachment" -> line.optJSONObject("attachment")?.takeIf { it.optString("type") == "queued_command" }?.let { userContent(it.opt("prompt"), stopped) }
        }
    }

    private fun userContent(
        content: Any?,
        stopped: String,
    ) {
        if (content is JSONArray) {
            for (block in content.objects()) {
                if (block.optString("type") == "tool_result") result(block.optString("tool_use_id"), resultText(block.opt("content")), block.optBoolean("is_error"))
            }
        }
        val raw =
            when (content) {
                is String -> content
                is JSONArray -> content.objects().filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }
                else -> return
            }
        val text = raw.replace(REMINDER, "").trim()
        when {
            text.startsWith("[Request interrupted") -> note(stopped)
            // Commands, their output and notices of background tasks.
            text.isEmpty() || text.startsWith("<") || text.startsWith("[SYSTEM NOTIFICATION") -> Unit
            else -> user(text)
        }
    }

    companion object {
        /** The same words the chat widget before this one used, so its chats show their files too. */
        const val FILES_MARK = "\n\nВложения (открой и посмотри их):\n"

        const val MAX_DETAIL = 6_000

        const val TAIL_BYTES = 4L * 1024 * 1024

        /** The voice screen's words to Claude, before the user's. */
        private val VOICE_NOTE = Regex("^\\((The user switched to|You are talking with) .*?\\)\\s+", RegexOption.DOT_MATCHES_ALL)

        private val VOICE_PICTURE = Regex("\\[The user attached a picture: (\\S+) — look at it\\.\\]")

        private val REMINDER = Regex("<system-reminder>.*?</system-reminder>", RegexOption.DOT_MATCHES_ALL)

        /** What the user said, without the voice screen's notes to Claude; empty when there's only part of one. */
        fun ownWords(prompt: String) =
            prompt.substringBefore(FILES_MARK.trim()).replace(VOICE_NOTE, "").replace(VOICE_PICTURE, "").trim().takeUnless { it.startsWith("(The user switched to") || it.startsWith("[The user attac") }.orEmpty()

        fun resultText(content: Any?): String =
            when (content) {
                is String -> content
                is JSONArray -> content.objects().joinToString("\n") { if (it.optString("type") == "text") it.optString("text") else "[${it.optString("type")}]" }
                else -> ""
            }

        /** The end of a long chat: transcripts grow to tens of megabytes. */
        fun load(
            file: File,
            stopped: String,
            bytes: Long,
        ): List<ChatItem> {
            val items = ArrayList<ChatItem>()
            val thread = ChatThread(items)
            tail(file, bytes).forEach { line ->
                if (WANTED.none { it in line }) return@forEach
                runCatching { thread.saved(JSONObject(line), stopped) }
            }
            thread.dropEmpty()
            return items
        }

        private val WANTED = listOf("\"type\":\"user\"", "\"type\":\"assistant\"", "\"type\":\"queued_command\"")

        fun tail(
            file: File,
            bytes: Long,
        ): List<String> =
            RandomAccessFile(file, "r").use { f ->
                val from = (f.length() - bytes).coerceAtLeast(0)
                f.seek(from)
                val data = ByteArray((f.length() - from).toInt())
                f.readFully(data)
                val lines = String(data, Charsets.UTF_8).split('\n').filter { it.isNotEmpty() }
                if (from > 0) lines.drop(1) else lines
            }
    }
}

/** [Steps.label] with the names newer Claude Codes and connectors use. */
fun chatAct(
    name: String,
    input: JSONObject,
): Act =
    when {
        name == "Agent" || name == "Task" -> Act(Act.Verb.Subtask, input.optString("description").take(60))
        name == "Skill" -> Act(Act.Verb.Tool, input.optString("skill"))
        name == "TaskCreate" || name == "TaskUpdate" -> Act(Act.Verb.Plan, input.optString("subject").take(60))
        // mcp__claude_ai_Google_Drive__search_files: Google Drive: search files
        name.startsWith("mcp__") -> {
            val parts = name.removePrefix("mcp__").split("__", limit = 2)
            Act(Act.Verb.Tool, (parts[0].removePrefix("claude_ai_") + ": " + parts.getOrElse(1) { "" }).replace('_', ' ').replace('-', ' '))
        }
        else -> Steps.label(name, input).let { if (it.verb == Act.Verb.Tool) Act(Act.Verb.Tool, name) else it }
    }

/** A reply's first words without its markdown, for where that can't be drawn. */
fun plainStart(
    text: String,
    length: Int,
): String {
    val lines =
        text
            .replace(Regex("(?s)```.*?(```|$)"), "")
            .lines()
            .filterNot { it.trimStart().startsWith("|") || Regex("^\\s*([-*_]\\s*){3,}$").matches(it) }
            .map { it.trim().replace(Regex("^(#{1,6}|>)\\s+"), "").replace(Regex("^[-*+]\\s+"), "• ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .replace(Regex("!?\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
            .replace(Regex("\\*\\*|__|~~|`"), "")
    return if (lines.length <= length) lines else lines.take(length).substringBeforeLast(' ') + "…"
}

fun toolDetail(
    name: String,
    input: JSONObject,
): String {
    val text =
        when (name) {
            "Bash" -> input.optString("command")
            "Edit" -> input.optString("file_path") + "\n" + marked("- ", input.optString("old_string")) + "\n" + marked("+ ", input.optString("new_string"))
            "Write" -> input.optString("file_path") + "\n" + marked("+ ", input.optString("content"))
            "ExitPlanMode" -> input.optString("plan")
            "AskUserQuestion" -> input.optJSONArray("questions")?.objects().orEmpty().joinToString("\n") { it.optString("question") }
            "Agent", "Task" -> input.optString("prompt")
            "Read", "Glob", "Grep", "WebFetch", "WebSearch" -> input.firstString("file_path", "pattern", "url", "query")
            else -> if (input.length() == 0) "" else input.toString(2)
        }
    return text.trim().take(ChatThread.MAX_DETAIL)
}

private fun marked(
    mark: String,
    text: String,
) = text.lines().joinToString("\n") { mark + it }
