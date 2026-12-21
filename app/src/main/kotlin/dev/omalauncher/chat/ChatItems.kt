package dev.omalauncher.chat

import androidx.compose.runtime.Immutable
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.Steps
import dev.omalauncher.voice.firstString
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.util.stream.IntStream

/** Fork: what a chat with Claude shows, built the same way from its live stream and from its saved transcript. */
@Immutable
sealed interface ChatItem {
    val key: Long

    data class User(
        override val key: Long,
        val text: String,
        val files: List<String>,
        val at: Long = 0,
        val uuid: String = "",
        /** Claude's last message before it, where the chat goes on from when this one is written anew. Null for the first. */
        val after: String? = null,
        /** What it answers. */
        val quote: ChatQuote? = null,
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
    ) : ChatItem {
        /** Agents Claude gave work to are a card of their own. */
        val ofAgents get() = steps.firstOrNull()?.agent != null
    }

    data class Note(
        override val key: Long,
        val text: String,
        val error: Boolean = false,
        val canContinue: Boolean = false,
        /** Takes back what it says. */
        val undo: String? = null,
        /** Android ended it for there being too many programs, which can be turned off. */
        val crowded: Boolean = false,
        /** The plan's limit is used up until then. */
        val until: Long = 0,
    ) : ChatItem

    /** What goes on after it Claude began by itself: something it had left in the background ended. */
    data class Woke(
        override val key: Long,
        val ended: List<ChatEnded>,
        val at: Long = 0,
        /** See [User.after]. */
        val after: String? = null,
    ) : ChatItem
}

