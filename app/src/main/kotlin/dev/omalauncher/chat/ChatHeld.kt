package dev.omalauncher.chat

import android.util.Log
import androidx.annotation.WorkerThread
import dev.omalauncher.linux.Proot
import dev.omalauncher.upgrade.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Fork: what Claude Code keeps for all chats, for the settings' screen. */
@WorkerThread
internal class ChatHeld(
    private val proot: Proot,
    private val undo: File,
) {
    /** Bytes. */
    class Room(
        val chats: Long,
        val undo: Long,
        val files: Long,
    )

    private val settings get() = proot.guestFile("$CLAUDE/settings.json")

    /** Claude Code itself erases chats nobody went on with for as many days. */
    fun days(): Int = runCatching { JSONObject(settings!!.readText()).optInt(DAYS, USUAL_DAYS) }.getOrDefault(USUAL_DAYS)

    /** Whether it's written; the rest of the file stays as it is, and one that can't be read isn't touched. */
    fun days(days: Int): Boolean = set { put(DAYS, days) }

    /** How many tokens of a chat Claude Code compacts it at; null when it's left to choose. One said in a terminal is for a model alone, and goes first. */
    fun window(): Int? =
        runCatching {
            val all = JSONObject(settings!!.readText())
            val models = all.optJSONObject(MODELS)
            val own = models?.keys()?.asSequence()?.mapNotNull { models.optJSONObject(it)?.optInt(WINDOW, 0)?.takeIf { n -> n > 0 } }?.firstOrNull()
            own ?: all.optInt(WINDOW, 0).takeIf { it > 0 }
        }.getOrNull()

    /** For all models: what was said for one alone goes. */
    fun window(tokens: Int?): Boolean =
        set {
            val models = optJSONObject(MODELS)
            for (name in models?.keys()?.asSequence()?.toList().orEmpty()) {
                val model = models!!.optJSONObject(name)?.takeIf { it.has(WINDOW) } ?: continue
                model.remove(WINDOW)
                if (model.length() == 0) models.remove(name)
            }
            if (models?.length() == 0) remove(MODELS)
            if (tokens == null) remove(WINDOW) else put(WINDOW, tokens)
        }

    private fun set(change: JSONObject.() -> Unit): Boolean =
        synchronized(lock) {
            runCatching {
                val file = settings!!.canonicalFile
                val all = if (file.exists()) JSONObject(file.readText()) else JSONObject()
                // Android's own writer escapes each slash.
                writeAtomically(file, (all.apply(change).toString(2).replace("\\/", "/") + "\n").toByteArray())
            }.onFailure { Log.w("chat-held", "can't change Claude Code's settings", it) }.isSuccess
        }

    private val lock = Any()

    /** The services (MCP) Claude Code isn't to connect to, by name; a rule by address is the user's own matter. */
    fun refused(): Set<String> = runCatching { named(JSONObject(settings!!.readText())).map { it.second }.toSet() }.getOrDefault(emptySet())

    fun refuse(
        name: String,
        refuse: Boolean,
    ): Boolean =
        set {
            val rules = optJSONArray(REFUSED) ?: JSONArray()
            for ((at, _) in named(this).filter { it.second == name }.reversed()) rules.remove(at)
            if (refuse) rules.put(JSONObject().put("serverName", name))
            if (rules.length() == 0) remove(REFUSED) else put(REFUSED, rules)
        }

    private fun named(all: JSONObject): List<Pair<Int, String>> {
        val rules = all.optJSONArray(REFUSED) ?: return emptyList()
        return (0 until rules.length()).mapNotNull { at -> rules.optJSONObject(at)?.optString("serverName")?.ifEmpty { null }?.let { at to it } }
    }

    /** Who is logged in. */
    fun account(): String? = ofAccount("emailAddress")

    /** What the user calls themselves there, the first word of it: to greet them by. */
    fun firstName(): String? = ofAccount("displayName")?.trim()?.split(' ')?.first()?.ifEmpty { null }

    private fun ofAccount(what: String): String? =
        runCatching { JSONObject(proot.guestFile("${Proot.GUEST_HOME}/.claude.json")!!.readText()).optJSONObject("oauthAccount")?.optString(what) }.getOrNull()?.ifEmpty { null }

    /** The user's words to Claude for all chats: there to be written, if there are none yet. */
    fun rules(): String {
        runCatching {
            proot.guestFile(RULES)!!.let {
                it.parentFile?.mkdirs()
                it.createNewFile()
            }
        }
        return RULES
    }

    fun room() = Room(sizeOf(proot.guestFile("$CLAUDE/projects")), sizeOf(undo), sizeOf(proot.guestFile("${Proot.GUEST_DOWNLOADS}/chat")))

    private fun sizeOf(dir: File?) = dir?.walkTopDown()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

    companion object {
        private const val CLAUDE = "${Proot.GUEST_HOME}/.claude"
        private const val RULES = "$CLAUDE/CLAUDE.md"
        private const val DAYS = "cleanupPeriodDays"
        private const val REFUSED = "deniedMcpServers"
        private const val MODELS = "modelSettings"
        private const val WINDOW = "autoCompactWindow"
        const val USUAL_DAYS = 30

        /** It compacts some 33,000 tokens before that. Sooner than this costs more than it saves: each time is a whole chat to be read and told. */
        const val SOONER = 250_000

        /** So much before the end it compacts: what's told of it all has to fit, too. */
        const val SPARE = 33_000

        /** What one chat can be given. */
        val WINDOWS = listOf(200_000, 400_000, 1_000_000)

        /** A model that has room for less has it all. */
        const val LATER = 1_000_000

        /** As long as it's of any use to ask for. */
        const val ALWAYS_DAYS = 3650
    }
}
