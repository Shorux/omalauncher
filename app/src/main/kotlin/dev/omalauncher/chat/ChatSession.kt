package dev.omalauncher.chat

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.killTree
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.Steps
import dev.omalauncher.voice.json
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread

private const val TAG = "chat"

@Immutable
data class ChatQuestion(
    val question: String,
    val options: List<Pair<String, String>>,
    val many: Boolean,
)

/** Something Claude waits for: leave to use a tool, or an answer. */
class ChatAsk(
    val id: String,
    val act: Act,
    val tool: String,
    val detail: String,
    val questions: List<ChatQuestion>,
    internal val input: JSONObject,
    internal val suggestions: JSONArray,
) {
    /** Claude says what it would remember; without that, "always" would ask again. */
    val offersAlways = suggestions.objects().any { it.optString("type") != "setMode" }
}

enum class ChatMode(
    val flag: String,
    val label: Int,
) {
    Ask("default", R.string.chat_mode_ask),
    Edits("acceptEdits", R.string.chat_mode_edits),
    Auto("auto", R.string.chat_mode_auto),
    Plan("plan", R.string.chat_mode_plan),
}

/**
 * Fork: one chat with Claude Code, over stream-json both ways (`claude -p`, as ClaudeLink does for voice). Claude runs
 * only while there's something to do: the first message starts it, and it ends after [IDLE_MS] without work. Its
 * transcript is what stays, and the next message resumes it, also after Android killed it.
 */
