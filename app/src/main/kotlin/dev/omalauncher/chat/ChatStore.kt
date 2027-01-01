package dev.omalauncher.chat

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.linux.run
import dev.omalauncher.upgrade.writeAtomically
import dev.omalauncher.system.registerNotExported
import android.content.IntentFilter
import android.content.Intent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.system.Os
import android.system.OsConstants
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.edit
import dev.omalauncher.R
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.statFields
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.voice.isImage
import dev.omalauncher.voice.json
import dev.omalauncher.voice.objects
import java.lang.ref.Reference
import kotlin.concurrent.thread
import kotlin.reflect.KProperty
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Immutable
data class SavedChat(
    val id: String,
    val title: String,
    val cwd: String,
    val at: Long,
    val file: File,
    /** What Claude said last, or the user before it did. */
    val last: String,
)

@Immutable
data class ChatModel(
    val id: String,
    val name: String,
    val about: String,
    val efforts: List<String>,
) {
    /** Free: whether those it belongs to may keep what's said and teach it with that; null for what's paid, or not known. */
    val learns get() = if (about.endsWith("free, learns")) true else if (about.endsWith("free, keeps nothing")) false else null
}

/** [send]: goes at once, rather than into the field. */
@Immutable
data class ChatReady(
    val text: String,
    val send: Boolean,
)

/** Which of Claude's thoughts are shown: none, the one it has now, or all. */
enum class ChatThoughts { Never, Live, Always }

/** [changed]: files not committed; [ahead]: commits not pushed. */
@Immutable
data class ChatGit(
    val branch: String,
    val changed: Int,
    val ahead: Int,
)

@Immutable
data class ChatCommand(
    val name: String,
    val about: String,
)

