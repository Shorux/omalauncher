package dev.omalauncher.chat

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.shellQuote
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import kotlin.concurrent.thread

/** Fork: a service Claude can look in and do things in (MCP). */
data class ChatLink(
    /** As Claude Code calls it. */
    val name: String,
    val state: State,
    val from: From,
    /** Where it is: a host, or a program on the phone. */
    val address: String,
    val does: Set<ChatConnector.Does>,
) {
    enum class State { On, Connecting, Login, Failed, Off }

    /** The user's Claude account, this phone's settings of Claude Code, or a folder's or a plugin's. */
    enum class From { Account, Phone, Other }

    val title get() = ChatConnector.titleOf(name.removePrefix(ACCOUNT))

    val isOn get() = state != State.Off

    internal fun json(): JSONObject = JSONObject().put("name", name).put("state", state.name).put("from", from.name).put("address", address).put("does", JSONArray(does.map { it.name }))

    internal companion object {
        const val ACCOUNT = "claude.ai "

        fun of(kept: JSONObject): ChatLink? =
            runCatching {
                val does = kept.getJSONArray("does")
                ChatLink(kept.getString("name"), State.valueOf(kept.getString("state")), From.valueOf(kept.getString("from")), kept.getString("address"), (0 until does.length()).mapTo(LinkedHashSet()) { ChatConnector.Does.valueOf(does.getString(it)) })
            }.getOrNull()

        /** As Claude Code tells of it. What it's begun with may hold keys, and isn't taken. */
        fun told(server: JSONObject): ChatLink? {
            val name = server.optString("name").ifEmpty { return null }
            val config = server.optJSONObject("config")
            val from =
                when (server.optString("source").ifEmpty { server.optString("scope") }) {
                    "claudeai" -> From.Account
                    "user" -> From.Phone
                    else -> From.Other
                }
            val address = config?.optString("url")?.ifEmpty { null }?.let(::hostOf) ?: config?.optString("command")?.substringAfterLast('/').orEmpty()
            val tools = server.optJSONArray("tools")
            val does =
                (0 until (tools?.length() ?: 0)).mapNotNullTo(sortedSetOf<ChatConnector.Does>()) {
                    val tool = tools!!.optJSONObject(it) ?: return@mapNotNullTo null
                    // One that can't be told by its name isn't to pass for harmless.
                    ChatConnector.doesOf(tool.optString("name")) ?: if (tool.optJSONObject("annotations")?.optBoolean("readOnly") == true) ChatConnector.Does.Look else ChatConnector.Does.Edit
                }
            return ChatLink(name, stateOf(server.optString("status")), from, address, does)
        }

        fun stateOf(status: String) =
            when (status) {
                "connected" -> State.On
                "needs-auth" -> State.Login
                "disabled" -> State.Off
                "pending" -> State.Connecting
                else -> State.Failed
            }

        /** The address as it's typed, with what's left out; null if it's none. A key isn't to go over the net in plain sight. */
        fun addressOf(typed: String): String? {
            val url = typed.trim().let { if ("://" in it) it else "https://$it" }.ifEmpty { null } ?: return null
            val host = hostOf(url)?.lowercase() ?: return null
            val here = host == "localhost" || host.startsWith("127.") || host.startsWith("192.168.") || host.startsWith("10.")
            return url.takeIf { here && it.startsWith("http://", true) || '.' in host && it.startsWith("https://", true) }
        }

        fun hostOf(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()?.removePrefix("www.")

        /** A name for the one at [url] as Claude Code takes them, and not one of [taken]. */
        fun nameFor(
            url: String,
            taken: Collection<String>,
        ): String {
            val parts = hostOf(url).orEmpty().split('.').filter { it.isNotEmpty() }
            val name = (parts.dropLast(1).firstOrNull { it !in DULL } ?: parts.firstOrNull() ?: "server").replace(Regex("[^A-Za-z0-9_-]"), "-")
            return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name-$it" }.first { it !in taken }
        }

        private val DULL = setOf("mcp", "api", "www", "remote", "server")
    }
}

/** All of them, for the settings. Claude Code keeps them and tells of them: a `claude` of its own, nothing is said to the model. */
class ChatLinks internal constructor(
    private val proot: Proot,
    private val prefs: SharedPreferences,
    private val held: ChatHeld,
    private val absent: () -> Boolean,
    /** What chats can reach is another now. */
    private val changed: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    var all by mutableStateOf(kept())
        private set

    /** It's being found out. */
    var looking by mutableStateOf(false)
        private set

    /** Claude Code didn't say. */
    var silent by mutableStateOf(false)
        private set

    /** It can be asked. */
    var ready by mutableStateOf(false)
        private set

    private var process: Process? = null
    private val answers = HashMap<String, (JSONObject?) -> Unit>()
    private var asked = 0
    private var shown = 0

    /** Connected anew once by itself. */
    private val again = HashSet<String>()

    /** The one the user went to sign in to, or an empty name: to the account's page of them. */
    private var gone: String? = null

    private fun kept() = runCatching { JSONArray(prefs.getString(KEPT, "[]")).let { a -> (0 until a.length()).mapNotNull { ChatLink.of(a.getJSONObject(it)) } } }.getOrDefault(emptyList())

    private fun show(links: List<ChatLink>) {
        val sorted = links.sortedBy { it.title.lowercase() }
        if (sorted == all) return
        all = sorted
        prefs.edit().putString(KEPT, JSONArray(sorted.map { it.json() }).toString()).apply()
    }

    private fun put(
        name: String,
        state: ChatLink.State,
    ) = show(all.map { if (it.name == name) it.copy(state = state) else it })

    /** The page is there. */
    fun open() {
        if (shown++ == 0) start()
    }

    fun close() {
        if (--shown == 0) end()
    }

    fun lookAgain() {
        end()
        start()
    }

    private fun start() {
        if (process != null) return
        looking = true
        silent = false
        again.clear()
        thread(name = "chat-links", isDaemon = true) {
            val p = runCatching { proot.process(COMMAND).redirectErrorStream(true).start() }.onFailure { Log.w(TAG, "can't ask Claude Code", it) }.getOrNull()
            main.post {
                if (p == null) return@post quiet()
                if (shown == 0 || process != null) return@post bury(p)
                process = p
                thread(name = "chat-links-read", isDaemon = true) {
                    runCatching {
                        p.inputStream.bufferedReader().forEachLine { line ->
                            if ("\"control_response\"" !in line) return@forEachLine
                            val r = runCatching { JSONObject(line).getJSONObject("response") }.getOrNull() ?: return@forEachLine
                            main.post { if (process === p) answers.remove(r.optString("request_id"))?.invoke(if (r.optString("subtype") == "success") r.optJSONObject("response") ?: JSONObject() else null) }
                        }
                    }
                    main.post {
                        if (process !== p) return@post
                        process = null
                        bury(p)
                        quiet()
                    }
                }
                ask("initialize") {
                    ready = true
                    look(p)
                }
            }
        }
    }

    private fun quiet() {
        looking = false
        ready = false
        silent = true
        show(all.map { if (it.state == ChatLink.State.Connecting) it.copy(state = ChatLink.State.Failed) else it })
    }

    private fun end() {
        val p = process
        process = null
        ready = false
        answers.clear()
        connecting.clear()
        hoped = null
        looking = false
        if (p != null) bury(p)
    }

    private fun bury(p: Process) {
        thread(name = "chat-links-end", isDaemon = true) {
            runCatching { p.outputStream.close() }
            if (!runCatching { p.waitFor(END_S, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)) p.destroy()
        }
    }

    private fun ask(
        subtype: String,
        vararg more: Pair<String, Any>,
        then: (JSONObject?) -> Unit = {},
    ) {
        val p = process ?: return
        val id = "links${++asked}"
        answers[id] = then
        val request = JSONObject().put("subtype", subtype).apply { for ((key, value) in more) put(key, value) }
        val line = JSONObject().put("type", "control_request").put("request_id", id).put("request", request).toString() + "\n"
        thread(name = "chat-links-write", isDaemon = true) {
            synchronized(p) {
                runCatching {
                    p.outputStream.write(line.toByteArray())
                    p.outputStream.flush()
                }
            }
        }
    }

    private var runs = 0

    /** Until each has said something. */
    private fun look(
        p: Process,
        tries: Int = TRIES,
        run: Int = ++runs,
    ) {
        if (process !== p || run != runs) return
        looking = true
        ask("mcp_status") { said ->
            thread(name = "chat-links-off", isDaemon = true) {
                val off = held.refused()
                main.post { if (process === p && run == runs) told(p, said, off, tries, run) }
            }
        }
    }

    private fun told(
        p: Process,
        said: JSONObject?,
        off: Set<String>,
        tries: Int,
        run: Int,
    ) {
        val servers = said?.optJSONArray("mcpServers") ?: return quiet()
        var links = (0 until servers.length()).mapNotNull { servers.optJSONObject(it)?.let { one -> ChatLink.told(one) } }
        folderOff.clear()
        links.mapNotNullTo(folderOff) { link -> link.name.takeIf { link.state == ChatLink.State.Off } }
        // What one that isn't connected can do is known from before.
        links = links.map { link -> if (link.does.isEmpty()) link.copy(does = all.firstOrNull { it.name == link.name }?.does.orEmpty()) else link }
        // Those turned off aren't told of at all.
        links = links.filter { it.name !in off } + off.map { name -> (all.firstOrNull { it.name == name } ?: ChatLink(name, ChatLink.State.Off, if (name.startsWith(ChatLink.ACCOUNT)) ChatLink.From.Account else ChatLink.From.Other, "", emptySet())).copy(state = ChatLink.State.Off) }
        // The account's come from the net: without it they aren't gone.
        val missing = all.filter { old -> old.from == ChatLink.From.Account && links.none { it.name == old.name } }
        val unread = missing.isNotEmpty() && links.none { it.from == ChatLink.From.Account && it.isOn }
        if (unread && (tries > 0 || absent())) links = links + missing.map { it.copy(state = if (tries > 0) ChatLink.State.Connecting else ChatLink.State.Failed) }
        // It's connected, and then didn't say in time what it can do.
        val bare = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }.filter { it.optString("status") == "connected" && (it.optJSONArray("tools")?.length() ?: 0) == 0 }.mapTo(HashSet()) { it.optString("name") }
        // A slow net is the usual reason: once more, before the user has to.
        for (link in links) {
            if (!link.isOn || link.state != ChatLink.State.Failed && link.name !in bare || missing.any { it.name == link.name } || !again.add(link.name)) continue
            links = links.map { if (it.name == link.name) it.copy(state = ChatLink.State.Connecting) else it }
            connecting += link.name
            ask("mcp_reconnect", "serverName" to link.name) { connecting -= link.name }
        }
        // What the user agreed to may be on its way yet.
        val hopes = tries > TRIES - HOPES
        links = links.map { if (it.name in connecting && it.state != ChatLink.State.On || it.name == hoped && hopes && it.state == ChatLink.State.Login) it.copy(state = ChatLink.State.Connecting) else it }
        // One that worked is taken to work until it's known not to: the page isn't all in motion each time it's opened.
        show(links.map { link -> if (link.state == ChatLink.State.Connecting && all.any { it.name == link.name && it.state == ChatLink.State.On }) link.copy(state = ChatLink.State.On) else link })
        if (tries > 0 && links.any { it.state == ChatLink.State.Connecting }) {
            main.postDelayed({ look(p, tries - 1, run) }, LOOK_MS)
        } else {
            looking = false
            if (links.any { it.state == ChatLink.State.Connecting }) show(links.map { if (it.state == ChatLink.State.Connecting) it.copy(state = ChatLink.State.Failed) else it })
        }
    }

    private val connecting = HashSet<String>()

    /** The user has just signed in to it. */
    private var hoped: String? = null

    /** In the terminal it's turned off for one folder, and then it's told of. */
    private val folderOff = HashSet<String>()

    fun reconnect(link: ChatLink) {
        val p = process ?: return lookAgain()
        put(link.name, ChatLink.State.Connecting)
        connecting += link.name
        ask("mcp_reconnect", "serverName" to link.name) { connecting -= link.name }
        look(p)
    }

    /** For all chats with Claude, also in the terminal. [then]: whether it's done. */
    fun turn(
        link: ChatLink,
        on: Boolean,
        then: (Boolean) -> Unit,
    ) {
        val before = link.state
        put(link.name, if (on) ChatLink.State.Connecting else ChatLink.State.Off)
        thread(name = "chat-links-turn", isDaemon = true) {
            val done = held.refuse(link.name, !on)
            main.post {
                if (!done) {
                    put(link.name, before)
                    return@post then(false)
                }
                val p = process
                if (on && p != null && link.name in folderOff) {
                    ask("mcp_toggle", "serverName" to link.name, "enabled" to true) { look(p) }
                } else if (on && shown > 0) {
                    // It's read when Claude Code begins.
                    lookAgain()
                }
                changed()
                then(true)
            }
        }
    }

    /** Where to sign in to it, or null. */
    fun login(
        link: ChatLink,
        then: (String?) -> Unit,
    ) {
        if (process == null) return then(null)
        ask("mcp_authenticate", "serverName" to link.name) {
            val url = it?.optString("authUrl")?.ifEmpty { null }
            if (url != null) gone = link.name
            then(url)
        }
    }

    /** The user goes to the account's page of them. */
    fun goToAccount() {
        gone = ""
    }

    /** The user is at the page again. */
    fun back() {
        val name = gone ?: return
        gone = null
        val p = process ?: return lookAgain()
        hoped = name
        looking = true
        if (name.isNotEmpty()) put(name, ChatLink.State.Connecting)
        ask("reload_connectors") {
            if (name.isNotEmpty()) {
                connecting += name
                ask("mcp_reconnect", "serverName" to name) { connecting -= name }
            }
            changed()
            look(p)
        }
    }

    /** [then]: what's wrong, or null. */
    fun add(
        url: String,
        key: String,
        then: (String?) -> Unit,
    ) {
        val address = ChatLink.addressOf(url) ?: return then(url)
        val name = ChatLink.nameFor(address, all.map { it.name })
        val server = JSONObject().put("type", if (address.substringBefore('?').trimEnd('/').endsWith("/sse")) "sse" else "http").put("url", address)
        if (key.isNotBlank()) server.put("headers", JSONObject().put("Authorization", key.trim().let { if (' ' in it) it else "Bearer $it" }))
        run("claude mcp add-json --scope user ${shellQuote(name)} ${shellQuote(server.toString())}", then)
    }

    fun remove(
        link: ChatLink,
        then: (String?) -> Unit,
    ) = run("claude mcp logout ${shellQuote(link.name)} >/dev/null 2>&1; claude mcp remove --scope user ${shellQuote(link.name)}") { wrong ->
        if (wrong == null) {
            show(all.filter { it.name != link.name })
            thread(name = "chat-links-turn", isDaemon = true) { if (link.name in held.refused()) held.refuse(link.name, false) }
        }
        then(wrong)
    }

    private fun run(
        command: String,
        then: (String?) -> Unit,
    ) {
        thread(name = "chat-links-run", isDaemon = true) {
            val wrong =
                runCatching {
                    val p = proot.process("cd; $command").redirectErrorStream(true).start()
                    p.outputStream.close()
                    val said = p.inputStream.bufferedReader().readText().trim()
                    if (p.waitFor() == 0) null else said.lineSequence().lastOrNull { it.isNotBlank() } ?: "?"
                }.getOrElse { it.message ?: "?" }
            main.post {
                if (wrong == null) {
                    if (shown > 0) lookAgain()
                    changed()
                }
                then(wrong)
            }
        }
    }

    /** A chat's Claude said how they are. */
    internal fun heard(servers: JSONArray?) {
        if (servers == null || process != null || all.isEmpty()) return
        val now = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }.associate { it.optString("name") to ChatLink.stateOf(it.optString("status")) }
        show(all.map { link -> now[link.name]?.takeIf { it == ChatLink.State.On || it == ChatLink.State.Login }?.let { link.copy(state = it) } ?: link })
    }

    internal companion object {
        private const val TAG = "chat-links"
        private const val KEPT = "links"
        private const val LOOK_MS = 1000L
        private const val TRIES = 40
        private const val END_S = 5L
        private const val HOPES = 6

        /** Where the account's ones are added and managed. */
        const val ACCOUNT_PAGE = "https://claude.ai/customize/connectors"
        private const val COMMAND = "export MCP_TIMEOUT=\${MCP_TIMEOUT:-15000}; cd; exec claude -p --input-format stream-json --output-format stream-json --verbose --no-session-persistence"
    }
}