@MainThread
class ChatSession(
    private val context: Context,
    private val proot: Proot,
    id: String?,
    title: String,
    val cwd: String,
    private val store: ChatStore,
) {
    var id by mutableStateOf(id)
        private set

    var title by mutableStateOf(title)

    val items = mutableStateListOf<ChatItem>()
    val asks = mutableStateListOf<ChatAsk>()
    val files = mutableStateListOf<String>()
    val draft = TextFieldState()

    var loading by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set

    var stopping by mutableStateOf(false)
        private set

    var retrying by mutableStateOf(false)
        private set

    var startedAt by mutableLongStateOf(0L)
        private set

    var background by mutableIntStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val talk = ChatThread(items)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "chat-write").apply { isDaemon = true } }

    private var process: Process? = null
    private var file: File? = null

    /** The transcript's time when it was last read here, or last written by this chat's own Claude. */
    private var readAt = 0L

    /** Said while another window's Claude is being closed. Null when none is. */
    private var waiting: ArrayList<String>? = null
    private var requests = 0
    private val complaints = ArrayDeque<String>()

    private var streamed = false
    private var answered = false
    private val pending = StringBuilder()

    val running get() = process != null

    fun load(from: File) {
        file = from
        loading = true
        val at = from.lastModified()
        val stopped = context.getString(R.string.chat_stopped)
        thread(name = "chat-load", isDaemon = true) {
            val saved = runCatching { ChatThread.load(from, stopped) }.getOrElse { emptyList() }
            main.post {
                loading = false
                val first = readAt == 0L
                // Something was said meanwhile: what's shown is ahead of what was read.
                if (!first && (busy || process != null)) return@post
                readAt = at
                // Keys of what's written from now on must not meet the saved ones, and reading it again keeps them.
                val shown = saved.mapIndexed { i, item -> item.withKey(i - SAVED_KEYS) }
                if (first) {
                    items.addAll(0, shown)
                } else {
                    items.clear()
                    items.addAll(shown)
                }
            }
        }
    }

    /** Another window may have this chat and go on with it: what it says shows here too. */
    fun follow() {
        val f = file ?: return
        if (loading || busy || process != null || burying > 0) return
        if (f.lastModified() != readAt) load(f)
    }

    fun send() {
        val text = draft.text.toString().trim()
        if (text.isEmpty() && files.isEmpty()) return
        val message = if (files.isEmpty()) text else text + ChatThread.FILES_MARK + files.joinToString("\n")
        if (!say(message)) return
        if (title.isEmpty()) title = text.lineSequence().firstOrNull().orEmpty().take(80)
        draft.clearText()
        files.clear()
    }

    fun goOn() {
        say(context.getString(R.string.chat_continue_message))
    }

    private fun say(message: String): Boolean {
        val id = id
        val queue = waiting
        if (process == null && queue == null && id == null && !start()) return false
        flush()
        talk.user(message)
        if (!busy) startedAt = System.currentTimeMillis()
        busy = true
        answered = false
        main.removeCallbacks(idle)
        when {
            process != null -> tell(message)
            queue != null -> queue += message
            id != null -> takeOver(id, message)
        }
        return true
    }

    private fun tell(message: String) = write(json("type" to "user", "message" to json("role" to "user", "content" to message)))

    /** Two Claudes in one chat would write over each other's turns, so the other window's ends and this one goes on. */
    private fun takeOver(
        id: String,
        message: String,
    ) {
        val queue = arrayListOf(message)
        waiting = queue
        thread(name = "chat-take", isDaemon = true) {
            store.closeElsewhere(id)
            main.post {
                if (waiting !== queue) return@post
                waiting = null
                if (start()) queue.forEach(::tell) else busy = false
            }
        }
    }

    fun stop() {
        if (waiting != null) {
            waiting = null
            busy = false
            talk.note(context.getString(R.string.chat_stopped))
            return
        }
        val p = process ?: return
        if (!busy || stopping) return
        stopping = true
        asks.clear()
        request(json("subtype" to "interrupt"))
        main.postDelayed({ if (process === p && stopping) end() }, STOP_MS)
    }

    fun allow(
        ask: ChatAsk,
        always: Boolean,
    ) {
        val response = json("behavior" to "allow", "updatedInput" to ask.input)
        if (always) {
            // For this chat only: nothing is written to the settings.
            val rules = JSONArray()
            for (rule in ask.suggestions.objects()) if (rule.optString("type") != "setMode") rules.put(JSONObject(rule.toString()).put("destination", "session"))
            response.put("updatedPermissions", rules)
        }
        respond(ask, response)
    }

    fun deny(ask: ChatAsk) = respond(ask, json("behavior" to "deny", "message" to "The user said no to this. Don't do it another way: say what you'd do instead, or ask."))

    fun answer(
        ask: ChatAsk,
        answers: Map<String, String>,
    ) {
        val input = JSONObject(ask.input.toString())
        input.put("answers", JSONObject().apply { for ((q, a) in answers) put(q, a) })
        respond(ask, json("behavior" to "allow", "updatedInput" to input))
    }

    private fun respond(
        ask: ChatAsk,
        response: JSONObject,
    ) {
        if (!asks.remove(ask)) return
        write(json("type" to "control_response", "response" to json("subtype" to "success", "request_id" to ask.id, "response" to response)))
    }

    fun setMode(mode: ChatMode) {
        store.mode = mode
        if (process != null) request(json("subtype" to "set_permission_mode", "mode" to mode.flag))
    }

    fun attach(uris: List<Uri>) {
        thread(name = "chat-attach", isDaemon = true) {
            for (uri in uris) {
                val path = runCatching { copy(uri) }.onFailure { Log.w(TAG, "can't copy a file", it) }.getOrNull() ?: continue
                main.post { if (path !in files) files += path }
            }
        }
    }

    private fun copy(uri: Uri): String? {
        val resolver = context.contentResolver
        val name =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: uri.lastPathSegment
                ?: "file"
        val safe = name.substringAfterLast('/').replace(Regex("[\\x00-\\x1f]"), "").takeLast(100).ifEmpty { "file" }
        val path = "$FILES_DIR/${System.currentTimeMillis()}-$safe"
        val dir = proot.guestFile(FILES_DIR) ?: return null
        dir.mkdirs()
        val to = File(dir, path.substringAfterLast('/'))
        resolver.openInputStream(uri)?.use { from -> to.outputStream().use { from.copyTo(it) } } ?: return null
        return path
    }

    private fun command(): String {
        val resume = id?.let { " --resume ${shellQuote(it)}" }.orEmpty()
        return "cd ${shellQuote(cwd)} 2>/dev/null || cd; exec claude -p --input-format stream-json --output-format stream-json --verbose " +
            "--include-partial-messages --permission-prompt-tool stdio --permission-mode ${store.mode.flag} " +
            "--append-system-prompt ${shellQuote(PROMPT)} --allowedTools Read,Glob,Grep,WebSearch$resume"
    }

    private fun start(): Boolean {
        val p =
            runCatching { proot.process(command()).redirectErrorStream(false).start() }.getOrElse {
                talk.note(context.getString(R.string.chat_cant_start, it.message.orEmpty()), error = true)
                return false
            }
        process = p
        complaints.clear()
        pending.clear()
        background = 0
        thread(name = "chat-read", isDaemon = true) {
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    val ev = runCatching { JSONObject(line) }.getOrNull() ?: return@forEachLine
                    main.post { if (process === p) runCatching { read(ev) }.onFailure { Log.w(TAG, "can't read Claude's line", it) } }
                }
            }
            val code = runCatching { p.waitFor() }.getOrDefault(-1)
            main.post { exited(p, code) }
        }
        thread(name = "chat-err", isDaemon = true) {
            runCatching {
                p.errorStream.bufferedReader().forEachLine { line ->
                    main.post {
                        if (process === p) {
                            complaints.addLast(line)
                            while (complaints.size > 10) complaints.removeFirst()
                        }
                    }
                }
            }
        }
        request(json("subtype" to "initialize"))
        return true
    }

    private fun request(request: JSONObject) = write(json("type" to "control_request", "request_id" to "chat${++requests}", "request" to request))

    private fun write(message: JSONObject) {
        val p = process ?: return
        val line = message.toString() + "\n"
        writer.execute {
            runCatching {
                p.outputStream.write(line.toByteArray())
                p.outputStream.flush()
            }.onFailure { Log.w(TAG, "can't write to Claude", it) }
        }
    }

    private fun read(ev: JSONObject) {
        when (ev.optString("type")) {
            "system" -> system(ev)
            "stream_event" -> if (ev.isNull("parent_tool_use_id")) ev.optJSONObject("event")?.let(::stream)
            "assistant" ->
                if (ev.isNull("parent_tool_use_id")) {
                    flush()
                    for (block in ev.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                        when (block.optString("type")) {
                            "tool_use" -> talk.tool(block.optString("id"), block.optString("name"), block.optJSONObject("input") ?: JSONObject())
                            // Claude Code's own words, such as an error's, aren't streamed.
                            "text" ->
                                if (!streamed) {
                                    talk.newText()
                                    talk.text(block.optString("text"))
                                    answered = true
                                }
                        }
                    }
                }
            "user" ->
                if (ev.isNull("parent_tool_use_id")) {
                    flush()
                    for (block in ev.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                        if (block.optString("type") == "tool_result") talk.result(block.optString("tool_use_id"), ChatThread.resultText(block.opt("content")), block.optBoolean("is_error"))
                    }
                }
            "result" -> done(ev)
            "control_request" -> ask(ev)
            "control_cancel_request" -> asks.removeAll { it.id == ev.optString("request_id") }
        }
    }

    private fun system(ev: JSONObject) {
        when (ev.optString("subtype")) {
            "init" -> {
                ev.optString("session_id").takeIf { it.isNotEmpty() && it != id }?.let {
                    id = it
                    store.refresh()
                }
            }
            "api_retry" -> retrying = true
            "compact_boundary" -> talk.note(context.getString(R.string.chat_compacted))
            "background_tasks_changed" -> {
                background = ev.optJSONArray("tasks")?.length() ?: 0
                scheduleIdle()
            }
        }
    }

    private fun stream(e: JSONObject) {
        when (e.optString("type")) {
            "message_start" -> {
                // A turn Claude starts by itself, when a background task ended, too.
                if (!busy) {
                    busy = true
                    startedAt = System.currentTimeMillis()
                }
                retrying = false
                streamed = false
                main.removeCallbacks(idle)
            }
            "content_block_start" ->
                if (e.optJSONObject("content_block")?.optString("type") == "text") {
                    flush()
                    talk.newText()
                }
            "content_block_delta" -> {
                val delta = e.optJSONObject("delta") ?: return
                if (delta.optString("type") != "text_delta") return
                streamed = true
                answered = true
                if (pending.isEmpty()) main.postDelayed(flushing, FLUSH_MS)
                pending.append(delta.optString("text"))
            }
        }
    }

    private val flushing = Runnable { flush() }

    /** Words come many times a frame: shown together, the reply is laid out again once. */
    private fun flush() {
        main.removeCallbacks(flushing)
        if (pending.isEmpty()) return
        talk.text(pending.toString())
        pending.clear()
    }

    private fun done(ev: JSONObject) {
        flush()
        val said = if (ev.isNull("result")) "" else ev.optString("result")
        val wasStopped = stopping
        busy = false
        stopping = false
        retrying = false
        asks.clear()
        when {
            wasStopped -> talk.note(context.getString(R.string.chat_stopped))
            ev.optBoolean("is_error") ->
                if (!answered) {
                    val why = said.ifEmpty { ev.optJSONArray("errors")?.optString(0).orEmpty() }.ifEmpty { ev.optString("subtype") }
                    talk.note(why, error = true, canContinue = true)
                }
            // A command such as /context answers only here.
            !answered && said.isNotBlank() -> {
                talk.newText()
                talk.text(said)
            }
        }
        answered = false
        if (!wasStopped) store.tell(this, context.getString(R.string.chat_notify_done), said)
        store.refresh()
        scheduleIdle()
    }

    private fun ask(ev: JSONObject) {
        val requestId = ev.optString("request_id")
        val req = ev.optJSONObject("request") ?: JSONObject()
        if (req.optString("subtype") != "can_use_tool") {
            write(json("type" to "control_response", "response" to json("subtype" to "error", "request_id" to requestId, "error" to "not supported")))
            return
        }
        flush()
        val tool = req.optString("tool_name")
        val input = req.optJSONObject("input") ?: JSONObject()
        val questions =
            if (tool != "AskUserQuestion") {
                emptyList()
            } else {
                input.optJSONArray("questions")?.objects().orEmpty().map { q ->
                    ChatQuestion(
                        q.optString("question"),
                        q.optJSONArray("options")?.objects().orEmpty().map { it.optString("label") to it.optString("description") },
                        q.optBoolean("multiSelect"),
                    )
                }
            }
        val ask = ChatAsk(requestId, Steps.label(tool, input), tool, toolDetail(tool, input), questions, input, req.optJSONArray("permission_suggestions") ?: JSONArray())
        asks += ask
        store.tell(this, context.getString(if (questions.isEmpty()) R.string.chat_notify_permission else R.string.chat_notify_question), questions.firstOrNull()?.question ?: ask.detail)
    }

    private val idle = Runnable { if (!busy && asks.isEmpty() && background == 0) end() }

    private fun scheduleIdle() {
        main.removeCallbacks(idle)
        if (!busy && background == 0) main.postDelayed(idle, IDLE_MS)
    }

    /** Claude ends; the chat stays. */
    fun end() {
        val p = process ?: return
        process = null
        val cut = busy
        settle()
        if (cut) talk.note(context.getString(R.string.chat_stopped))
        bury(p)
    }

    private fun settle() {
        flush()
        main.removeCallbacks(idle)
        busy = false
        stopping = false
        retrying = false
        background = 0
        asks.clear()
    }

    private fun exited(
        p: Process,
        code: Int,
    ) {
        if (process !== p) return
        process = null
        val cut = busy && !stopping
        val why = complaints.joinToString("\n").trim()
        Log.i(TAG, "Claude exited $code, ${why.length} chars of complaints")
        settle()
        if (cut) {
            // 137 and 143: killed, which here is Android short of memory.
            val killed = code == 137 || code == 143 || why.isEmpty()
            talk.note(if (killed) context.getString(R.string.chat_killed) else why.takeLast(500), error = true, canContinue = true)
            store.tell(this, context.getString(R.string.chat_notify_cut), null)
        }
        bury(p)
    }

    /** What it wrote last is shown already: the transcript isn't read again for that. */
    private fun bury(p: Process) {
        burying++
        thread(name = "chat-end", isDaemon = true) {
            killTree(p)
            runCatching { p.waitFor() }
            val at = file?.lastModified() ?: 0L
            main.post {
                readAt = at
                burying--
            }
        }
    }

    private var burying = 0

    private companion object {
        const val FILES_DIR = "${Proot.GUEST_DOWNLOADS}/chat"

        const val IDLE_MS = 5 * 60_000L
        const val STOP_MS = 8_000L
        const val FLUSH_MS = 50L

        const val SAVED_KEYS = 1_000_000L

        const val PROMPT =
            "The user reads your replies in a chat app on their phone, not in a terminal. It renders markdown, but the screen is " +
                "narrow: keep tables to two or three short columns and code lines short where you can."
    }
}

private fun ChatItem.withKey(key: Long): ChatItem =
    when (this) {
        is ChatItem.User -> copy(key = key)
        is ChatItem.Reply -> copy(key = key)
        is ChatItem.Tools -> copy(key = key)
        is ChatItem.Note -> copy(key = key)
    }