/** Fork: the chats Claude Code saved, from any of its windows, and the ones open here. */
@MainThread
class ChatStore(
    private val context: Context,
    private val proot: Proot,
) {
    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    init {
        ChatTimes.file = File(proot.rootfs, "root/.local/state/claude-chats/times")
    }

    private val files = Executors.newSingleThreadExecutor { Thread(it, "chat-list").apply { isDaemon = true } }

    var saved by mutableStateOf<List<SavedChat>>(emptyList())
        private set

    var listed by mutableStateOf(false)
        private set

    val open = mutableStateListOf<ChatSession>()

    var current by mutableStateOf<ChatSession?>(null)

    /** The home screen's chat widget has the same ones, from the same file. */
    var pins by mutableStateOf(prefs.getStringSet(PINS, null)?.toSet().orEmpty())
        private set

    /** Fork: how the list is laid out (ChatListView). */
    val view = ChatListView(prefs)

    private val pinsFile get() = File(proot.rootfs, "root/.local/state/claude-chats/pins")

    /** Pins chosen here and not in the file yet. */
    private var pinning = 0

    internal class Options(
        val mode: ChatMode,
        val model: String?,
        val effort: String?,
        val who: ChatWho = ChatWho.Claude,
    )

    /** A choice of the user's for all chats. */
    private inner class Kept<T>(
        first: T,
        private val changed: () -> Unit = {},
        private val save: SharedPreferences.Editor.(T) -> Unit,
    ) {
        private var now by mutableStateOf(first)

        operator fun getValue(
            store: ChatStore,
            property: KProperty<*>,
        ) = now

        operator fun setValue(
            store: ChatStore,
            property: KProperty<*>,
            value: T,
        ) {
            now = value
            prefs.edit { save(value) }
            changed()
        }
    }

    /** A command's long lines go on in the next one, rather than sideways. */
    var wraps by Kept(prefs.getBoolean(WRAPS, false)) { putBoolean(WRAPS, it) }

    /** Seconds of silence that end what's dictated. */
    var pause by Kept(prefs.getInt(PAUSE, 5)) { putInt(PAUSE, it) }

    /** A chat that broke off for want of a connection goes on once there is one. */
    var goesOnByNet by Kept(prefs.getBoolean(BY_NET, true)) { putBoolean(BY_NET, it) }

    /** Otherwise a notification comes only when Claude waits for the user, or broke off. */
    var tellsAnswers by Kept(prefs.getBoolean(ANSWERS, true)) { putBoolean(ANSWERS, it) }

    /** What a new chat begins with; null is what was chosen last, and an empty model Claude Code's own choice. */
    var newMode by Kept<ChatMode?>(ChatMode.entries.firstOrNull { it.flag == prefs.getString(NEW_MODE, null) }, ::renew) { putString(NEW_MODE, it?.flag) }
    var newModel by Kept<String?>(prefs.getString(NEW_MODEL, null), ::renew) { putString(NEW_MODEL, it) }
    var newEffort by Kept<String?>(prefs.getString(NEW_EFFORT, null), ::renew) { putString(NEW_EFFORT, it) }
    var newFolder by Kept<String?>(prefs.getString(NEW_FOLDER, null), ::renew) { putString(NEW_FOLDER, it) }

    /** One that's opened and not begun is still new. */
    private fun renew() = open.filter { it.unused && it.topic == null }.forEach { it.beginAs(optionsOf(null, it.who), home()) }

    internal val claudeHas = ChatHeld(proot, File(context.noBackupFilesDir, "chat-undo"))

    /** [who] begins a new one. */
    internal fun optionsOf(
        id: String?,
        who: ChatWho = ChatWho.Claude,
    ): Options {
        if (id == null && who != ChatWho.Claude) return options(prefs.getString(OPTIONS_WITH + who.name, null).orEmpty(), who).let { Options(newMode?.takeIf { mode -> mode in who.modes } ?: it.mode, it.model, it.effort, who) }
        val last = lastOptions(id)
        if (id != null) return last
        val model = newModel
        return Options(newMode ?: last.mode, if (model == null) last.model else model.ifEmpty { null }, if (model == null) last.effort else newEffort)
    }

    private fun lastOptions(id: String?): Options {
        val kept = (id?.let { prefs.getString(OPTIONS + it, null) } ?: prefs.getString(OPTIONS, null) ?: listOf("mode", "model", "effort").joinToString("|") { prefs.getString(it, null).orEmpty() })
        return options(kept, whoIn(kept))
    }

    private fun whoIn(kept: String?) = ChatWho.named(kept?.split('|')?.getOrNull(3))

    private fun options(
        kept: String,
        who: ChatWho,
    ): Options {
        val (mode, model, effort) = kept.split('|') + listOf("", "", "")
        return Options(ChatMode.entries.firstOrNull { it.flag == mode && it in who.modes } ?: ChatMode.Ask, model.ifEmpty { null }, effort.ifEmpty { null }, who)
    }

    /** Who answers in the chat [id]. */
    fun whoOf(id: String?): ChatWho = if (id == null) ChatWho.Claude else open.firstOrNull { it.id == id }?.who ?: whoIn(prefs.getString(OPTIONS + id, null))

    /** Those that can answer, as far as it's known. */
    var there by mutableStateOf(listOf(ChatWho.Claude))
        private set

    val hasClaude get() = ChatWho.Claude in there

    /** Whether Claude Code has an account or a key: without one it's there and can't answer. */
    var signed by mutableStateOf(true)
        private set

    private fun isSigned(): Boolean {
        fun says(
            file: String,
            vararg words: String,
        ) = runCatching { File(proot.home, file).readText().let { text -> words.any { it in text } } }.getOrDefault(false)
        return File(proot.home, ".claude/.credentials.json").exists() || says(".claude.json", "\"oauthAccount\"", "\"primaryApiKey\"") || says(".claude/settings.json", "ANTHROPIC_", "apiKeyHelper", "CLAUDE_CODE_USE_")
    }

    /** Who can go on with what [who] was at. */
    fun othersThan(who: ChatWho) = there - who

    internal fun isThere(who: ChatWho) = who.isThere(proot)

    @WorkerThread
    private fun lookForAgents() {
        val now = ChatWho.entries.filter(::isThere)
        val has = ChatWho.Claude !in now || isSigned()
        if (now != there || has != signed) {
            main.post {
                there = now
                signed = has
            }
        }
    }

    /** A chat that hasn't begun waits for nobody who isn't there. */
    fun withWhoIsThere(session: ChatSession) {
        if (session.who !in there) there.firstOrNull()?.let(session::chooseWho)
    }

    private val askedAt = HashMap<ChatWho, Long>()

    private var claudeAskedAt = 0L

    /**
     * Fork: which Claude Code is installed. A chat keeps its own running between messages, so after an update it would go on with
     * the old one and its models (Opus 5.6 came so, 22.12.2026): those that run here begin anew, with the next message or now.
     */
    fun askClaude() {
        if (ChatWho.Claude !in there || System.currentTimeMillis() - claudeAskedAt < CLAUDE_ASK_MS) return
        claudeAskedAt = System.currentTimeMillis()
        thread(name = "chat-claude-version", isDaemon = true) {
            val said =
                runCatching {
                    val p = proot.process("claude --version 2>/dev/null").redirectErrorStream(false).start()
                    p.inputStream.bufferedReader().readText().also { p.waitFor() }
                }.getOrNull()?.trim()?.substringBefore(' ')?.takeIf { it.firstOrNull()?.isDigit() == true } ?: return@thread
            main.post {
                val was = prefs.getString(CLAUDE_VERSION, null)
                if (was == said) return@post
                prefs.edit { putString(CLAUDE_VERSION, said) }
                if (was == null) return@post
                Log.i(TAG, "Claude Code $was -> $said: its chats begin anew")
                open.toList().filter { it.device == null }.forEach { it.beginAnew() }
            }
        }
    }

    /** Its models and limits, for a chat that hasn't begun: a running one says them itself, and Claude's are known from the last. */
    fun ask(who: ChatWho) {
        if (who == ChatWho.Claude) askClaude()
        val command = who.about ?: return
        if (who !in there || System.currentTimeMillis() - (askedAt[who] ?: 0) < ASK_MS) return
        askedAt[who] = System.currentTimeMillis()
        thread(name = "chat-about", isDaemon = true) {
            runCatching {
                val p = proot.process(command).redirectErrorStream(false).start()
                val said = p.inputStream.bufferedReader().readText()
                p.waitFor()
                JSONObject(said)
            }.onSuccess {
                main.post {
                    learned(it, who)
                    it.optJSONObject("rate_limits")?.let { limits -> limited(limits, who) }
                }
            }.onFailure { Log.w(TAG, "can't ask ${who.title}", it) }
        }
    }

    /** Fork: the files as they were before each message. */
    val undo =
        ChatUndo(
            {
                (listOf(Proot.GUEST_HOME, "/usr/local/bin", "/etc", "/sdcard/Download", "/sdcard/Documents", "/sdcard/Pictures") + listOf("omalauncher/widgets", "omalauncher/style", "omalauncher/home", "omarchy/themes").map { "${Proot.GUEST_HOME}/.config/$it" })
                    .map { it to proot.hostFile(it) }
            },
            File(context.noBackupFilesDir, "chat-undo"),
        )

    /** Fork: the services Claude can reach. */
    val links by lazy { ChatLinks(proot, prefs, claudeHas, { net.absent }) { open.toList().forEach { it.beginAnew() } } }

    /** Fork: the user's other computers, where a chat may run (chat-devices.toml). */
    val devices by lazy { ChatDevices(context, proot) { refresh() } }

    /** Fork: chats that go on with the connection. */
    internal val net by lazy { ChatNet(context, this) }

    /** [wait] is over: there's a connection. */
    internal fun goOnWith(wait: ChatNet.Wait) {
        open.firstOrNull { it.netKey == wait.key }?.let { return it.goOnByNet(wait) }
        files.execute {
            val saved = transcript(wait.key)?.let(::describe)
            val elsewhere = heldElsewhere(wait.key) == "busy"
            main.post {
                // It went on in another window, or is gone.
                if (saved == null || wait.words.isEmpty() && (saved.at > wait.began || elsewhere)) return@post net.drop(wait.key)
                val session =
                    open.firstOrNull { it.id == saved.id } ?: ChatSession(context, proot, saved.id, saved.title, saved.cwd, this).also {
                        it.load(saved.file)
                        restoreDraft(it)
                        open += it
                    }
                session.goOnByNet(wait)
            }
        }
    }

    /** A new chat whose first words wait for a connection since before the launcher began. */
    internal fun openHeld(wait: ChatNet.Wait) {
        if (open.none { it.netKey == wait.key }) open += ChatSession(context, proot, null, "", wait.cwd, this).also { it.holdAgain(wait) }
    }

    val schedule by lazy { ChatSchedule(context, proot, this) }

    /** Fork: what's to be done over all chats, for the screen of tasks. */
    internal val tasks by lazy { ChatTasks(context, this) }

    /** Begins a chat by itself, for [plan]; the last one of it goes on if it's all one chat. */
    internal fun begin(
        plan: ChatPlan,
        last: String?,
        message: String = plan.message,
        run: ChatSchedule.RunOf? = null,
    ) {
        files.execute {
            val file = last?.takeIf { plan.sameChat || plan.chat != null }?.let { id -> transcripts().filter { it.name == "$id.jsonl" }.maxByOrNull { it.lastModified() } }
            val theirs = if (plan.chat != null) file?.let(::describe) else null
            main.post {
                val id = if (file != null) last else null
                if (id != null) open.firstOrNull { it.id == id }?.let { return@post it.sendWords(message, run) }
                val session = ChatSession(context, proot, id, theirs?.title ?: plan.chatTitle(), theirs?.cwd ?: plan.folder, this, plan)
                if (file != null) {
                    restoreDraft(session)
                    session.load(file)
                }
                open += session
                session.sendWords(message, run)
            }
        }
    }

    /** A new chat that begins with [text]; what's written in another new one stays there. */
    fun beginWith(
        text: String,
        folder: String?,
        who: ChatWho = ChatWho.Claude,
    ) = beginOn(ChatTopic(folder = folder), who, text)

    /** A new chat for [topic]: with [text] or its own words it begins at once, without any the user is to write them. */
    fun beginOn(
        topic: ChatTopic,
        who: ChatWho = ChatWho.Claude,
        text: String? = topic.words?.let { context.getString(it, topic.name) },
    ) {
        val at = topic.folder?.takeIf { proot.guestFile(it)?.isDirectory == true } ?: home()
        val session = ChatSession(context, proot, null, "", at, this, topic = topic)
        val usual = optionsOf(null, who)
        session.beginAs(if (topic.readOnly) Options(ChatMode.Plan, usual.model, usual.effort, who) else usual, at)
        open += session
        show(session)
        if (text != null) {
            session.sendWords(withFiles(text, topic.files))
        } else {
            session.files += topic.files
            session.toWrite = true
        }
    }

    /** Says [text] in the chat [id] without showing it. [hush]: its answer is read elsewhere and needs no notification. */
    fun sayIn(
        id: String,
        text: String,
        hush: Boolean,
        /** Rather than [text], unless it has gone on since. */
        goOn: Boolean = false,
    ) {
        files.execute {
            val saved = transcripts().filter { it.name == "$id.jsonl" }.maxByOrNull { it.lastModified() }?.let(::describe)
            main.post {
                val session =
                    open.firstOrNull { it.id == id }
                        ?: saved?.let { ChatSession(context, proot, it.id, it.title, it.cwd, this).apply { load(it.file) } }?.also {
                            restoreDraft(it)
                            open += it
                        }
                        ?: return@post
                if (goOn) {
                    if (!session.busy) session.goOn()
                    return@post
                }
                // What the user asked before this is still told of.
                if (!session.busy) session.hush = hush
                session.sendWords(text)
            }
        }
    }

    internal fun keepOptions(session: ChatSession) {
        val options = listOf(session.mode.flag, session.model.orEmpty(), session.effort.orEmpty(), session.who.name).joinToString("|")
        prefs.edit {
            // A task's own aren't what the user chose last.
            if (session.plan == null && session.topic?.readOnly != true) putString(if (session.who == ChatWho.Claude) OPTIONS else OPTIONS_WITH + session.who.name, options)
            session.id?.let { putString(OPTIONS + it, options) }
            session.id?.let { id -> session.window?.let { putInt(WINDOW + id, it) } ?: remove(WINDOW + id) }
            session.about?.let { about -> session.id?.let { putString(ABOUT + it, about) } }
        }
    }

    /** Fork: where the chat [id] is compacted, if the user chose it for it alone. */
    internal fun windowOf(id: String?): Int? = id?.let { prefs.getInt(WINDOW + it, 0) }?.takeIf { it > 0 }

    internal fun aboutOf(id: String) = prefs.getString(ABOUT + id, null)

    fun modelName(
        model: String?,
        who: ChatWho = ChatWho.Claude,
    ) = modelOf(model, who)?.let { if (model == null) it.about.substringBefore(" · ") else it.name } ?: model ?: who.title

    /** A folder, too. */
    @WorkerThread
    fun place(guestPath: String): File? = proot.guestFile(guestPath)

    /** Fork: beside what's shared, so that these can be, too. */
    internal val seen = ChatSeen(File(context.cacheDir, "share/seen"))

    @WorkerThread
    fun file(guestPath: String): File? = (if (guestPath.startsWith(ChatSeen.SEEN)) seen.file(guestPath) else proot.guestFile(guestPath))?.takeIf { it.isFile } ?: devices.fetch(guestPath)

    private var savedThoughts by mutableStateOf(
        prefs.getString(SHOW_THOUGHTS, null)?.let { kept -> ChatThoughts.entries.firstOrNull { it.name == kept } } ?: if (prefs.getBoolean(THOUGHTS, false)) ChatThoughts.Always else ChatThoughts.Live,
    )

    var thoughts: ChatThoughts
        get() = savedThoughts
        set(value) {
            savedThoughts = value
            prefs.edit { putString(SHOW_THOUGHTS, value.name) }
        }

    /** Claude Code says these when it starts; kept, so they're there before it does. */
    var models by mutableStateOf(prefs.getString(MODELS, null)?.let(::parseModels).orEmpty())
        private set

    var commands by mutableStateOf(prefs.getString(COMMANDS, null)?.let(::parseCommands).orEmpty())
        private set

    private val modelsOfOthers = mutableStateMapOf<ChatWho, List<ChatModel>>().apply { for (who in OTHERS_THAN_CLAUDE) put(who, prefs.getString(of(who) + MODELS, null)?.let(::parseModels).orEmpty()) }

    fun modelsOf(who: ChatWho) = if (who == ChatWho.Claude) models else modelsOfOthers[who].orEmpty()

    /** Null is its own choice. */
    fun modelOf(
        model: String?,
        who: ChatWho,
    ) = modelsOf(who).firstOrNull { it.id == (model ?: "default") }

    private fun of(who: ChatWho) = if (who == ChatWho.Claude) "" else who.name.lowercase() + ":"

    /** As last said; one that has begun anew since says nothing. */
    var limits by mutableStateOf(keptLimits(LIMITS))
        private set

    private val limitsOfOthers = mutableStateMapOf<ChatWho, List<ChatLimit>>().apply { for (who in OTHERS_THAN_CLAUDE) put(who, keptLimits(of(who) + LIMITS)) }

    private fun keptLimits(key: String) = prefs.getString(key, null)?.let(::parseLimits).orEmpty().filter { it.resetsAt > System.currentTimeMillis() }

    /** Each has a plan of its own. */
    fun limitsOf(who: ChatWho) = if (who == ChatWho.Claude) limits else limitsOfOthers[who].orEmpty()

    /** Chats with an answer the user hasn't seen. */
    var unread by mutableStateOf(prefs.getStringSet(UNREAD, null)?.toSet().orEmpty())
        internal set

    /** By hand, too: one to come back to, or one that needs no look. */
    fun mark(
        id: String,
        seen: Boolean,
    ) {
        if (seen) hush(id)
        read(id, seen)
    }

    private fun read(
        id: String,
        read: Boolean,
    ) {
        if ((id in unread) != read) return
        unread = if (read) unread - id else unread + id
        prefs.edit { putStringSet(UNREAD, unread) }
    }

    /** Ids of chats other windows are at work in. */
    var elsewhere by mutableStateOf<Set<String>>(emptySet())
        internal set

    internal fun learned(
        init: JSONObject,
        who: ChatWho,
    ) {
        if (who != ChatWho.Claude) {
            // None are known to one that couldn't begin.
            val said = init.optJSONArray("models")?.takeIf { it.length() > 0 }?.toString() ?: return
            modelsOfOthers[who] = parseModels(said)
            return prefs.edit { putString(of(who) + MODELS, said) }
        }
        init.optJSONArray("models")?.toString()?.let {
            models = parseModels(it)
            prefs.edit { putString(MODELS, it) }
        }
        init.optJSONArray("commands")?.toString()?.let {
            commands = parseCommands(it)
            prefs.edit { putString(COMMANDS, it) }
        }
    }

    private fun parseModels(json: String) =
        runCatching {
            JSONArray(json).objects().map { m ->
                val levels = m.optJSONArray("supportedEffortLevels")
                ChatModel(m.optString("value"), m.optString("displayName"), m.optString("description"), (0 until (levels?.length() ?: 0)).map { levels!!.optString(it) })
            }
        }.getOrElse { emptyList() }

    private fun parseCommands(json: String) =
        runCatching {
            JSONArray(json).objects().map { ChatCommand(it.optString("name"), it.optString("description")) }.filterNot { it.name.startsWith("_") || it.name in OTHERS || it.about.startsWith("(removed)") || it.about.startsWith("Renamed to") }
        }.getOrElse { emptyList() }

    val reader = ChatReader(context)

    /** Claude Code compacts chats at another size from now on; how full each is comes out otherwise, and is known once it's asked. */
    internal fun windowChanged() {
        prefs.edit { for (key in prefs.all.keys) if (key.startsWith(ROOM)) remove(key) }
        open.toList().forEach { it.beginAnew() }
    }

    /** Fork: what Claude made in all the chats here. */
    val created by lazy { ChatCreated(projects, File(context.noBackupFilesDir, "chat-created"), ::place) }

    private val spending by lazy { ChatSpent(projects, File(context.noBackupFilesDir, "chat-spent")) }

    /** A chat's part of all, in a hundred; without one it's the rest of them. */
    @Immutable
    data class Spender(
        val chat: SavedChat?,
        val percent: Int,
    )

    /** What took most of the plan since each of [times]. */
    @WorkerThread
    internal fun spenders(vararg times: Long): List<List<Spender>> {
        val files by lazy { transcripts().groupBy { it.name.removeSuffix(".jsonl") } }
        return spending.since(*times).map { costs ->
            val all = costs.sumOf { it.second }
            if (all <= 0) return@map emptyList()
            val top =
                costs.take(SPENDERS).mapNotNull { (id, cost) ->
                    val percent = (cost * 100 / all).roundToInt()
                    if (percent < 1) null else files[id]?.maxByOrNull { it.lastModified() }?.let(::describe)?.let { Spender(it, percent) }
                }
            val rest = 100 - top.sumOf { it.percent }
            if (rest > 0) top + Spender(null, rest) else top
        }
    }

    /** Chats that aren't to be told any more that another thing is better begun in a new one. */
    internal var stayed by mutableStateOf(prefs.getStringSet(STAYED, null)?.toSet().orEmpty())
        private set

    internal fun stay(session: ChatSession) {
        stayed += session.id ?: return
        prefs.edit { putStringSet(STAYED, stayed) }
    }

    /** What's written in [old] is another thing: it goes to a new chat, to be sent there. */
    internal fun writeAnew(old: ChatSession) {
        val words = old.draft.text.toString()
        val files = old.files.toList()
        old.rewrite("")
        old.files.clear()
        val new = openNew(old.who).also { it.cwd = old.cwd }
        new.draft.edit {
            // A new chat may have been begun and left.
            append(if (length == 0) words else "\n\n" + words)
            placeCursorAtEnd()
        }
        new.files += files.filter { it !in new.files }
        keepDrafts()
    }

    /** How many tokens a model has room for, as Claude Code last said; that of another is the best guess for one not asked yet. */
    fun roomOf(model: String?): Int = prefs.getInt(ROOM + model?.substringBefore('['), 0).takeIf { it > 0 } ?: prefs.getInt(ROOM, 0)

    internal fun learnRoom(
        model: String,
        room: Int,
        who: ChatWho,
    ) {
        if (room <= 0) return
        prefs.edit {
            putInt(ROOM + model.substringBefore('['), room)
            // The best guess for another of Claude's.
            if (who == ChatWho.Claude) putInt(ROOM, room)
        }
    }

    internal fun limited(
        o: JSONObject,
        who: ChatWho,
    ) {
        if (who == ChatWho.Claude) limits = parseLimits(o.toString()) else limitsOfOthers[who] = parseLimits(o.toString())
        prefs.edit { putString(of(who) + LIMITS, o.toString()) }
    }

    private fun parseLimits(json: String): List<ChatLimit> =
        runCatching {
            val o = JSONObject(json)
            listOf("five_hour" to R.string.chat_limit_5h, "seven_day" to R.string.chat_limit_7d).mapNotNull { (key, label) ->
                val l = o.optJSONObject(key) ?: return@mapNotNull null
                ChatLimit(label, l.optInt("utilization"), runCatching { OffsetDateTime.parse(l.optString("resets_at")).toInstant().toEpochMilli() }.getOrDefault(0L))
            }
        }.getOrElse { emptyList() }

    /** Where chats were held, the latest first, for a new one to begin in. */
    val folders get() = (listOf(home(), usualHome(), Proot.GUEST_HOME) + saved.map { it.cwd }.filter { devices.of(it) == null }).distinct()

    fun rename(
        chat: SavedChat,
        title: String,
    ) {
        val name = title.trim().take(120).ifEmpty { return }
        val session = open.firstOrNull { it.id == chat.id }
        saved = saved.map { if (it.id == chat.id) it.copy(title = name) else it }
        if (session?.rename(name) == true) return
        files.execute {
            runCatching { chat.file.appendText(json("type" to "custom-title", "customTitle" to name, "sessionId" to chat.id).toString() + "\n") }
            refresh()
        }
    }

    /**
     * Fork: a chat goes on elsewhere, all of it: to the computer [to] or, when null, from the one it's on to here; in [cwd] of where it
     * goes (chat-device.py move-to/move-from). Not while it works.
     */
    fun move(
        chat: SavedChat,
        to: ChatDevice?,
        cwd: String,
        done: (Boolean) -> Unit,
    ) {
        val device = to ?: devices.of(chat.cwd) ?: return done(false)
        val session = open.firstOrNull { it.id == chat.id }
        if (session != null && (session.busy || session.asks.isNotEmpty())) return done(false)
        val what = if (to != null) proot.guestPath(chat.file) ?: return done(false) else chat.id
        session?.end()
        if (session != null) open -= session
        if (current === session) current = null
        devices.move(device, to != null, what, cwd) { ok ->
            refresh()
            done(ok)
        }
    }

    /** For good, as the user chose: with its agents' records, and all that was kept for it. */
    fun delete(chat: SavedChat) {
        val id = chat.id
        val who = whoOf(id)
        val session = open.firstOrNull { it.id == id }
        session?.end()
        if (session != null) open -= session
        rested.removeAll { it.id == id }
        if (current === session) current = null
        saved = saved.filter { it.id != id }
        moving++
        pin(id, false)
        mark(id, true)
        cut -= id
        drafts = drafts - id
        prefs.edit { for (key in listOf(OPTIONS, WINDOW, SUGGESTED, DRAFT, QUEUED, UNHEARD)) remove(key + id) }
        schedule.dropGoOn(id)
        net.drop(id)
        face.forget(id)
        name.forget(id)
        prefs.edit { remove(ABOUT + id) }
        files.execute {
            closeElsewhere(id)
            runCatching { erase(id) }.onFailure { Log.w(TAG, "can't delete the chat", it) }
            // The others keep one of their own.
            who.delete(id)?.let { command -> thread(name = "chat-delete", isDaemon = true) { runCatching { proot.process(command).start().also { it.inputStream.bufferedReader().readText() }.waitFor() } } }
            main.post { moving-- }
            refresh()
        }
    }

    /** A chat that moved to another folder has a transcript in each. */
    @WorkerThread
    private fun erase(id: String) {
        // It names folders that go with all that's in them.
        if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) return
        for (file in transcripts()) if (file.name == "$id.jsonl") file.delete()
        val own = projects.listFiles().orEmpty().map { File(it, id) } + listOf("file-history", "session-env").map { File(proot.rootfs, "root/.claude/$it/$id") }
        for (folder in own) if (folder.isDirectory && !Files.isSymbolicLink(folder.toPath())) LauncherData.deleteTree(folder)
    }

    /** Chats being deleted: a list read before that's done would show them again. */
    private var moving = 0

    /** A chat's first message written anew is a new chat, in the same folder. */
    internal fun beginAnew(
        old: ChatSession,
        message: String,
        note: (ChatSession) -> Unit,
    ) {
        val session = ChatSession(context, proot, null, "", old.cwd, this)
        open += session
        show(session)
        note(session)
        session.sendWords(message)
    }

    /** [message] in place of [at], in a chat of its own. */
    internal fun branchAnew(
        old: ChatSession,
        at: ChatItem.User,
        message: String,
        note: (ChatSession) -> Unit,
    ) {
        val session = branchOf(old, at)
        note(session)
        session.sendWords(message)
    }

    /** All of [old] in a chat with the other, which [old] stays beside as it is. [on]: it was at work, and that goes on at once. */
    fun goOnWith(
        old: ChatSession,
        who: ChatWho,
        on: Boolean = false,
    ) {
        val session = ChatSession(context, proot, null, old.title, old.cwd, this)
        session.goOnFrom(old, null, who)
        open += session
        show(session)
        ask(who)
        if (on) session.goOn()
    }

    private fun branchOf(
        old: ChatSession,
        at: ChatItem,
    ): ChatSession {
        val name = old.title.removePrefix(context.getString(R.string.chat_branch_of, ""))
        return ChatSession(context, proot, null, context.getString(R.string.chat_branch_of, name), old.cwd, this).also {
            it.goOnFrom(old, at)
            open += it
            show(it)
        }
    }

    @WorkerThread
    internal fun transcript(id: String) = transcripts().filter { it.name == "$id.jsonl" }.maxByOrNull { it.lastModified() }

    /** What was said in the chat [id] up to [last], as a chat of its own, whose id this is. */
    @WorkerThread
    internal fun copyUpTo(
        id: String,
        /** Null for all of it. */
        last: String?,
        title: String,
    ): String {
        val from = transcript(id) ?: error("no transcript")
        val new = UUID.randomUUID().toString()
        val tmp = File(from.parentFile, "$new.tmp")
        var whole = last == null
        try {
            tmp.bufferedWriter().use { to ->
                from.bufferedReader().use { lines ->
                    while (last == null || !whole) {
                        val line = lines.readLine() ?: break
                        // What was said; the rest is Claude Code's notes of that session. Quotes within words are escaped, so these are names.
                        if ("\"parentUuid\":" !in line || "\"isSidechain\":true" in line) continue
                        to.write(line.replace("\"sessionId\":\"$id\"", "\"sessionId\":\"$new\""))
                        to.write("\n")
                        if (last != null) whole = "\"uuid\":\"$last\"" in line
                    }
                }
                to.write(json("type" to "custom-title", "customTitle" to title, "sessionId" to new).toString() + "\n")
            }
            if (!whole) error("the place isn't there")
            if (!tmp.renameTo(File(from.parentFile, "$new.jsonl"))) error("can't write it")
        } finally {
            tmp.delete()
        }
        return new
    }

    /** A new chat from that place in [old], which stays as it is; a message of the user's is in the field, to be changed. */
    fun branch(
        old: ChatSession,
        at: ChatItem,
    ) {
        val words = at as? ChatItem.User
        val session =
            if (words != null && words.after == null) {
                openNew().also { it.cwd = old.cwd }
            } else {
                branchOf(old, at)
            }
        if (words == null) return
        if (session.quote == null && session.draft.text.isEmpty()) session.quote = words.quote
        session.draft.edit {
            // A new chat may have been begun and left.
            replace(0, length, if (length == 0 || words.after != null) words.text else asCharSequence().toString() + "\n\n" + words.text)
            placeCursorAtEnd()
        }
        session.files += words.files.filter { it !in session.files }
    }

    private var savedSuggests by mutableStateOf(prefs.getBoolean(SUGGESTS, true))

    /** Whether Claude says after its answers what the user may want to say next. */
    var suggests: Boolean
        get() = savedSuggests
        set(value) {
            savedSuggests = value
            prefs.edit { putBoolean(SUGGESTS, value) }
        }

    /** Claude Code doesn't write it down. [after]: Claude's message it was for. */
    internal fun keepSuggested(
        id: String,
        words: String?,
        after: String?,
    ) = prefs.edit { if (words == null) remove(SUGGESTED + id) else putString(SUGGESTED + id, after.orEmpty() + "\n" + words) }

    internal fun suggestedIn(
        id: String,
        after: String?,
    ) = prefs.getString(SUGGESTED + id, null)?.takeIf { it.substringBefore('\n') == after }?.substringAfter('\n')

    /** What the user asks for often, a tap away. */
    var ready by mutableStateOf(prefs.getString(READY, null)?.let(::parseReady) .orEmpty())
        private set

    /** [old] becomes [new]; without either it's one more, or one less. */
    fun keepReady(
        old: ChatReady?,
        new: ChatReady?,
        toFront: Boolean = false,
    ) {
        val list = ready.filter { it == old || it.text != new?.text }.toMutableList()
        val at = list.indexOf(old)
        if (at >= 0) list.removeAt(at)
        if (new != null) list.add(if (toFront || at < 0) 0 else at, new)
        ready = list
        prefs.edit { putString(READY, JSONArray(list.map { json("text" to it.text, "send" to it.send) }).toString()) }
    }

    private fun parseReady(json: String) = runCatching { JSONArray(json).objects().map { ChatReady(it.optString("text"), it.optBoolean("send", true)) } }.getOrElse { emptyList() }

    private var savedScale by mutableStateOf(prefs.getFloat(SCALE, 1f).coerceAtMost(1.15f))

    /** Of the chat's text, over Android's own. */
    var textScale: Float
        get() = savedScale
        set(value) {
            savedScale = value
            prefs.edit { putFloat(SCALE, value) }
        }

    /** Chats whose messages have the words looked for, and where. */
    var hits by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var searching by mutableStateOf(false)
        private set

    private val searcher = Executors.newSingleThreadExecutor { Thread(it, "chat-search").apply { isDaemon = true } }

    @Volatile private var looked = ""

    /** What [hits] are for. */
    var sought by mutableStateOf("")
        private set

    /** Whether [hits] are all there is for [words]. */
    fun found(words: String) = words.length < FIND_FROM || sought == words && !searching

    /** What was found for [words] in each file as it was then: coming back to the list, or a letter more, reads only what may have them. */
    private class Sought(
        val words: String,
        val files: ConcurrentHashMap<String, Pair<Long, String?>> = ConcurrentHashMap(),
    )

    private var soughtLast = Sought("")

    /** How many files the last search read. */
    @Volatile internal var readToFind = 0
        private set

    fun search(words: String) {
        looked = words
        sought = words
        searching = words.length >= FIND_FROM
        if (words.length < FIND_FROM) {
            hits = emptyMap()
            soughtLast = Sought("")
            return
        }
        val before = soughtLast
        // Those still right stay: the list doesn't empty and fill again at each letter.
        hits = hits.filterValues { it.contains(words, ignoreCase = true) }
        val now = if (before.words == words) before else Sought(words)
        soughtLast = now
        older(all = true) { look(words, before.takeIf { it.words.isNotEmpty() && words.contains(it.words, ignoreCase = true) }, now) }
    }

    private fun look(
        words: String,
        before: Sought?,
        now: Sought,
    ) {
        if (looked != words) return
        // What's above others in the list is found first, so nothing comes in over it.
        val chats = saved.sortedByDescending { it.id in pins }
        searcher.execute {
            val began = System.currentTimeMillis()
            var read = 0
            for (chat in chats) {
                if (looked != words) return@execute
                val at = chat.file.lastModified()
                val known = before?.files?.get(chat.file.path)?.takeIf { it.first == at }
                val hit =
                    if (known != null && (known.second == null || now === before)) {
                        known.second
                    } else {
                        read++
                        runCatching { find(chat.file, words) }.getOrNull()
                    }
                // Not whole when something else was typed meanwhile.
                if (looked != words) return@execute
                now.files[chat.file.path] = at to hit
                if (hit != null) main.post { if (looked == words) hits = hits + (chat.id to hit) }
            }
            readToFind = read
            ChatTimes.keep("search ${System.currentTimeMillis() - began} ms, $read of ${chats.size} chats, ${chats.sumOf { it.file.length() } shr 20} MB")
            main.post { if (looked == words) searching = false }
        }
    }

    /** The words at [at] with those beside them, from a whole one, as they're read: where it's cut, they're still in sight. */
    internal fun around(
        text: String,
        at: Int,
        length: Int,
    ): String {
        val near = (at - 24).coerceAtLeast(0)
        val from = if (near == 0) 0 else text.indexOfAny(charArrayOf(' ', '\n'), near).let { if (it in 0 until at) it + 1 else near }

        fun plain(part: String) = part.replace("**", "").replace("`", "").replace('\n', ' ')
        // What's looked for stays as it was written.
        return (if (from > 0) "…" else "") + plain(text.substring(from, at)) + text.substring(at, at + length) + plain(text.substring(at + length, (at + length + 90).coerceAtMost(text.length)))
    }

    /** The last place it's in. */
    @WorkerThread
    private fun find(
        file: File,
        words: String,
    ): String? {
        var hit: String? = null
        saidLines(file) { line ->
            if (looked != words) return null
            if (!line.contains(words, ignoreCase = true)) return@saidLines
            val said = ArrayList<ChatItem>()
            runCatching { ChatThread(said).saved(JSONObject(line), "") }
            for (item in said) {
                val text = (item as? ChatItem.User)?.text ?: (item as? ChatItem.Reply)?.text ?: continue
                val at = text.indexOf(words, ignoreCase = true)
                if (at >= 0) hit = around(text, at, words.length)
            }
        }
        return hit
    }

    /** Files in a folder, for naming one after an "@". */
    var paths by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set

    private val pathsAt = HashMap<String, Long>()

    fun findPaths(cwd: String) {
        val now = System.currentTimeMillis()
        if (now - (pathsAt[cwd] ?: 0L) < 30_000) return
        pathsAt[cwd] = now
        files.execute {
            val root = proot.guestFile(cwd) ?: return@execute
            val found =
                root
                    .walkTopDown()
                    .maxDepth(5)
                    .onEnter { it == root || !it.name.startsWith(".") && it.name !in SKIPPED }
                    .filter { it != root && it.isFile && !it.name.startsWith(".") }
                    .take(3000)
                    .map { it.relativeTo(root).path }
                    .sortedBy { it.count { c -> c == '/' } }
                    .toList()
            main.post { paths = paths + (cwd to found) }
        }
    }

    fun git(
        cwd: String,
        then: (ChatGit?) -> Unit,
    ) {
        files.execute {
            val lines = ArrayList<String>()
            val code = runCatching { proot.run("git -C ${shellQuote(cwd)} status --porcelain=v1 -b 2>/dev/null") { lines += it } }.getOrDefault(-1)
            val head = lines.firstOrNull()?.removePrefix("## ")
            val git = if (code == 0 && head != null) ChatGit(head.substringBefore("...").substringBefore(' '), lines.size - 1, Regex("ahead (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0) else null
            main.post { then(git) }
        }
    }

    /** Whether the chat screen is in front. */
    var shown = false
        set(value) {
            field = value
            if (!value) {
                for (session in open) session.remind()
                return keepDrafts()
            }
            undo.prepare()
            net.check()
            refresh()
            current?.let(::seen)
        }

    fun pin(
        id: String,
        on: Boolean,
    ) {
        pins = if (on) pins + id else pins - id
        prefs.edit { putStringSet(PINS, pins) }
        val now = pins
        pinning++
        files.execute {
            runCatching {
                pinsFile.parentFile?.mkdirs()
                writeAtomically(pinsFile, now.joinToString("") { it + "\n" }.toByteArray())
            }
            main.post { pinning-- }
        }
    }

    fun show(session: ChatSession?) {
        keepDrafts()
        current = session
        // A new chat nothing was written in isn't kept.
        val gone = open.filter { it !== session && (it.unused || it.unsent || it.atRest) && it.draft.text.isBlank() && (it.files.isEmpty() || it.untouched) }
        open.removeAll(gone)
        // Fork: gone back to, the last few are there at once.
        for (one in gone) if (one.atRest && !one.unsent) {
            rested.removeAll { it.id == one.id }
            rested.addFirst(one)
        }
        while (rested.size > RESTED) rested.removeLast()
        // Fork: what came meanwhile is marked in it.
        session?.news = session?.id in unread
        session?.let(::seen)
    }

    private fun seen(session: ChatSession) {
        session.follow()
        session.id?.let { read(it, true) }
        session.id?.let(::hush)
    }

    /** Until then a new chat's draft is from before the launcher began, and stays as it is. */
    private var tookNew = false

    /** The one begun and left without sending is still there. */
    fun openNew(who: ChatWho? = null): ChatSession {
        val session =
            open.firstOrNull { it.unused && it.topic == null }
                ?: ChatSession(context, proot, null, "", home(), this).also {
                    // Once the launcher has begun, those words are another new chat's, as long as that's here.
                    val free = !tookNew || open.none(::unwritten)
                    open += it
                    if (free) restoreDraft(it)
                    tookNew = true
                }
        if (who != null) session.chooseWho(who) else withWhoIsThere(session)
        // One who answers at once rather than one that asks to sign in first.
        if (who == null && session.who == ChatWho.Claude && !signed) (there - ChatWho.Claude).firstOrNull()?.let(session::chooseWho)
        show(session)
        return session
    }

    /** [unread]: what Claude hadn't read is written again too, rather than sent by itself. */
    private fun restoreDraft(
        session: ChatSession,
        unread: Boolean = true,
    ) {
        val id = session.id.orEmpty()
        session.putBack(listOfNotNull(prefs.getString(DRAFT + id, null)), null)
        if (unread) session.putBack(unreadIn(id), unheardIn(id))
        net.waits[id]?.let(session::holdAgain)
    }

    /** Said, and not read by Claude when the launcher went away. */
    private fun unheardIn(id: String): String? = prefs.getString(UNHEARD + id, null)

    private fun unreadIn(id: String): List<String> = runCatching { JSONArray(prefs.getString(QUEUED + id, null) ?: return emptyList()).let { a -> List(a.length(), a::getString) } }.getOrDefault(emptyList())

    internal fun keepUnread(session: ChatSession) {
        val id = session.id ?: return
        prefs.edit { putUnread(session, id) }
    }

    private fun SharedPreferences.Editor.putUnread(
        s: ChatSession,
        id: String,
    ) {
        if (s.queued.isEmpty()) remove(QUEUED + id) else putString(QUEUED + id, JSONArray(s.queued.map { it.message }).toString())
        val first = s.unheardWords.takeUnless { s.beginning }
        if (first == null) remove(UNHEARD + id) else putString(UNHEARD + id, first)
    }

    /** Nothing of it is in a transcript: its words are in the new chat's field once the launcher begins anew. */
    private fun unwritten(s: ChatSession) = s.beginning || s.id == null && !s.unsent && s.plan == null && !s.untouched

    internal fun home() = newFolder?.takeIf { proot.guestFile(it)?.isDirectory == true } ?: usualHome()

    private fun usualHome() = if (proot.guestFile(WORK_DIR)?.isDirectory == true) WORK_DIR else Proot.GUEST_HOME

    fun openSaved(
        chat: SavedChat,
        /** Words to go to in it. */
        find: String? = null,
    ) {
        val there = open.firstOrNull { it.id == chat.id }
        if (there != null && there.stays) {
            there.find = find?.let { ChatFind(it) }
            return show(there)
        }
        // It may have gone on in another window since: one that was read just now reads what's new by itself (follow).
        val kept = rested.firstOrNull { it.id == chat.id }?.also(rested::remove)?.takeIf { there == null && chat.id !in cut && it.reads(chat.file) }
        val session = kept?.also { it.title = chat.title } ?: ChatSession(context, proot, chat.id, chat.title, chat.cwd, this)
        if (there != null) {
            val (words, with) = there.unsaid
            session.rewrite(words)
            session.files += with
            open -= there
        }
        if (there == null) restoreDraft(session)
        // Fork: opened after the launcher went away from it at work, Claude is told so with the next words.
        if (chat.id in cut) session.cutOff = true
        cut -= chat.id
        session.find = find?.let { ChatFind(it) }
        if (kept == null) session.load(chat.file)
        open += session
        show(session)
    }

    /** Fork: read and gone from, the newest first; only a few, as a long one takes much memory. */
    private val rested = ArrayDeque<ChatSession>()

    /** Fork: Android is short of memory, and they can be read again. */
    fun forget() = rested.clear()

    /** What was written and not sent, with its files, by chat; a new one's is under "". */
    var drafts by mutableStateOf(prefs.all.filterKeys { it.startsWith(DRAFT) }.entries.associate { (key, text) -> key.removePrefix(DRAFT) to text.toString() })
        private set

    /** The launcher can go at any time, for its update too: what wasn't sent, or read by Claude, is there again after. */
    internal fun keepDrafts() {
        val now = drafts.toMutableMap()

        fun show(
            id: String,
            text: String,
            files: List<String>,
        ) {
            if (ChatQuote.split(text).second.isBlank() && files.isEmpty()) now -= id else now[id] = withFiles(text, files)
        }
        prefs.edit {
            val new = open.filter(::unwritten)
            val words = new.flatMap { s -> listOfNotNull(s.unheardWords) + s.queued.map { it.message } }.map { it.substringBefore(ChatThread.FILES_MARK) } + new.map { it.unsaid.first }
            val files = new.flatMap { s -> filesOf(s.unheardWords.orEmpty()) + s.queued.flatMap { filesOf(it.message) } + s.unsaid.second }
            if (tookNew) {
                putDraft("", words.filter { it.isNotBlank() }.joinToString("\n\n"), files.distinct())
                // One on its way to Claude is in the list as a chat.
                val left = new.filterNot { it.beginning }
                show("", left.map { it.unsaid.first }.filter { it.isNotBlank() }.joinToString("\n\n"), left.flatMap { it.unsaid.second }.distinct())
            }
            for (s in open) {
                val id = s.id ?: continue
                if (s in new) continue
                putUnread(s, id)
                putDraft(id, s.unsaid.first, s.unsaid.second)
                show(id, s.unsaid.first, s.unsaid.second)
            }
        }
        drafts = now
    }

    private fun SharedPreferences.Editor.putDraft(
        id: String,
        text: String,
        files: List<String>,
    ) {
        if (text.isBlank() && files.isEmpty()) remove(DRAFT + id) else putString(DRAFT + id, withFiles(text, files))
    }

    /** Chats the launcher went away from while Claude worked. */
    var cut by mutableStateOf(prefs.getStringSet(WORKING, null)?.toSet().orEmpty())
        internal set

    private val workingNow = HashSet<String>()

    internal fun working(
        session: ChatSession,
        on: Boolean,
    ) {
        val id = session.id ?: return
        if (if (on) workingNow.add(id) else workingNow.remove(id)) prefs.edit { putStringSet(WORKING, workingNow.toSet()) }
        if (on) cut -= id
    }

    /** What each chat waits for in the background: it's gone with the launcher, and Claude isn't told. */
    private val behindNow = HashMap<String, String>()

    /** From before the launcher started. */
    private val lost = runCatching { JSONObject(prefs.getString(BEHIND, null) ?: "{}").let { o -> o.keys().asSequence().associateWith(o::getString) } }.getOrDefault(emptyMap()).toMutableMap()

    internal fun behind(session: ChatSession) {
        val id = session.id ?: return
        val about = session.tasks.joinToString(", ") { it.about }
        if (about == behindNow[id].orEmpty()) return
        if (about.isEmpty()) behindNow -= id else behindNow[id] = about
        prefs.edit { putString(BEHIND, JSONObject(behindNow.toMap()).toString()) }
    }

    internal fun lostIn(id: String): String? = lost.remove(id)

    /** Once, as the launcher starts. */
    fun tellCut() {
        // Notifications from before are still there.
        answerer
        net.begin()
        prefs.edit {
            putStringSet(WORKING, workingNow.toSet())
            putString(BEHIND, JSONObject(behindNow.toMap()).toString())
        }
        cut = cut + lost.keys
        if (cut.isEmpty()) return
        val updated = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        files.execute {
            val (update, other) = transcripts().filter { it.name.removeSuffix(".jsonl") in cut }.sortedByDescending { it.lastModified() }.distinctBy { it.name }.partition { System.currentTimeMillis() - updated < JUST_UPDATED_MS && it.lastModified() < updated + 60_000 }
            val chats = update.mapNotNull(::describe)
            val told = other.mapNotNull(::describe)
            main.post {
                for (chat in told) post(ChatNotice(chat.id, chat.title, ChatNotice.What.Cut, whoOf(chat.id).words(context, R.string.chat_cut), cwd = chat.cwd))
                // The user's own doing, and nothing that would end it again.
                chats.forEachIndexed { i, chat -> main.postDelayed({ goOnUpdated(chat) }, i * ONE_BY_ONE_MS) }
            }
        }
    }

    private fun goOnUpdated(chat: SavedChat) {
        // Opened meanwhile, it's the user's to go on with.
        if (chat.id !in cut || open.any { it.id == chat.id } || chat.id in elsewhere) return
        val unread = unreadIn(chat.id)
        val first = unheardIn(chat.id)
        val session = ChatSession(context, proot, chat.id, chat.title, chat.cwd, this)
        restoreDraft(session, unread = false)
        session.load(chat.file)
        open += session
        val behind = lost.remove(chat.id).orEmpty()
        // Fork: the words it hadn't heard go first, and say it was cut off.
        if (first != null) session.cutOff = true
        // With nothing begun there's nothing to go on with.
        session.sendWords(first ?: goOnWords(context, R.string.chat_updated_message, behind))
        unread.forEach { session.sendWords(it) }
    }

    /** [goOn]: with the work that was cut off. */
    fun openId(
        id: String,
        goOn: Boolean = false,
    ) {
        files.execute {
            val file = transcripts().filter { it.name == "$id.jsonl" }.maxByOrNull { it.lastModified() }
            val chat = file?.let(::describe)
            main.post {
                val there = open.firstOrNull { it.id == id }
                if (chat != null) {
                    openSaved(chat)
                } else {
                    show(there)
                    if (there == null) Toast.makeText(context, R.string.chat_gone, Toast.LENGTH_LONG).show()
                }
                if (chat != null && goOn) current?.takeIf { it.id == id && !it.busy }?.goOn()
            }
        }
    }

    /** How many are listed, the latest. Those before them are read once they're wanted: each takes a while the first time. */
    @Volatile private var most = MAX_CHATS

    /** There are chats before the listed ones. */
    var hasOlder by mutableStateOf(false)
        private set

    /** More of them, or [all]. */
    fun older(
        all: Boolean = false,
        then: () -> Unit = {},
    ) {
        if (!hasOlder) return then()
        most = if (all) Int.MAX_VALUE else most + MAX_CHATS
        refresh(then)
    }

    fun refresh(then: () -> Unit = {}) {
        // Fork: the chats of the user's other computers come into the list now and then (ChatDevices).
        devices.sync()
        files.execute {
            lookForAgents()
            // A chat that moved to another folder has a transcript in each, the newest with all of it.
            val held = runCatching { pinsFile.readLines().filter { it.isNotBlank() }.toSet() }.getOrNull()
            val all = transcripts().sortedByDescending { it.lastModified() }.distinctBy { it.name }
            val upTo = most
            val list = ChatTimes.of("list", about = { "${it.size} chats" }) { all.filterIndexed { i, f -> i < upTo || f.name.removeSuffix(".jsonl") in held.orEmpty() }.sideBySide(::describe).filterNotNull().sortedByDescending { it.at } }
            val busyThere = allWindows().filter { it.optString("status") == "busy" }.map { it.optString("sessionId") }.toSet()
            main.post {
                if (moving == 0) saved = list
                hasOlder = all.size > upTo
                if (held != null && pinning == 0) pins = held
                elsewhere = busyThere - open.filter { it.running }.mapNotNull { it.id }.toSet()
                listed = true
                for (s in open) list.firstOrNull { it.id == s.id }?.let { s.title = it.title }
                name.list((list.filter { it.id in pins } + list).distinct().filter { it.id !in schedule.past }.take(SHARED).associate { it.id to it.title })
                then()
            }
        }
    }

    private val projects get() = File(proot.rootfs, "root/.claude/projects")

    @WorkerThread
    private fun transcripts(): List<File> =
        projects
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory && !it.name.startsWith("-tmp") }
            .flatMap { it.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().toList() }

    /** An agent's own record. A chat that went on from another has its agents there. */
    @WorkerThread
    internal fun agentFile(
        chat: String?,
        agent: String,
        call: String,
    ): File? {
        val all = projects.listFiles().orEmpty().filter { it.isDirectory }
        val own = all.map { File(it, "$chat/subagents") }.firstOrNull { it.isDirectory }
        if (agent.isEmpty()) return own?.listFiles { f -> f.name.endsWith(".meta.json") }.orEmpty().firstOrNull { f -> runCatching { JSONObject(f.readText()).optString("toolUseId") }.getOrNull() == call }?.let { File(it.parentFile, it.name.removeSuffix(".meta.json") + ".jsonl") }?.takeIf { it.isFile }
        val name = "agent-$agent.jsonl"
        own?.let { File(it, name) }?.takeIf { it.isFile }?.let { return it }
        return all.asSequence().flatMap { it.listFiles { f -> f.isDirectory }.orEmpty().asSequence() }.map { File(it, "subagents/$name") }.firstOrNull { it.isFile }
    }

    private val described = ConcurrentHashMap<String, Pair<Long, SavedChat?>>()

    @WorkerThread
    private fun describe(file: File): SavedChat? {
        val at = file.lastModified()
        described[file.path]?.let { (then, chat) -> if (then == at) return chat }
        val chat = runCatching { read(file, at) }.getOrNull()
        described[file.path] = at to chat
        return chat
    }

    private fun read(
        file: File,
        at: Long,
    ): SavedChat? {
        var cwd = ""
        var first = ""
        // Fork: a mirror of another computer's chat begins with where it was begun, what with and its name there (chat-device.py):
        // what's brought of it may be only its end.
        var titled = ""
        file.bufferedReader().useLines { lines ->
            for (line in lines.take(HEAD_LINES)) {
                if (cwd.isNotEmpty() && first.isNotEmpty()) break
                if ("\"cwd\"" !in line && "\"type\":\"user\"" !in line) continue
                val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                if (cwd.isEmpty()) cwd = o.optString("cwd")
                if (o.optString("type") == ORIGIN) {
                    first = o.optString("first")
                    titled = o.optString("title")
                    continue
                }
                if (first.isEmpty()) {
                    val one = ArrayList<ChatItem>()
                    ChatThread(one).saved(o, "")
                    first = (one.firstOrNull() as? ChatItem.User)?.text.orEmpty()
                }
            }
        }
        if (first.isEmpty()) return null
        var title = ""
        var last = ""
        var named = false
        // Claude writes to it as it starts and ends, too, with nothing said.
        var said = 0L
        // Claude's answer: where things stand.
        var reply = ""
        // A picture there can be longer than the little that's usually enough.
        for (bytes in listOf(TITLE_BYTES, TITLE_BYTES * 32)) {
            if (title.isNotEmpty() && last.isNotEmpty()) break
            for (line in ChatThread.tail(file, bytes).asReversed()) {
                if (said == 0L && ("\"type\":\"user\"" in line || "\"type\":\"assistant\"" in line)) said = runCatching { Instant.parse(JSONObject(line).getString("timestamp")).toEpochMilli() }.getOrDefault(0L)
                if (reply.isEmpty() && "\"type\":\"assistant\"" in line && "\"type\":\"text\"" in line) {
                    val one = ArrayList<ChatItem>()
                    runCatching { ChatThread(one).saved(JSONObject(line), "") }
                    reply = plainStart((one.lastOrNull() as? ChatItem.Reply)?.text.orEmpty().trim().removePrefix(ChatPlan.QUIET), 200)
                }
                if (last.isEmpty() && "\"type\":\"last-prompt\"" in line) last = runCatching { JSONObject(line).optString("lastPrompt") }.getOrDefault("").let { ChatThread.ownWords(it) }
                // The user's name for it goes before Claude's.
                if (!named && "\"type\":\"custom-title\"" in line) {
                    title = JSONObject(line).optString("customTitle")
                    named = true
                }
                if (title.isEmpty() && "\"type\":\"ai-title\"" in line) title = JSONObject(line).optString("aiTitle")
                if (named && last.isNotEmpty() && said > 0 && reply.isNotEmpty()) break
            }
        }
        return SavedChat(file.name.removeSuffix(".jsonl"), title.ifEmpty { titled }.ifEmpty { first.lineSequence().first().take(80) }, cwd.ifEmpty { Proot.GUEST_HOME }, if (said > 0) said else at, file, reply.ifEmpty { last }.ifEmpty { first }.replace('\n', ' ').take(200))
    }

    /** Claude Code keeps ~/.claude/sessions/<pid>.json for each window; one that was killed leaves its file behind. */
    @WorkerThread
    private fun windows(id: String) = allWindows().filter { it.optString("sessionId") == id }

    @WorkerThread
    private fun allWindows(): List<JSONObject> =
        File(proot.rootfs, "root/.claude/sessions").listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { file ->
            val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return@mapNotNull null
            o.takeIf { it.optInt("pid") > 1 && statFields(File("/proc/${it.optInt("pid")}"))?.getOrNull(START_TIME) == it.optString("procStart") }
        }

    private fun holders(id: String) = windows(id).map { it.optInt("pid") }

    /** "busy" or "idle", as its window says; null when none has it. */
    @WorkerThread
    internal fun heldElsewhere(id: String): String? = windows(id).map { it.optString("status") }.let { if ("busy" in it) "busy" else it.firstOrNull() }

    /** Asked to end, Claude saves the chat first. */
    @WorkerThread
    internal fun closeElsewhere(id: String) {
        val pids = holders(id)
        if (pids.isEmpty()) return
        for (pid in pids) runCatching { Os.kill(pid, OsConstants.SIGTERM) }
        val until = System.currentTimeMillis() + CLOSE_MS
        while (System.currentTimeMillis() < until && holders(id).isNotEmpty()) Thread.sleep(100)
        for (pid in holders(id)) runCatching { Os.kill(pid, OsConstants.SIGKILL) }
    }

    internal fun tell(
        session: ChatSession,
        what: ChatNotice.What,
        text: String? = null,
        ask: ChatAsk? = null,
        until: Long = 0,
        silent: Boolean = false,
    ) {
        val id = session.id
        told -= id
        held.remove(id)?.let(main::removeCallbacks)
        if (shown && current === session) return
        val notice = ChatNotice(id, session.title, what, text, ask, until, cwd = session.cwd, silent = silent)
        if (id != null) {
            // Looked at, it's no news.
            if (ask == null || !silent) read(id, false)
            if (what == ChatNotice.What.Done && session.plan == null && !tellsAnswers) return
            told[id] = notice
            val wait = if (what != ChatNotice.What.Done) 0L else if (suggests && session.plan == null) patience else patience / 4
            if (wait > 0) return hold(id, wait)
        }
        post(notice)
    }

    /** An answer is told of once its suggestion and files are there, so its notification doesn't change before the user's eyes. Not for long: some have neither. */
    internal var patience = 6_000L

    private val held = HashMap<String?, Runnable>()

    private fun hold(
        id: String,
        wait: Long,
    ) {
        // Claude is done, and the phone may go to sleep before that.
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:told").acquire(wait + 2_000L)
        val release =
            Runnable {
                held -= id
                told[id]?.let { post(it) }
            }
        held[id] = release
        main.postDelayed(release, wait)
    }

    fun tells(id: String) = id in told

    /** Told of last, by chat. */
    private val told = HashMap<String?, ChatNotice>()

    /** What comes a moment after an answer is added to its notification, if that's still there, without another sound. */
    private fun add(
        id: String,
        change: (ChatNotice) -> ChatNotice,
    ) {
        val notice = told[id]?.takeIf { it.what == ChatNotice.What.Done } ?: return
        change(notice).let {
            told[id] = it
            val waits = held[id] ?: return post(it, again = true)
            // A file's buttons take the suggestion's place.
            if (it.suggested == null && it.files.size != 1) return
            main.removeCallbacks(waits)
            waits.run()
        }
    }

    internal fun tellSuggested(
        id: String,
        words: String,
    ) {
        if (suggests) add(id) { it.copy(suggested = words) }
    }

    internal fun tellFiles(
        id: String,
        paths: List<String>,
    ) {
        if (paths.isEmpty() || id !in told) return
        files.execute {
            val there = paths.distinct().filter { file(it) != null }
            val picture =
                there.singleOrNull()?.takeIf { isImage(it) }?.let { path ->
                    runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", file(path)!!) }.getOrNull()
                }
            if (there.isNotEmpty()) {
                main.post {
                    // Android lets it show the picture only if it may read it itself.
                    if (picture != null) runCatching { context.grantUriPermission(ChatName.PACKAGE, picture, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    add(id) { it.copy(files = there, picture = picture) }
                }
            }
        }
    }

    /** Came from another app's share sheet; the user picks the chat. */
    internal class Shared(
        val text: String,
    ) {
        val files = mutableStateListOf<String>()
        var loading by mutableStateOf(true)

        /** Where it went, for files still being copied. */
        var to: ChatSession? = null
        var dropped = false
    }

    internal var shared by mutableStateOf<Shared?>(null)
        private set

    /** [chat]: picked in the share sheet itself. */
    fun receive(
        uris: List<Uri>,
        text: String,
        chat: String?,
        /** What the right to read them lasts as long as. */
        keep: Any,
    ) {
        if (uris.isEmpty() && text.isBlank()) return
        drop()
        val one = Shared(text.trim())
        shared = one
        refresh()
        thread(name = "chat-shared", isDaemon = true) {
            for (uri in uris) {
                val path = runCatching { copyIn(uri) }.onFailure { Log.w(TAG, "can't copy a file", it) }.getOrNull()
                main.post {
                    when {
                        path == null -> Toast.makeText(context, R.string.chat_share_failed, Toast.LENGTH_LONG).show()
                        one.dropped || one.to?.let { one !in it.copying } == true -> discard(path)
                        else -> (one.to?.files ?: one.files).add(path)
                    }
                }
            }
            Reference.reachabilityFence(keep)
            main.post {
                one.loading = false
                one.to?.copying?.remove(one)
            }
        }
        if (chat != null) {
            files.execute {
                val saved = transcripts().filter { it.name == "$chat.jsonl" }.maxByOrNull { it.lastModified() }?.let(::describe) ?: return@execute
                main.post { if (shared === one) shareTo(saved) }
            }
        }
    }

    /** To a new one without [chat]. Nothing is sent: the user says what to do with it. */
    internal fun shareTo(chat: SavedChat?) {
        val one = shared ?: return
        shared = null
        if (chat == null) openNew() else if (current?.id != chat.id) openSaved(chat)
        val session = current ?: return
        one.to = session
        if (one.loading) session.copying.add(one)
        for (path in one.files) if (path !in session.files) session.files += path
        if (one.text.isNotEmpty()) session.draft.edit { append(if (length == 0) one.text else "\n" + one.text) }
    }

    internal fun drop() {
        val one = shared ?: return
        shared = null
        one.dropped = true
        one.files.forEach(::discard)
    }

    /** A copy that isn't wanted any more. */
    internal fun discard(path: String) = files.execute { file(path)?.delete() }

    @WorkerThread
    internal fun copyIn(uri: Uri): String? {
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

    /** A file to open or share, from a notification. */
    internal class Wanted(
        val path: String,
        val share: Boolean,
    )

    internal var wanted by mutableStateOf<Wanted?>(null)

    internal val face = ChatFace(context, ::whoOf)

    /** The app they're from, when it's there. */
    internal val name = ChatName(context, face)

    /** Chats whose notification is of what it waits for or how it broke off, rather than an answer; from before the launcher began, too. */
    private var waiting = prefs.getStringSet(TOLD_WAITS, null)?.toSet().orEmpty()

    private fun waits(
        id: String,
        on: Boolean,
    ) {
        if ((id in waiting) == on) return
        waiting = if (on) waiting + id else waiting - id
        prefs.edit { putStringSet(TOLD_WAITS, waiting) }
    }

    /** The chat [id] went on, or what it asked is settled: that's no news any more. An answer not seen yet still is. */
    internal fun past(id: String) {
        if (id in waiting) hush(id)
    }

    /** There's nothing left to tell of the chat [id]. */
    private fun hush(id: String) {
        waits(id, false)
        told -= id
        held.remove(id)?.let(main::removeCallbacks)
        cancelHere(id.hashCode())
        name.cancel(id.hashCode())
    }

    private fun post(
        notice: ChatNotice,
        again: Boolean = false,
    ) {
        answerer
        notice.id?.let { waits(it, notice.what != ChatNotice.What.Done) }
        val code = notice.id.hashCode()
        val name = notice.title.ifEmpty { context.getString(R.string.chat_new) }
        val n = notice.build(context, face)
        // Those from before the little app was there, or allowed, would be there twice.
        if (!again) cancelHere(code)
        this.name.post(code, n, notice.id, name, again) { postHere(code, n, notice.id, name, again) }
    }

    private fun toldHere(nm: NotificationManager) = nm.activeNotifications.filter { it.tag == ChatNotice.CHANNEL && it.id != ChatNotice.ALL }.mapTo(HashSet()) { it.id }

    private fun cancelHere(code: Int) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val there = toldHere(nm)
        if (code !in there) return
        nm.cancel(ChatNotice.CHANNEL, code)
        // Not as long as there's one under it: Android takes away those with it.
        if (there.size == 1) nm.cancel(ChatNotice.CHANNEL, ChatNotice.ALL)
    }

    /** From the launcher itself. [again]: in place of the one before, if that's still there. */
    private fun postHere(
        code: Int,
        n: Notification,
        id: String?,
        title: String,
        again: Boolean,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled() || again && nm.activeNotifications.none { it.tag == ChatNotice.CHANNEL && it.id == code }) return
        nm.createNotificationChannel(NotificationChannel(ChatNotice.CHANNEL, context.getString(R.string.chat_name), NotificationManager.IMPORTANCE_HIGH))
        if (id != null) face.publish(id, title)
        // A new answer is heard, in place of one not read yet too.
        if (!again) nm.cancel(ChatNotice.CHANNEL, code)
        nm.notify(ChatNotice.CHANNEL, code, n)
        if ((toldHere(nm) + code).size > 1) nm.notify(ChatNotice.CHANNEL, ChatNotice.ALL, ChatNotice.summary(context, face))
    }

    private val answerer by lazy {
        context.registerNotExported(IntentFilter(ChatNotice.ACTION)) { intent ->
            val id = intent.getStringExtra(ChatNotice.ID) ?: return@registerNotExported
            val does = ChatNotice.Does.entries.firstOrNull { it.name == intent.getStringExtra(ChatNotice.DOES) } ?: return@registerNotExported
            val words = intent.getStringExtra(ChatNotice.WORDS) ?: RemoteInput.getResultsFromIntent(intent)?.getCharSequence(ChatNotice.WORDS)?.toString().orEmpty()
            act(id, does, words, intent)
        }
    }

    /** A notification's button was touched; the launcher may have begun anew since. */
    private fun act(
        id: String,
        does: ChatNotice.Does,
        words: String,
        intent: Intent,
    ) {
        if (does == ChatNotice.Does.Later || does == ChatNotice.Does.NotLater) {
            val title = intent.getStringExtra(ChatNotice.TITLE).orEmpty()
            val cwd = intent.getStringExtra(ChatNotice.CWD).orEmpty()
            val until = intent.getLongExtra(ChatNotice.UNTIL, 0)
            val later = does == ChatNotice.Does.Later
            // Without a time it's for a connection that it waits.
            val what = if (until > 0) ChatNotice.What.Limit else ChatNotice.What.Cut
            val notice = (told[id]?.takeIf { it.what == what } ?: ChatNotice(id, title, what, if (until > 0) null else whoOf(id).words(context, R.string.chat_trouble_net), until = until, cwd = cwd)).copy(planned = later)
            told[id] = notice
            post(notice, again = true)
            when {
                until > 0 -> if (later) schedule.goOnAt(id, title, cwd, until) else schedule.dropGoOn(id)
                !later -> open.firstOrNull { it.id == id }?.stopWaiting() ?: net.drop(id)
                else -> open.firstOrNull { it.id == id }?.let { if (!it.busy) it.goOnLater() } ?: net.wait(id, cwd)
            }
            return
        }
        val session = open.firstOrNull { it.id == id }
        val ask = session?.asks?.firstOrNull { it.id == intent.getStringExtra(ChatNotice.ASK) }
        if (does == ChatNotice.Does.Say && session != null && ask != null && ask.questions.isNotEmpty() && words.isNotBlank()) {
            // Answered in the chat meanwhile.
            if (intent.getIntExtra(ChatNotice.AT, 0) != ask.told.size) return
            ask.tell(ask.questions[ask.told.size].picked(words))
            if (ask.told.size < ask.questions.size) return post(ChatNotice(id, session.title, ChatNotice.What.Question, ask = ask, cwd = session.cwd), again = true)
        }
        hush(id)
        read(id, true)
        when (does) {
            ChatNotice.Does.Reply -> sayIn(id, words, hush = false)
            // Unless something else was said meanwhile.
            ChatNotice.Does.Suggestion -> if (words == prefs.getString(SUGGESTED + id, null)?.substringAfter('\n')) sayIn(id, words, hush = false)
            ChatNotice.Does.GoOn -> sayIn(id, "", hush = false, goOn = true)
            else -> {
                // The one who asked is gone; the chat is still there to hear it.
                if (ask == null && does == ChatNotice.Does.Say && words.isNotBlank()) return sayIn(id, words, hush = false)
                if (session == null || ask == null) return
                when {
                    does == ChatNotice.Does.Allow -> session.allow(ask, always = false)
                    does == ChatNotice.Does.Deny || words.isBlank() -> session.deny(ask)
                    ask.questions.isEmpty() -> session.deny(ask, words)
                    else -> session.answer(ask, ask.questions.mapIndexed { i, q -> q.question to ask.told[i] }.toMap())
                }
            }
        }
    }

    private companion object {
        const val TAG = "chat-store"
        const val SUGGESTS = "suggests"
        const val SUGGESTED = "suggested:"
        const val READY = "ready"
        const val PINS = "pins"
        const val RESTED = 3
        const val DRAFT = "draft:"
        const val QUEUED = "queued:"
        const val UNHEARD = "unheard:"
        const val BEHIND = "behind"
        const val TOLD_WAITS = "toldWaits"

        /** An update from longer ago isn't why a chat was cut off. */
        const val JUST_UPDATED_MS = 30 * 60_000L
        const val ONE_BY_ONE_MS = 2_000L
        const val WORKING = "working"
        const val OPTIONS = "options:"
        const val WINDOW = "window:"
        const val ABOUT = "about:"
        const val LIMITS = "limits"

        /** Before a name of the same kept for Claude. */
        val OTHERS_THAN_CLAUDE = ChatWho.entries - ChatWho.Claude
        const val OPTIONS_WITH = "optionsWith:"
        const val ASK_MS = 5 * 60_000L
        const val CLAUDE_ASK_MS = 30_000L
        const val CLAUDE_VERSION = "claudeVersion"
        const val UNREAD = "unread"
        const val SCALE = "textScale"
        const val WRAPS = "wraps"
        const val PAUSE = "pause"
        const val BY_NET = "goesOnByNet"
        const val ANSWERS = "tellsAnswers"
        const val NEW_MODE = "newMode"
        const val NEW_MODEL = "newModel"
        const val NEW_EFFORT = "newEffort"
        const val NEW_FOLDER = "newFolder"
        val SKIPPED = setOf("node_modules", "build", "target", "dist", "__pycache__", "venv")
        const val THOUGHTS = "thoughts"
        const val SHOW_THOUGHTS = "showThoughts"
        const val MODELS = "models"
        const val COMMANDS = "commands"
        const val ROOM = "room"
        const val STAYED = "stayed"

        /** Of those that spent most, as many are named. */
        const val SPENDERS = 6

        /** For the terminal, or with a place of their own here. */
        val OTHERS = setOf("autocompact", "clear", "color", "config", "effort", "focus", "heapdump", "model", "output-style", "rename", "workflow-launch-exec", "design-consent", "design-revoke")
        const val FILES_DIR = "${Proot.GUEST_DOWNLOADS}/chat"

        /** Chats Android's share sheet is told of. */
        const val SHARED = 5
        const val WORK_DIR = "${Proot.GUEST_HOME}/claude"
        const val MAX_CHATS = 80

        /** Letters a search of the messages begins with. */
        const val FIND_FROM = 3
        const val HEAD_LINES = 60

        /** Fork: the first line of a mirror of another computer's chat (chat-device.py). */
        const val ORIGIN = "omarchat-origin"
        const val CLOSE_MS = 4_000L
        const val TITLE_BYTES = 128L * 1024

        /** Of [statFields]: field 22 of /proc/<pid>/stat. */
        const val START_TIME = 19
    }
}