/** A background task that's over, or told something. */
@Immutable
data class ChatEnded(
    val id: String,
    val about: String,
    val how: How,
    /** Of an agent: how many tool calls it made, and how long it took. */
    val tools: Int = 0,
    val took: Long = 0,
    /** Its report's beginning. */
    val said: String = "",
    /** Its report came before this, by itself. */
    val handed: Boolean = false,
) {
    /** [Lost]: it went with the Claude that had begun it. */
    enum class How { Done, Failed, Stopped, Told, Lost }

    companion object {
        fun of(
            id: String,
            status: String,
            summary: String,
        ) = ChatEnded(
            id,
            // Background command "Wait for the build" completed (exit code 0)
            (Regex("\"(.+)\"", RegexOption.DOT_MATCHES_ALL).find(summary)?.groupValues?.get(1) ?: if (UNFINISHED in summary) "" else summary).replace('\n', ' ').trim(),
            if (UNFINISHED in summary) How.Lost else when (status) {
                "completed" -> How.Done
                "failed" -> How.Failed
                "stopped", "killed" -> How.Stopped
                else -> How.Told
            },
        )

        internal const val SAID = 300

        /** Claude Code's words on what went with the launcher, mostly without its name. */
        private const val UNFINISHED = "didn't finish before the previous session ended"

        /** Claude Code's words in place of the report. */
        internal const val HANDED = "This agent's report was delivered to you"

        private val ONE = Regex("<task-notification>(.*?)</task-notification>", RegexOption.DOT_MATCHES_ALL)

        /** As they are in a transcript. */
        fun all(text: String): List<ChatEnded> =
            ONE
                .findAll(text)
                .map { m ->
                    fun tag(name: String) = m.groupValues[1].substringAfter("<$name>", "").substringBefore("</$name>").trim()
                    of(tag("task-id"), tag("status"), tag("summary")).copy(tools = tag("tool_uses").toIntOrNull() ?: 0, took = tag("duration_ms").toLongOrNull() ?: 0, handed = tag("result").startsWith(HANDED)).let { if (it.handed) it else it.copy(said = reportStart(tag("result"))) }
                }.filter { it.about.isNotEmpty() || it.how == How.Lost }
                .toList()
    }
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
    val agent: ChatAgent? = null,
) {
    /** By the user: nothing went wrong. */
    val refused get() = failed && result != null && REFUSED.any { result.startsWith(it) }

    private companion object {
        val REFUSED = listOf("The user said no to this", "The user wants the plan changed", "The user doesn't want to", "[Request interrupted")
    }
}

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

    /** The id of Claude's last message. */
    var lastAssistant: String? = null

    fun user(
        text: String,
        uuid: String = "",
    ) {
        val parts = text.split(FILES_MARK, limit = 2)
        val files = parts.getOrNull(1)?.lines()?.filter { it.startsWith("/") }.orEmpty() + VOICE_PICTURE.findAll(parts[0]).map { it.groupValues[1] }
        dropWoke()
        val (quote, words) = ChatQuote.split(parts[0].replace(VOICE_NOTE, "").replace(CUT_NOTE, "").replace(VOICE_PICTURE, "").trim())
        items += ChatItem.User(key(), if (words.isEmpty() && files.isEmpty() && quote == null) parts[0].trim() else words, files, now(), uuid, lastAssistant, quote)
    }

    /** What was said before, elsewhere: it goes on from there. */
    fun goOn(
        from: List<ChatItem>,
        after: String?,
    ) {
        lastKey = maxOf(lastKey, from.maxOfOrNull { it.key } ?: 0)
        items += from
        lastAssistant = after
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
        begun = Begun(items.last().key, (last as? ChatItem.Reply)?.text.orEmpty())
    }

    /** A part of the answer that isn't whole yet: the item it's in, and what was there before it, or which step it is. */
    private class Begun(
        val key: Long,
        val before: String = "",
        val step: String = "",
    )

    private var begun: Begun? = null

    /** The part that was coming is all there. */
    fun whole() {
        begun = null
    }

    /** The part that was coming broke off, and is said again from its start. */
    fun takeBack() {
        val part = begun ?: return
        begun = null
        val at = items.indexOfLast { it.key == part.key }
        when (val item = items.getOrNull(at)) {
            is ChatItem.Reply -> if (part.before.isBlank()) items.removeAt(at) else items[at] = item.copy(text = part.before)
            is ChatItem.Tools -> {
                val steps = item.steps.filter { it.id != part.step }
                if (steps.isEmpty()) items.removeAt(at) else items[at] = item.copy(steps = steps)
            }
            else -> {}
        }
    }

    fun text(more: String) {
        if (more.isEmpty()) return
        val last = items.lastOrNull()
        if (last is ChatItem.Reply) items[items.lastIndex] = last.copy(text = last.text + more, at = now()) else items += ChatItem.Reply(key(), more, now())
    }

    fun newThought(at: Long = 0) {
        step(ChatStep("thought${++thoughts}", null, "", at = at))
        begun = Begun(items.last().key, step = "thought$thoughts")
    }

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
    ) = step(ChatStep(id, chatAct(name, input), toolDetail(name, input), at = at, agent = if (name == "Agent" || name == "Task") ChatAgent(input.optString("description").ifBlank { input.optString("prompt").trim().lineSequence().first().take(60) }, began = now()) else null))

    /** The agent of the latest such step; null when there's none here. */
    internal fun agent(
        which: (ChatStep) -> Boolean,
        change: (ChatAgent) -> ChatAgent,
    ): ChatAgent? {
        for (i in items.indices.reversed()) {
            val item = items[i] as? ChatItem.Tools ?: continue
            if (!item.ofAgents) continue
            val at = item.steps.indexOfFirst(which)
            if (at < 0) continue
            val old = item.steps[at].agent ?: return null
            val new = change(old)
            if (new != old) items[i] = item.copy(steps = item.steps.toMutableList().also { it[at] = it[at].copy(agent = new) })
            return new
        }
        return null
    }

    private fun step(step: ChatStep) {
        dropEmpty()
        val last = items.lastOrNull()
        // Agents sent off once those before are done are others.
        if (last is ChatItem.Tools && last.ofAgents == (step.agent != null) && (step.agent == null || last.steps.any { it.agent?.how == null || it.id == step.id })) {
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
            steps[at] = steps[at].copy(result = cut(toolResult(text, steps[at].act)), failed = failed, agent = steps[at].agent?.answered(text.trim(), failed, now()))
            items[i] = item.copy(steps = steps)
            return
        }
    }

    fun note(
        text: String,
        error: Boolean = false,
        canContinue: Boolean = false,
        undo: String? = null,
        crowded: Boolean = false,
        until: Long = 0,
    ) {
        dropEmpty()
        items += ChatItem.Note(key(), text, error, canContinue, undo, crowded, until)
    }

    fun woke(ended: List<ChatEnded>) {
        if (ended.isEmpty()) return
        dropEmpty()
        val last = items.lastOrNull()
        if (last is ChatItem.Woke) items[items.lastIndex] = last.copy(ended = last.ended + ended, at = now()) else items += ChatItem.Woke(key(), ended, now(), lastAssistant)
    }

    /** Nothing came of it. */
    fun dropWoke() {
        if (items.lastOrNull() is ChatItem.Woke) items.removeAt(items.lastIndex)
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
        /** It's an agent's own. */
        ofAgent: Boolean = false,
    ) {
        this.line = -(line.optString("uuid").hashCode().toLong() and 0xffffffffL) * 1000 - 1
        lineAt = runCatching { Instant.parse(line.optString("timestamp")).toEpochMilli() }.getOrDefault(0L)
        if (line.optString("type") == "user") handedBack(line.optJSONObject("origin"), meanwhile = false)
        if (line.optBoolean("isMeta") || line.optBoolean("isSidechain") && !ofAgent || line.optBoolean("isCompactSummary")) return
        when (line.optString("type")) {
            "user" -> {
                val content = line.optJSONObject("message")?.opt("content")
                userContent(content, stopped, line.optString("uuid"))
                val done = line.optJSONObject("toolUseResult")
                val by = done?.optString("agentId").orEmpty()
                if (done != null && by.isNotEmpty()) {
                    val call = (content as? JSONArray)?.objects().orEmpty().firstOrNull { it.optString("type") == "tool_result" }?.optString("tool_use_id")
                    val took = done.optLong("totalDurationMs")
                    agent({ it.id == call }) { it.copy(id = by, tools = maxOf(it.tools, done.optInt("totalToolUseCount")), ended = if (took > 0 && it.began > 0) it.began + took else it.ended) }
                }
            }
            // Claude Code's words, not Claude's.
            "assistant" -> if (line.optBoolean("isApiErrorMessage")) {
                val why = line.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty().joinToString("\n") { it.optString("text") }
                if (why.isNotBlank()) note(why, error = true, canContinue = true)
            } else {
                for (block in line.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                    when (block.optString("type")) {
                        // Said to nobody, when a chat goes on after it was cut off.
                        "text" -> if (block.optString("text") != NOTHING) {
                            newText()
                            text(block.optString("text"))
                        }
                        "thinking" ->
                            if (block.optString("thinking").isNotBlank()) {
                                newThought()
                                thought(block.optString("thinking"))
                            }
                        "tool_use" ->
                            if (ofAgent && block.optString("name") == HANDBACK) {
                                newText()
                                text(block.optJSONObject("input")?.optString("message").orEmpty())
                            } else {
                                tool(block.optString("id"), block.optString("name"), block.optJSONObject("input") ?: JSONObject())
                            }
                    }
                }
                lastAssistant = line.optString("uuid").ifEmpty { lastAssistant }
            }
            // Written while Claude was working.
            "attachment" -> line.optJSONObject("attachment")?.takeIf { it.optString("type") == "queued_command" }?.let {
                handedBack(it.optJSONObject("origin"), meanwhile = true)
                // Another Claude's words aren't the user's.
                if (it.optJSONObject("origin")?.optString("kind") != "peer") userContent(it.opt("prompt"), stopped, it.optString("source_uuid"), meanwhile = true)
            }
        }
    }

    /** Claude goes on from an agent's report: Claude Code says that it ended only after. */
    private fun handedBack(
        origin: JSONObject?,
        meanwhile: Boolean,
    ) {
        if (origin == null || !origin.optBoolean("handback")) return
        val id = origin.optString("from")
        val said = reportStart(origin.optString("handbackReportText"))
        val agent = agent({ it.agent?.id == id }) { it.copy(said = said, how = ChatEnded.How.Done, ended = now()) }
        if (!meanwhile) woke(listOf(ChatEnded(id, agent?.about ?: origin.optString("name"), ChatEnded.How.Done, said = said)))
    }

    private fun userContent(
        content: Any?,
        stopped: String,
        uuid: String,
        meanwhile: Boolean = false,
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
            // One that came while Claude worked is read then, and is an attachment.
            text.startsWith("<task-notification>") || text.startsWith("[SYSTEM NOTIFICATION") && "<task-notification>" in text -> {
                val ended = ChatEnded.all(text).map { if (it.about.isEmpty()) it.copy(about = nameOf(items, it.id)) else it }
                for (one in ended) agent({ it.agent?.id == one.id }) { it.ended(one, now()) }
                // One that handed its report in was told of with that.
                if (!meanwhile) woke(ended.filter { !it.handed })
            }
            // Commands and their output.
            text.isEmpty() || text.startsWith("<") || text.startsWith("[SYSTEM NOTIFICATION") -> Unit
            else -> user(text, uuid)
        }
    }

    companion object {
        /** The same words the chat widget before this one used, so its chats show their files too. */
        const val FILES_MARK = "\n\nВложения (открой и посмотри их):\n"

        const val MAX_DETAIL = 6_000

        internal const val NOTHING = "No response requested."

        /** The last line of what's longer than that. */
        const val CUT = "\n" + LineDiff.GAP

        internal fun cut(text: String) = text.trim().let { if (it.length <= MAX_DETAIL) it else it.take(MAX_DETAIL) + CUT }

        /** The call an agent gives its report with, where Claude decides by itself what's allowed. */
        internal const val HANDBACK = "SubagentHandback"

        private const val PAGE_ASKED = 12
        private const val PAGE_BYTES = 24L * 1024 * 1024

        /** Fork: what's opened is there at once with only its last questions; the rest comes while they're read. */
        private const val FIRST_ASKED = 3
        private const val FIRST_BYTES = 1024L * 1024

        /** The voice screen's words to Claude, before the user's. */
        // Fork: the note that Claude's last turn was cut off (CUT_WORDS in ChatSession.kt), for Claude only.
        internal val CUT_NOTE = Regex("^\\(Your last turn was cut off part way.*?\\)\\s+", RegexOption.DOT_MATCHES_ALL)
        private val VOICE_NOTE = Regex("^\\((The user switched to|You are talking with) .*?\\)\\s+", RegexOption.DOT_MATCHES_ALL)

        private val VOICE_PICTURE = Regex("\\[The user attached a picture: (\\S+) — look at it\\.\\]")

        internal val REMINDER = Regex("<system-reminder>.*?</system-reminder>", RegexOption.DOT_MATCHES_ALL)

        /** What the user said, without the voice screen's notes to Claude; empty when there's only part of one. */
        fun ownWords(prompt: String) =
            ChatQuote.split(prompt.substringBefore(FILES_MARK.trim()).replace(VOICE_NOTE, "").replace(CUT_NOTE, "").replace(VOICE_PICTURE, "").trim()).second.takeUnless { it.startsWith("(The user switched to") || it.startsWith("[The user attac") }.orEmpty()

        fun resultText(content: Any?): String =
            when (content) {
                is String -> content
                is JSONArray -> content.objects().joinToString("\n") {
                    when (it.optString("type")) {
                        "text" -> it.optString("text")
                        "tool_reference" -> it.optString("tool_name")
                        else -> "[${it.optString("type")}]"
                    }
                }
                else -> ""
            }

        /**
         * Some of a chat from before [end], back to a question of the user's: transcripts grow to tens of megabytes, most
         * of it pictures Claude looked at. [upTo]: as far back as that, instead of so many questions. [follows]: where the
         * part after this one goes on from.
         */
        fun page(
            file: File,
            stopped: String,
            end: Long = file.length(),
            upTo: Long = -1,
            follows: String? = null,
        ): ChatPage {
            val lines = ArrayDeque<String>()
            val atEnd = end == file.length()
            var start = end
            var asked = 0
            var before: String? = null
            RandomAccessFile(file, "r").use { f ->
                val back = LinesBack(f, end)
                while (true) {
                    val line = back.next() ?: break
                    start = back.end
                    lines.addFirst(line)
                    if (upTo >= 0) {
                        if (start <= upTo) break
                        continue
                    }
                    if (!asks(line)) continue
                    asked++
                    if (asked >= PAGE_ASKED || end - start >= PAGE_BYTES || atEnd && asked >= FIRST_ASKED && end - start >= FIRST_BYTES) break
                }
                // What a question follows is where the chat goes on from when it's written anew.
                while (before == null) {
                    val line = back.next() ?: break
                    if ("\"type\":\"assistant\"" in line) before = runCatching { JSONObject(line).takeIf { !it.optBoolean("isSidechain") && it.optString("type") == "assistant" }?.optString("uuid") }.getOrNull()
                }
            }
            // Most of the time goes to this, and each line can be read by itself.
            val parsed = lines.sideBySide { line -> if ("\"uuid\"" in line || WANTED.any { it in line }) runCatching { JSONObject(line) }.getOrNull() else null }
            val (gone, from) = rewritten(parsed, follows)
            val items = ArrayList<ChatItem>()
            val thread = ChatThread(items)
            thread.lastAssistant = before
            lines.forEachIndexed { i, line ->
                if (i in gone || WANTED.none { it in line }) return@forEachIndexed
                parsed[i]?.let { runCatching { thread.saved(it, stopped) } }
            }
            thread.dropEmpty()
            thread.dropWoke()
            return ChatPage(items, start, from, thread.lastAssistant, if (atEnd) filled(lines.filterIndexed { i, _ -> i !in gone }) else null)
        }

        internal fun ofAgent(
            file: File,
            stopped: String,
        ): List<ChatItem> {
            val lines = ArrayDeque<String>()
            RandomAccessFile(file, "r").use { f ->
                val end = file.length()
                val back = LinesBack(f, end)
                while (end - back.end < PAGE_BYTES) {
                    val line = back.next() ?: break
                    if (WANTED.any { it in line }) lines.addFirst(line)
                }
            }
            val items = ArrayList<ChatItem>()
            val thread = ChatThread(items)
            for (line in lines) runCatching { thread.saved(JSONObject(line), stopped, ofAgent = true) }
            thread.dropEmpty()
            return items
        }

        /** How many tokens the chat takes, and the model it's in, as of its last answer. */
        internal fun filled(lines: List<String>): Pair<Int, String?>? {
            for (line in lines.asReversed()) {
                val squeezed = "\"subtype\":\"compact_boundary\"" in line
                if (!squeezed && ("\"type\":\"assistant\"" !in line || "\"usage\"" !in line)) continue
                val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                if (squeezed && o.optString("subtype") == "compact_boundary") return o.optJSONObject("compactMetadata")?.optInt("postTokens")?.takeIf { it > 0 }?.let { it to null }
                if (o.optString("type") != "assistant" || o.optBoolean("isSidechain") || o.optBoolean("isApiErrorMessage")) continue
                val message = o.optJSONObject("message") ?: continue
                val usage = message.optJSONObject("usage") ?: continue
                val all = listOf("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens", "output_tokens").sumOf { usage.optInt(it) }
                if (all > 0) return all to message.optString("model")
            }
            return null
        }

        private fun asks(line: String): Boolean {
            if ("\"type\":\"user\"" !in line || "\"tool_use_id\"" in line) return false
            val one = ArrayList<ChatItem>()
            runCatching { ChatThread(one).saved(JSONObject(line), "") }
            return one.firstOrNull() is ChatItem.User
        }

        /**
         * A message written anew leaves the old one, and all that came of it, in the transcript: each line names the one
         * it follows, so from the last line back there's only what counts. A question off that way takes along what comes
         * until the next one on it. The way back begins at [follows], or at the last line, and what's returned with it is
         * where it goes on before the first.
         */
        internal fun rewritten(
            lines: List<JSONObject?>,
            follows: String? = null,
        ): Pair<Set<Int>, String?> {
            class Link(
                val index: Int,
                val uuid: String,
                val parent: String,
                val asks: Boolean,
            )
            val links =
                lines.mapIndexedNotNull { i, o ->
                    if (o == null || o.optBoolean("isSidechain") || o.optString("uuid").isEmpty()) return@mapIndexedNotNull null
                    val content = o.optJSONObject("message")?.opt("content")
                    val asks = o.optString("type") == "user" && !o.optBoolean("isMeta") && !o.optBoolean("isCompactSummary") && !(content is JSONArray && content.objects().any { it.optString("type") == "tool_result" })
                    Link(i, o.optString("uuid"), if (o.isNull("parentUuid")) "" else o.optString("parentUuid"), asks)
                }
            val byId = links.associateBy { it.uuid }
            val counts = HashSet<String>()
            var first = Int.MAX_VALUE
            var at = follows?.let(byId::get) ?: links.lastOrNull()
            var from: String? = null
            while (at != null && counts.add(at.uuid)) {
                first = minOf(first, at.index)
                from = at.parent.ifEmpty { null }
                at = byId[at.parent]
            }
            val asked = links.filter { it.asks && it.index >= first }
            if (asked.all { it.uuid in counts }) return emptySet<Int>() to from
            val out = HashSet<Int>()
            asked.forEachIndexed { n, link ->
                if (link.uuid !in counts) for (i in link.index until (asked.getOrNull(n + 1)?.index ?: lines.size)) out += i
            }
            return out to from
        }

        /** Claude Code goes on only from what came after that. */
        fun compactedSince(
            file: File,
            uuid: String,
        ): Boolean =
            RandomAccessFile(file, "r").use { f ->
                val back = LinesBack(f, f.length())
                while (true) {
                    val line = back.next() ?: break
                    if ("\"uuid\":\"$uuid\"" in line) return false
                    if ("\"subtype\":\"compact_boundary\"" in line) return true
                }
                false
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

/** [start]: where in the transcript it begins. [follows]: for the part before it. [last]: Claude's last message. */
class ChatPage(
    val items: List<ChatItem>,
    val start: Long,
    val follows: String?,
    val last: String?,
    /** See [ChatThread.filled]; only of the chat's end. */
    val filled: Pair<Int, String?>? = null,
)

/** The lines with what the user and Claude said: most of a transcript is pictures and what tools gave, which needn't even be made text. */
internal inline fun saidLines(
    file: File,
    take: (String) -> Unit,
) = file.inputStream().use { from ->
    val block = ByteArray(256 * 1024)
    var line = ByteArray(16 * 1024)
    var size = 0
    var long = false
    while (true) {
        val n = from.read(block)
        var at = 0
        while (at < n) {
            var end = at
            while (end < n && block[end] != '\n'.code.toByte()) end++
            if (size + end - at > MAX_SAID) long = true
            if (!long) {
                if (size + end - at > line.size) line = line.copyOf(maxOf(line.size * 2, size + end - at))
                System.arraycopy(block, at, line, size, end - at)
                size += end - at
            }
            at = end + 1
            if (end == n) break
            if (!long && said(line, size)) take(String(line, 0, size, Charsets.UTF_8))
            size = 0
            long = false
        }
        if (n < 0) break
    }
}

internal const val MAX_SAID = 200_000

internal fun said(
    line: ByteArray,
    size: Int,
): Boolean {
    // One byte a letter is quick to make, and the names looked for are plain.
    val plain = String(line, 0, size, Charsets.ISO_8859_1)
    return "\"type\":\"user\"" in plain && "\"tool_use_id\"" !in plain || "\"type\":\"assistant\"" in plain && "\"type\":\"text\"" in plain || "\"type\":\"queued_command\"" in plain
}

/** By as many threads as there are cores, in the same order. */
internal fun <T, R> List<T>.sideBySide(work: (T) -> R): List<R> {
    val out = arrayOfNulls<Any?>(size)
    IntStream.range(0, size).parallel().forEach { out[it] = work(this[it]) }
    @Suppress("UNCHECKED_CAST")
    return out.asList() as List<R>
}

/** A transcript's lines from [end] back, without the pictures in them. */
internal class LinesBack(
    private val f: RandomAccessFile,
    var end: Long,
) {
    /** What's read and not given yet: the bytes from [at] on. */
    private var read = ByteArray(0)
    private var at = end

    fun next(): String? {
        while (end > 0) {
            if (at == end) more()
            val last = if (read[(end - 1 - at).toInt()] == NEWLINE) end - 1 else end
            var start = last
            while (true) {
                if (start == at) {
                    if (at == 0L) break
                    more()
                }
                if (read[(start - 1 - at).toInt()] == NEWLINE) break
                start--
            }
            end = start
            // What Claude Code sent, word for word: a fifth of a transcript, and nothing of it is shown.
            if (last - start > REQUEST.size && REQUEST.indices.all { read[(start - at).toInt() + it] == REQUEST[it] }) continue
            val line = String(read, (start - at).toInt(), (last - start).toInt(), Charsets.UTF_8)
            if (line.isNotEmpty()) return if (line.length > LONG) slim(line) else line
        }
        return null
    }

    private fun more() {
        val kept = (end - at).toInt()
        val size = minOf(at, maxOf(BLOCK, kept).toLong()).toInt()
        val all = ByteArray(size + kept)
        f.seek(at - size)
        f.readFully(all, 0, size)
        System.arraycopy(read, 0, all, size, kept)
        read = all
        at -= size
    }

    companion object {
        private const val NEWLINE = '\n'.code.toByte()
        private const val BLOCK = 256 * 1024
        private const val LONG = 20_000
        private val REQUEST = "{\"type\":\"api-request".toByteArray()

        /** Pictures are written as text a megabyte long. */
        fun slim(line: String): String {
            val out = StringBuilder()
            var from = 0
            while (true) {
                val key = KEYS.mapNotNull { k -> line.indexOf(k, from).takeIf { it >= 0 }?.let { it + k.length } }.minOrNull() ?: break
                val close = line.indexOf('"', key)
                if (close < 0) break
                // A picture's has no quotes or backslashes, so what's cut is a whole value.
                out.append(line, from, if (close - key > 1000) key else close)
                from = close
            }
            return out.append(line, from, line.length).toString()
        }

        private val KEYS = listOf("\"data\":\"", "\"base64\":\"")
    }
}

/** What Claude did to a file, each time it did: its path, then lines as in a diff. No [edits] when there's no text to show. */
@Immutable
data class FileChange(
    val path: String,
    val edits: List<String>,
    val what: ChatUndone.What = ChatUndone.What.Changed,
    val added: Int = edits.sumOf { e -> e.lineSequence().drop(1).count { it.startsWith("+") } },
    val removed: Int = edits.sumOf { e -> e.lineSequence().drop(1).count { it.startsWith("-") } },
    /** When last, as far as it's known. */
    val at: Long = 0,
)

/** Each question with all that came of it. */
internal fun turns(items: List<ChatItem>): List<List<ChatItem>> {
    val out = ArrayList<ArrayList<ChatItem>>()
    for (item in items) if (item is ChatItem.User || out.isEmpty()) out += arrayListOf(item) else out.last() += item
    return out
}

/** Of a turn: what Claude did when asked, and each time it went on by itself after. */
internal fun parts(turn: List<ChatItem>): List<List<ChatItem>> {
    val out = ArrayList<ArrayList<ChatItem>>()
    for (item in turn) if (item is ChatItem.Woke || out.isEmpty()) out += arrayListOf(item) else out.last() += item
    return out
}

/** By its own tools: what a command changes [ChatUndo] knows. */
fun changes(items: List<ChatItem>): List<FileChange> =
    items
        .filterIsInstance<ChatItem.Tools>()
        .flatMap { it.steps }
        .filter { !it.failed && it.result != null && (it.act?.verb == Act.Verb.Edit || it.act?.verb == Act.Verb.Write) && it.detail.startsWith("/") }
        .groupBy { it.detail.lineSequence().first() }
        .map { (path, steps) -> FileChange(path, steps.map { it.detail }) }

/** [Steps.label] with the names newer Claude Codes and connectors use. */
/** Before a command that's its own name. */
internal const val RAW = "$ "

fun chatAct(
    name: String,
    input: JSONObject,
): Act =
    when {
        name == "Agent" || name == "Task" -> Act(Act.Verb.Subtask, input.optString("description").take(60))
        // Nothing is said of it, as Codex never does.
        name == "Bash" && input.optString("description").isBlank() -> Act(Act.Verb.Run, RAW + input.optString("command").trim().replace(Regex("\\s+"), " ").take(60))
        name == "Skill" -> Act(Act.Verb.Tool, input.optString("skill"))
        name == "TaskCreate" || name == "TaskUpdate" || name == "TaskList" || name == "TaskGet" -> Act(Act.Verb.Plan, input.optString("subject").take(60))
        ChatChecklist.isPlan(name) -> Act(Act.Verb.Plan)
        name.startsWith("mcp__") -> Act(Act.Verb.Tool, ChatConnector.pack(name, input))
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
    /** Leave is asked for it: all of it's there to see. */
    asked: Boolean = false,
): String {
    ChatChecklist.detail(name, input)?.let { return it }
    val text =
        when (name) {
            "Bash" -> input.optString("command")
            // Claude names the lines around, too: only what's different counts.
            "Edit" -> input.optString("file_path") + "\n" + LineDiff.of(input.optString("old_string"), input.optString("new_string")).text
            "NotebookEdit" -> input.optString("notebook_path") + "\n" + marked("+ ", input.optString("new_source"))
            "Write" -> input.optString("file_path") + "\n" + marked("+ ", input.optString("content"))
            "ExitPlanMode" -> input.optString("plan")
            "AskUserQuestion" -> input.optJSONArray("questions")?.objects().orEmpty().joinToString("\n") { it.optString("question") }
            "Agent", "Task" -> input.optString("prompt")
            "SendUserFile" -> (input.optJSONArray("files")?.let { files -> (0 until files.length()).map { files.optString(it) } }.orEmpty() + input.optString("caption")).joinToString("\n")
            "Read", "Glob", "Grep", "WebFetch", "WebSearch" -> input.firstString("file_path", "pattern", "url", "query")
            else -> if (telegramAct(name) != null) telegramDetail(input) else readable(input, all = asked)
        }
    return if (asked) text.trim() else ChatThread.cut(text)
}

/** For people, not programs: a name and what it is on each line. */
internal fun readable(
    json: Any?,
    indent: String = "",
    /** Also what's empty: that may be what a text is replaced with. */
    all: Boolean = false,
): String =
    when (json) {
        is JSONObject ->
            json
                .keys()
                .asSequence()
                .filterNot { !all && (json.isNull(it) || json.opt(it).let { v -> v == "" || v is JSONArray && v.length() == 0 || v is JSONObject && v.length() == 0 }) }
                .joinToString("\n") { key ->
                    val value = json.opt(key)
                    val text = readable(value, "$indent  ", all)
                    val below = '\n' in text || value is JSONObject || value is JSONArray && value.opt(0) is JSONObject
                    "$indent$key:" + if (!below) " ${text.trim()}" else if (value is String) "\n" + text.prependIndent("$indent  ") else "\n$text"
                }
        is JSONArray -> {
            val parts = (0 until json.length()).map { json.opt(it) }
            if (parts.any { it is JSONObject || it is JSONArray }) parts.joinToString("\n") { readable(it, indent, all).let { t -> indent + "- " + t.trimStart().replace("\n", "\n  ") } } else parts.joinToString(", ")
        }
        else -> json.toString()
    }

private val ERROR_TAG = Regex("</?tool_use_error>")

/** What a tool gave, without what's there for Claude and for a terminal. */
internal fun toolResult(
    text: String,
    act: Act?,
): String {
    val plain = text.replace(ChatThread.REMINDER, "").replace(ERROR_TAG, "").let { if ('\u001b' in it) it.replace(ESCAPES, "") else it }.trim()
    // A connector answers as a program does.
    val json = act?.what?.startsWith("mcp__") == true && plain.length <= MAX_JSON && (plain.startsWith("{") && plain.endsWith("}") || plain.startsWith("[{") && plain.endsWith("}]"))
    if (!json) return plain
    return runCatching {
        val from = JSONTokener(plain)
        val value = from.nextValue()
        // All of it, or it's something else that only begins so.
        if (from.nextClean() == '\u0000') readable(value) else plain
    }.getOrDefault(plain).ifBlank { plain }
}

private const val MAX_JSON = 60_000

private fun marked(
    mark: String,
    text: String,
) = text.lines().joinToString("\n") { mark + it }

/**
 * Fork: a message a program said in the user's name ("omalauncher-chat ID say" from a script, the server's mail, a schedule's
 * reminder), marked as such by its first words: "[Мак] ✅ готово: …". It's shown as from that program, not as the user's.
 * Two letters at least, so a ticked "[x] " of the user's own isn't taken for one.
 */
internal object ChatFrom {
    private val MARK = Regex("^\\[(\\p{L}[^\\[\\]\\n]{1,39})] ")

    /** Who said it, and what. */
    fun of(text: String): Pair<String, String>? = MARK.find(text)?.let { it.groupValues[1].trim() to text.substring(it.range.last + 1).trimStart() }

    // With the time it was said, as older ones of the mozg postman have it.
    private val REF = Regex("\\s*\\[[^\\]\\s]{2,80}](\\s*\\(\\d{1,2}:\\d{2}\\))?\\s*$")

    /** Where a reference for Claude at its end begins ("… [R-20261207-1342]"): the user needn't read it. -1 when there's none. */
    fun refAt(text: String) = REF.find(text)?.range?.first ?: -1
}
