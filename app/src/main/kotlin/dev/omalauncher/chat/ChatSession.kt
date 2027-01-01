package dev.omalauncher.chat

import java.time.ZoneId
import java.time.LocalDate
import java.time.Instant
import android.text.format.DateUtils
import androidx.compose.foundation.text.input.placeCursorAtEnd
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.R
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.descendants
import dev.omalauncher.linux.killTree
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.voice.Act
import dev.omalauncher.voice.json
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.Reference
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

private const val TAG = "chat"

@Immutable
data class ChatQuestion(
    val question: String,
    val options: List<Pair<String, String>>,
    val many: Boolean,
    /** Those Claude would pick. */
    val advised: Set<String> = emptySet(),
) {
    internal companion object {
        /** Claude Code has it written after an option's name, in English whatever the chat's language. */
        private val ADVISED = Regex("\\s*\\((recommended|рекомендуется|рекомендую|советую)\\)\\s*$", RegexOption.IGNORE_CASE)

        fun of(q: JSONObject): ChatQuestion {
            val options = q.optJSONArray("options")?.objects().orEmpty().map { it.optString("label") to it.optString("description") }
            // Two options that only differ in this stay as they are.
            val plain = options.map { it.first.replace(ADVISED, "") }
            val told = plain.distinct().size == plain.size && plain.none { it.isEmpty() }
            return ChatQuestion(
                q.optString("question"),
                if (told) options.mapIndexed { i, (_, about) -> plain[i] to about } else options,
                q.optBoolean("multiSelect"),
                if (told) plain.filterIndexedTo(LinkedHashSet()) { i, label -> label != options[i].first } else emptySet(),
            )
        }
    }
}

/** Something Claude waits for: leave to use a tool, or an answer. */
class ChatAsk(
    val id: String,
    val act: Act,
    val tool: String,
    val detail: String,
    val questions: List<ChatQuestion>,
    internal val input: JSONObject,
    internal val suggestions: JSONArray,
    /** What the one that asks was given to do, when it isn't Claude itself. */
    val agent: String? = null,
    internal val agentId: String = "",
    /** Letters of [detail] there's no room for. */
    val more: Int = 0,
) {
    /** Claude says what it would remember; without that, "always" would ask again. */
    val offersAlways = telegramAct(tool) == null && suggestions.objects().any { it.optString("type") != "setMode" }

    /** Whether a notification has room for all of it, with [words] over it: what hasn't been read isn't agreed to there. */
    internal fun fits(
        words: String = "",
        scale: Float = 1f,
    ) = more == 0 && ChatNotice.lines(words, scale) + ChatNotice.lines(detail.trim(), scale) <= ChatNotice.room(scale)

    /** Answers to the first of [questions], given in a notification. */
    internal val told = ArrayList<String>()

    // Fork: what's picked and written stays while the user looks at something else before answering.
    internal val picks = mutableStateMapOf<Int, List<String>>()
    internal val own = questions.map { TextFieldState() }
    internal val instead = TextFieldState()
    internal var at by mutableIntStateOf(0)

    internal fun tell(said: String) {
        val i = told.size
        told += said
        val labels = questions[i].labels(said)
        if (labels != null) picks[i] = labels else picks -= i
        own[i].edit { replace(0, length, if (labels == null) said else "") }
        at = told.size.coerceAtMost(questions.lastIndex)
    }
}

enum class ChatMode(
    val flag: String,
    val label: Int,
    val about: Int,
) {
    Ask("default", R.string.chat_mode_ask, R.string.chat_mode_ask_about),
    Edits("acceptEdits", R.string.chat_mode_edits, R.string.chat_mode_edits_about),
    Auto("auto", R.string.chat_mode_auto, R.string.chat_mode_auto_about),
    Plan("plan", R.string.chat_mode_plan, R.string.chat_mode_plan_about),
}

/** What goes back with a message: [files] by what's shown of them and what that stands for, and [edited], which only Claude Code knows of. */
@Immutable
class ChatBack(
    val files: List<Pair<ChatUndone, List<String>>>,
    val edited: List<String>,
    named: (String) -> Boolean,
) {
    /** Without what may be another's. */
    val usual = files.map { it.first }.filter { !it.lost && !it.later && (!it.shared || it.what != ChatUndone.What.Commits && named(it.path)) }.mapTo(HashSet()) { it.path }

    val count = usual.size + edited.size
}

/** Said while Claude works: it reads it at its next step. */
@Immutable
data class ChatQueued(
    val uuid: String,
    val message: String,
    /** The user wants it read now. */
    val urgent: Boolean = false,
)

/** As it's said to Claude: the files are named after the words. */
internal fun withFiles(
    text: String,
    files: List<String>,
) = if (files.isEmpty()) text else text + ChatThread.FILES_MARK + files.joinToString("\n")

internal fun filesOf(message: String) = message.split(ChatThread.FILES_MARK, limit = 2).getOrNull(1)?.lines()?.filter { it.startsWith("/") }.orEmpty()

/** What goes on in the background: a command, or an agent of Claude's. */
@Immutable
data class ChatTask(
    val id: String,
    val about: String,
    /** When it began, or was first heard of; 0 for one that's over. */
    val at: Long = 0,
)

@Immutable
data class ChatLimit(
    val label: Int,
    val percent: Int,
    val resetsAt: Long,
)

/** "at 18:00", with the day unless it's today. */
fun soon(
    context: Context,
    at: Long,
): String {
    val today = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    val time = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
    if (today) return context.getString(R.string.chat_at_time, time)
    return context.getString(R.string.chat_at_day, DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR), time)
}

enum class ChatDoing { Waiting, Thinking, Writing, Tool, Compacting }

// Fork: matches ChatThread.CUT_NOTE, which hides it in the chat.
internal const val CUT_WORDS = "(Your last turn was cut off part way: the launcher closed or your process ended. " +
    "Before going on, check what really got done: files may be half written, and commands, builds or pushes may not have finished.)\n\n"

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
    cwd: String,
    private val store: ChatStore,
    /** The scheduled task it was begun by. */
    val plan: ChatPlan? = null,
    /** What it was begun for elsewhere in the launcher. */
    val topic: ChatTopic? = null,
) {
    /** What Claude is told of that, for as long as there's the chat. */
    internal var about = topic?.about ?: id?.let(store::aboutOf)
        private set

    /** Its field is to be ready for words as soon as it's seen. */
    internal var toWrite = false

    /** Can change until the chat begins. */
    var cwd by mutableStateOf(cwd)

    var id by mutableStateOf(id)
        private set

    var title by mutableStateOf(title)

    private val kept = if (plan != null && (plan.chat == null || plan.chat != id)) ChatStore.Options(plan.mode, plan.model, plan.effort) else store.optionsOf(id)

    /** Can change until the chat begins; after that it goes on with the other in a chat of its own, see [ChatStore.goOnWith]. */
    var who by mutableStateOf(kept.who)
        private set

    private fun words(
        id: Int,
        vararg with: Any,
    ) = who.words(context, id, *with)

    /** Each chat has its own; a new one begins with what was chosen last. */
    var mode by mutableStateOf(kept.mode)
        private set

    /** Null is Claude Code's own choice, and so for [effort]. */
    var model by mutableStateOf(kept.model)
        private set

    var effort by mutableStateOf(kept.effort)
        private set

    /** Fork: how many tokens of this chat Claude Code compacts it at; null is as in all chats ([ChatHeld.window]). */
    var window by mutableStateOf(store.windowOf(id))
        private set

    /** For the answer to come, see [ChatStore.sayIn]. */
    internal var hush = false

    val items = mutableStateListOf<ChatItem>()
    val asks = mutableStateListOf<ChatAsk>()
    val files = mutableStateListOf<String>()
    val queued = mutableStateListOf<ChatQueued>()
    val tasks = mutableStateListOf<ChatTask>()
    val draft = TextFieldState()

    /** What's written there answers. */
    var quote by mutableStateOf<ChatQuote?>(null)

    /** How often something was chosen to be answered: the field is to be ready for it. */
    var replies by mutableIntStateOf(0)
        private set

    fun reply(to: ChatQuote) {
        quote = to
        replies++
    }

    /** The field's words as they're kept, and said. */
    private fun written() = quote.with(draft.text.toString())

    internal fun rewrite(words: String) {
        val (to, own) = ChatQuote.split(words)
        quote = to
        draft.edit { replace(0, length, own) }
    }

    var loading by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set

    var stopping by mutableStateOf(false)
        private set

    /** Why Claude tries again, in words; null when it doesn't. */
    var retry by mutableStateOf<Int?>(null)
        private set

    val retrying get() = retry != null

    var startedAt by mutableLongStateOf(0L)
        private set

    var doing by mutableStateOf(ChatDoing.Waiting)
        private set

    /** Of the context, in percent; -1 before it's known. */
    var context100 by mutableIntStateOf(-1)
        private set

    var contextTokens by mutableIntStateOf(0)
        private set

    /** What [context100] is of: where it compacts by itself, often less than the model has room for. */
    var contextRoom by mutableIntStateOf(0)
        private set

    /** What it's filled with; empty before Claude tells. */
    var fill by mutableStateOf<List<ChatFill>>(emptyList())
        internal set

    private val main = Handler(Looper.getMainLooper())
    private val talk = ChatThread(items)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "chat-write").apply { isDaemon = true } }

    private var process: Process? = null
    private var file: File? = null

    /** The transcript's time when it was last read here, or last written by this chat's own Claude. */
    private var readAt = 0L

    /** Said while another window's Claude is being closed. Null when none is. */
    private var waiting: ArrayList<ChatQueued>? = null
    private var requests = 0
    private val complaints = ArrayDeque<String>()

    private var streamed = false
    private var answered = false
    private val pending = StringBuilder()
    private var pendingThought = false
    private val answers = HashMap<String, (JSONObject?) -> Unit>()

    val running get() = process != null

    /** Fork: the computer it runs on, over ssh; null for this phone (ChatDevices). */
    val device get() = if (who == ChatWho.Claude) store.devices.of(cwd) else null

    /** Fork: its VPN was just asked for, and the start waits for it. */
    private var vpnAsked = false

    /** It goes on by itself in a moment. */
    private var goingOn = false

    /** Opened again, it's this one and not a new one read from its transcript. */
    internal val stays get() = process != null || busy || goingOn || copying.isNotEmpty() || held.isNotEmpty() || (items.lastOrNull() as? ChatItem.Note)?.canContinue == true

    /** Fork: opened with an answer the user hasn't read; whoever shows it takes it. */
    var news = false

    /** Fork: said, and not yet in Claude's transcript: if Claude goes before it is, it goes back to the field. */
    private var unheard by mutableStateOf<ChatQueued?>(null)

    internal val unheardWords get() = unheard?.message

    /** Nothing said in it is in a transcript, so there's nothing to go on from. */
    private var fresh = id == null

    /** Its first message is on its way. */
    internal val beginning get() = fresh && unheard != null && plan == null

    private fun gotIt() {
        resumeAt = null
        val first = fresh
        fresh = false
        if (unheard == null) return
        unheard = null
        if (first) store.keepDrafts() else store.keepUnread(this)
    }

    /** Fork: said without a connection. They're in the chat, and go once there is one, see [ChatNet]. */
    internal val held = mutableStateListOf<ChatQueued>()

    /** What [ChatNet] calls it. */
    internal val netKey get() = id ?: ownKey
    private var ownKey = "new-" + UUID.randomUUID()

    /** The note that says so, after them. */
    private var heldNote: Long? = null

    /** How many times more it may wait for a connection by itself, if it's gone on by that and lost it again; less than 0 if it hasn't. */
    private var netTries = -1

    private fun hold(message: ChatQueued) {
        items.removeAll { it.key == heldNote }
        talk.user(message.message, message.uuid)
        talk.note(words(R.string.chat_net_held), error = true, canContinue = true)
        heldNote = items.last().key
        held += message
    }

    /** As it was before the launcher was closed. */
    internal fun holdAgain(wait: ChatNet.Wait) {
        if (held.isNotEmpty() || wait.words.isEmpty()) return
        if (wait.fresh) ownKey = wait.key
        for (words in wait.words) hold(ChatQueued(UUID.randomUUID().toString(), words))
        nameBy(wait.words.first())
    }

    private fun takeHeld(): List<String> {
        val all = held.toList()
        items.removeAll { it.key == heldNote || it is ChatItem.User && all.any { one -> one.uuid == it.uuid } }
        held.clear()
        heldNote = null
        store.net.drop(netKey)
        return all.map { it.message }
    }

    /** It isn't to go on by itself, and what it was to say is in the field again. */
    fun stopWaiting() {
        val words = takeHeld()
        if (words.isEmpty()) return
        if (id == null && plan == null) title = ""
        giveBack(words)
        store.keepDrafts()
    }

    /** Once there's a connection: the user said so. */
    fun goOnLater() = waitForNet(ChatNet.TRIES)

    private fun waitForNet(tries: Int) {
        if (held.isEmpty()) takeReturned()?.let { hold(ChatQueued(UUID.randomUUID().toString(), it)) }
        store.net.wait(this, tries)
        store.keepDrafts()
    }

    /** There is one. */
    internal fun goOnByNet(wait: ChatNet.Wait) {
        if (busy && held.isEmpty()) return store.net.drop(netKey)
        goOn()
        if (busy) netTries = wait.tries - 1
    }

    /** Takes it out of the chat. */
    private fun takeUnheard(): String? {
        val message = unheard ?: return null
        unheard = null
        items.removeAll { it is ChatItem.User && it.uuid == message.uuid }
        if (fresh && from == null) {
            store.working(this, false)
            id = null
            if (plan == null) title = ""
        }
        return message.message
    }

    /** What [takeUnheard] gave and is in the field: going on begins with it. */
    private var returned: String? = null

    internal fun putBack(
        unread: List<String>,
        unheard: String?,
    ) {
        if (unheard != null) returned = unheard
        giveBack(listOfNotNull(unheard) + unread)
    }

    /** A new chat nothing was sent in yet. */
    val unused get() = id == null && process == null && items.isEmpty()

    /** Begun for a topic, and nothing written to it: the files in its field aren't the user's. */
    internal val untouched get() = topic != null && unused && draft.text.isBlank() && files.toList() == topic.files

    /** The chat it begins from, until it has a transcript of its own: a copy of that one's as far as it goes. */
    private var from: String? = null

    /** What's earlier in it is in that chat's transcript. */
    private var branched = false

    /** Begun from another chat, and nothing said in it yet. */
    val unsent get() = from != null && !busy

    /** Only read here: it's read anew when it's opened, and a long one takes much memory. */
    val atRest get() = id != null && !stays && !loading && editing == null && asks.isEmpty() && tasks.isEmpty() && queued.isEmpty() && held.isEmpty()

    /** What's in it is that transcript, so [follow] tells what's new there. */
    internal fun reads(transcript: File) = file == transcript && !branched

    /** Goes on from [at] in [old], which stays as it is: from the end of an answer of Claude's, or from before a message of the user's. */
    internal fun goOnFrom(
        old: ChatSession,
        /** Null for all of it, to go on with [with]. */
        at: ChatItem?,
        with: ChatWho = old.who,
    ) {
        val i = if (at == null) -1 else old.items.indexOfFirst { it.key == at.key }
        val end = if (i >= 0 && at is ChatItem.User) i else if (i < 0) old.items.size else (i + 1 until old.items.size).firstOrNull { old.items[it] is ChatItem.User || old.items[it] is ChatItem.Woke } ?: old.items.size
        val after = old.lastBefore(end)
        from = old.id ?: old.from
        about = old.about
        window = old.window.takeIf { with == ChatWho.Claude }
        branched = true
        resumeAt = after.takeIf { at != null }
        who = with
        if (with == old.who) {
            mode = old.mode
            model = old.model
            effort = old.effort
        } else {
            val usual = store.optionsOf(null, with)
            mode = old.mode.takeIf { it in with.modes } ?: ChatMode.Ask
            model = usual.model
            effort = usual.effort
        }
        file = old.file
        start = old.start
        follows = old.follows
        hasEarlier = old.hasEarlier
        talk.goOn(old.items.subList(0, end).map { if (it is ChatItem.Note) it.copy(undo = null, canContinue = false) else it }, after)
        talk.note(if (at == null) words(R.string.chat_went_on) else words(R.string.chat_branched))
    }

    private fun lastBefore(end: Int) = if (end < items.size) items[end].let { if (it is ChatItem.Woke) it.after else (it as ChatItem.User).after } else talk.lastAssistant

    /** Where in the transcript what's shown begins; -1 before any is. */
    private var start = -1L
    private var follows: String? = null

    var hasEarlier by mutableStateOf(false)
        private set

    private var loadingEarlier = false

    /** Waiting for all of the chat to be here. */
    private val forAll = ArrayList<() -> Unit>()

    /** What's looked for in it; null when nothing is. */
    var find by mutableStateOf<ChatFind?>(null)

    /** Files changed for a message, by commands too, as far as that's known. */
    val made = mutableStateMapOf<String, List<FileChange>>()

    /** Another window's Claude is at work in this chat. */
    var busyElsewhere by mutableStateOf(false)
        private set

    /**
     * Fork: the computer where Claude is at this chat now, begun there and not by this phone (a scheduler, its terminal): it's
     * followed, and not gone on with here meanwhile, as a second Claude in one chat would split it.
     */
    var runningOn by mutableStateOf<String?>(null)
        private set

    /** Fork: its end looked cut off while it might have been running there; the next word from there tells. */
    private var cutUnsure = false

    /** Fork: when that computer was last asked of its chats for this one. */
    private var askedThereAt = 0L

    /** What the user may want to say next, as Claude sees it; kept as long as nothing else is said. */
    var suggested by mutableStateOf<String?>(null)
        private set

    private val saidQuietly get() = (items.lastOrNull { it is ChatItem.Reply || it is ChatItem.User } as? ChatItem.Reply)?.text?.trimStart()?.startsWith(ChatPlan.QUIET) == true

    private fun suggest(words: String?) {
        suggested = words
        val id = id ?: return
        store.keepSuggested(id, words, talk.lastAssistant)
        if (words != null) store.tellSuggested(id, words)
    }

    /** Counts what was said, for the screen to go to it. */
    var said by mutableIntStateOf(0)
        private set

    fun load(from: File) {
        file = from
        loading = true
        val at = from.lastModified()
        val upTo = start
        val stopped = words(R.string.chat_stopped)
        val id = id
        thread(name = "chat-load", isDaemon = true) {
            val page = runCatching { ChatTimes.of("open", about = { p: ChatPage -> "${(from.length() - p.start) shr 10} KB, ${p.items.size} items" }) { ChatThread.page(from, stopped, upTo = upTo) } }.onFailure { Log.w(TAG, "can't read the chat", it) }.getOrNull()
            val saved = page?.items.orEmpty().map { inWords(it) }
            // A chat on another computer may be at work there, begun by something else; until it's said it isn't, it's not cut off.
            val there = device
            val windowed = id != null && (store.heldElsewhere(id) != null || there != null && (there.runs(id) || !there.heard))
            main.post {
                loading = false
                val first = readAt == 0L
                // Something was said meanwhile: what's shown is ahead of what was read.
                // Or more of it was read.
                if (!first && (busy || process != null || start != upTo)) return@post goOnToAll()
                readAt = at
                if (page != null) {
                    start = page.start
                    follows = page.follows
                    hasEarlier = start > 0
                    if (!first || talk.lastAssistant == null) talk.lastAssistant = page.last
                    if (!busy && process == null && id != null) suggested = store.suggestedIn(id, page.last)
                    val filled = page.filled
                    val room = window ?: store.roomOf(filled?.second ?: model)
                    if (process == null && filled != null && room > 0) {
                        contextTokens = filled.first
                        contextRoom = room
                        context100 = (filled.first * 100L / room).toInt().coerceIn(1, 100)
                    }
                }
                if (first) {
                    items.addAll(0, saved)
                } else {
                    items.clear()
                    items.addAll(saved)
                }
                explainLimit()
                // It ends with a question or a step and nobody's at it: the launcher was updated, or Android took Claude.
                val last = saved.lastOrNull()
                cutUnsure = windowed && there != null
                if (!windowed) noteIfCut(last)
                val lost = id?.let(store::lostIn)
                if (lost != null) behindLost = lost
                if (!windowed && !busy && held.isEmpty() && last is ChatItem.Reply && lost != null) talk.note(words(R.string.chat_behind_lost, lost), error = true, canContinue = true)
                goOnToAll()
            }
        }
    }

    private fun inWords(item: ChatItem): ChatItem = if (item is ChatItem.Note && item.error) ofFree(item) ?: item.copy(text = inWords(item.text)) else item

    /** Fork: what's free is used up: until when is in the words. Other free models have the same limit, so it's no use to take one. */
    private fun ofFree(note: ChatItem.Note): ChatItem.Note? {
        if (!note.text.startsWith("You've hit your free limit") && "Free usage limit reached" !in note.text.take(60)) return null
        val until = runCatching { Instant.parse(note.text.substringAfter("resets ", "")).toEpochMilli() }.getOrDefault(0)
        val words = if (until == 0L) words(R.string.chat_limit_free) else if (until > System.currentTimeMillis()) words(R.string.chat_limit_free_until, soon(context, until)) else words(R.string.chat_limit_free_anew)
        return note.copy(text = words, until = until)
    }

    private fun inWords(error: String) =
        ChatTrouble.of(error)?.let { trouble -> device?.takeIf { trouble == ChatTrouble.Login }?.let { context.getString(R.string.chat_device_login, it.name, ChatDevices.TOKEN_FILE) } ?: words(trouble.words) } ?: error

    /** Fork: what keeps a chat on another computer from it, in the user's words; null when it isn't that. */
    private fun deviceWords(why: String): String? {
        val device = device ?: return null
        return when {
            !store.devices.hasVpn(device) -> context.getString(R.string.chat_device_no_vpn, device.name)
            ChatDevices.away(why) -> context.getString(if (device.vpn == ChatDevices.TAILSCALE) R.string.chat_device_away_vpn else R.string.chat_device_away, device.name)
            ChatTrouble.of(why) == ChatTrouble.Login -> context.getString(R.string.chat_device_login, device.name, ChatDevices.TOKEN_FILE)
            else -> null
        }
    }

    /** [then] when there's nothing earlier left to read. */
    fun loadAll(then: () -> Unit = {}) {
        forAll += then
        goOnToAll()
    }

    private fun goOnToAll() {
        if (forAll.isEmpty() || loading || loadingEarlier) return
        if (hasEarlier) return loadEarlier()
        val all = forAll.toList()
        forAll.clear()
        for (then in all) then()
    }

    /** What's before doesn't change, so it can come while Claude works too. */
    fun loadEarlier() {
        val f = file ?: return
        val end = start
        if (loading || loadingEarlier || end <= 0) return
        loadingEarlier = true
        val stopped = words(R.string.chat_stopped)
        val follows = follows
        thread(name = "chat-load", isDaemon = true) {
            val page = runCatching { ChatTimes.of("earlier", about = { p: ChatPage -> "${(end - p.start) shr 10} KB, ${p.items.size} items" }) { ChatThread.page(f, stopped, end, follows = follows) } }.onFailure { Log.w(TAG, "can't read the chat", it) }.getOrNull()
            main.post {
                loadingEarlier = false
                // Read anew meanwhile.
                if (start != end) return@post goOnToAll()
                if (page == null) {
                    hasEarlier = false
                    return@post goOnToAll()
                }
                start = page.start
                this.follows = page.follows
                hasEarlier = start > 0
                items.addAll(0, page.items.map { inWords(it) })
                goOnToAll()
            }
        }
    }

    /** Another window may have this chat and go on with it: what it says shows here too. */
    fun follow() {
        val f = file ?: return
        val id = id ?: return
        // Another chat's transcript.
        if (branched) return
        if (loading || busy || process != null || burying > 0 || held.isNotEmpty()) {
            busyElsewhere = false
            return
        }
        if (f.lastModified() != readAt) load(f)
        val there = device
        // Asked when opened, and often while it runs there: what it says comes as it's said.
        val now = System.currentTimeMillis()
        if (there != null && now - askedThereAt > (if (runningOn != null) THERE_EVERY else THERE_IDLE)) {
            askedThereAt = now
            store.devices.sync(there, id)
        }
        thread(name = "chat-held", isDaemon = true) {
            val other = store.heldElsewhere(id) == "busy"
            main.post {
                if (process != null || busy) return@post
                val on = there?.takeIf { it.runs(id) }?.name
                runningOn = on
                busyElsewhere = other || on != null
                if (cutUnsure && there != null && there.heard && on == null && !loading) {
                    cutUnsure = false
                    noteIfCut(items.lastOrNull())
                }
            }
        }
    }

    /** It ends with a question or a step and nobody's at it: the launcher was updated, or Android took Claude, or the link there broke. */
    private fun noteIfCut(last: ChatItem?) {
        if (busy || held.isNotEmpty() || !(last is ChatItem.User || last is ChatItem.Tools)) return
        val there = device
        talk.note(if (there != null) words(R.string.chat_cut_there, there.name) else words(R.string.chat_cut), error = true, canContinue = true)
    }

    /** What the launcher attached says nothing of what's to be done with it: that's for the user to write. */
    val sends get() = runningOn == null && copying.isEmpty() && (draft.text.isNotBlank() || files.isNotEmpty() && (topic?.hint == null || id != null || items.isNotEmpty()))

    fun send() {
        val text = draft.text.toString().trim()
        // It would go without what's being attached.
        if (!sends) return
        val message = withFiles(ChatQuote.said(quote, text), files)
        val old = editing
        if (old != null) {
            writeAnew(old, message)
            return
        }
        if (!say(message)) return
        nameBy(text)
        draft.clearText()
        quote = null
        files.clear()
        // Or it would be there again, sent already, after the launcher was closed.
        store.keepDrafts()
    }

    private fun nameBy(words: String) {
        if (title.isEmpty()) title = ChatQuote.without(words).lineSequence().firstOrNull().orEmpty().take(80)
    }

    /** A message of the user's being written anew, in the field. */
    var editing by mutableStateOf<ChatItem.User?>(null)
        private set

    /** What would go back with it, once that's known. */
    var editingBack by mutableStateOf<ChatBack?>(null)
        private set

    /** It can't be done in this chat: it was the first one, or the chat was compacted since. */
    var editingElsewhere by mutableStateOf(false)
        private set

    /** Whether the files go back with it. */
    var editingFiles by mutableStateOf(true)

    /** Where the chat goes on from, instead of its end. */
    private var resumeAt: String? = null

    /** What was in the field before that, and is again after it. */
    private var aside: Pair<String, List<String>>? = null

    /** The user's own words that aren't sent, whatever is in the field meanwhile. */
    internal val unsaid get() = aside ?: (written() to files.toList())

    fun edit(item: ChatItem.User) {
        if (busy || item.uuid.isEmpty()) return
        // Not said yet.
        if (held.any { it.uuid == item.uuid }) return stopWaiting()
        if (editing == null) aside = written() to files.toList()
        editing = item
        editingBack = null
        editingElsewhere = item.after == null
        if (item.after != null) compactedSince(item.after) { if (editing === item) editingElsewhere = it }
        editingFiles = true
        filesSince(item, ask = changes(items.dropWhile { it.key != item.key }).isNotEmpty()) { if (editing === item) editingBack = it }
        quote = item.quote
        draft.edit {
            replace(0, length, item.text)
            placeCursorAtEnd()
        }
        files.clear()
        files += item.files
    }

    fun stopEditing() {
        editing = null
        editingBack = null
        val (words, with) = aside ?: ("" to emptyList())
        aside = null
        rewrite(words)
        files.clear()
        files += with
    }

    private fun compactedSince(
        uuid: String,
        then: (Boolean) -> Unit,
    ) {
        val id = id ?: return then(false)
        thread(name = "chat-compacted", isDaemon = true) {
            val compacted = runCatching { store.transcript(id)?.let { ChatThread.compactedSince(it, uuid) } }.getOrNull() == true
            main.post { then(compacted) }
        }
    }

    /** As if what's after [old] hadn't been: Claude goes on from before it, in the same chat. Where that can't be, in a new one. */
    private fun writeAnew(
        old: ChatItem.User,
        message: String,
    ) {
        if (busy) return
        val after = old.after
        val back = editingBack
        stopEditing()

        fun go(note: (ChatSession) -> Unit = {}) {
            if (after == null) return store.beginAnew(this, message, note)
            compactedSince(after) { compacted ->
                // Or something else was said meanwhile.
                if (compacted || busy) return@compactedSince store.branchAnew(this, old, message, note)
                end()
                val from = items.indexOfFirst { it.key == old.key }
                if (from >= 0) items.removeRange(from, items.size)
                note(this)
                talk.lastAssistant = after
                resumeAt = after
                say(message)
            }
        }
        if (editingFiles && back != null && back.count > 0) bringBack(old, back, back.usual) { count, token -> go { it.noteFilesBack(count, token) } } else go()
    }

    /** With Claude running, started if it isn't. */
    private fun withClaude(
        cant: () -> Unit,
        then: () -> Unit,
    ) {
        val id = id
        if (process != null) return then()
        if (id == null || waiting != null) return cant()
        thread(name = "chat-take", isDaemon = true) {
            store.closeElsewhere(id)
            main.post {
                if (process != null || start()) then() else cant()
                scheduleIdle()
            }
        }
    }

    /** The messages from [item] on: what was done for any of them goes. */
    private fun messagesFrom(item: ChatItem.User) = items.dropWhile { it.key != item.key }.filterIsInstance<ChatItem.User>().mapTo(HashSet()) { it.uuid }

    /** What going back to before [item] would do to files; null if that can't be known. */
    fun filesSince(
        item: ChatItem.User,
        ask: Boolean = true,
        then: (ChatBack?) -> Unit,
    ) {
        val messages = messagesFrom(item)
        store.undo.since(messages, store.elsewhere.isNotEmpty()) { found, whole ->
            val rows = ChatUndo.grouped(found)
            if (whole || !ask) return@since then(ChatBack(rows, emptyList(), named(item)))
            // Said before the launcher kept files, or in another window: Claude Code knows of its own edits.
            withClaude({ then(ChatBack(rows, emptyList(), named(item)).takeIf { rows.isNotEmpty() }) }) {
                request(json("subtype" to "rewind_files", "user_message_id" to item.uuid, "dry_run" to true)) { answer ->
                    val list = answer?.takeIf { it.optBoolean("canRewind") }?.optJSONArray("filesChanged")?.let { l -> (0 until l.length()).map(l::optString) }
                    then(if (list == null && rows.isEmpty()) null else ChatBack(rows, list.orEmpty().filter { path -> found.none { it.path == path } }, named(item)))
                }
            }
        }
    }

    /** Names of files this chat spoke of in its work, to tell its own from another's. */
    private fun named(item: ChatItem.User) = named(items.dropWhile { it.key != item.key })

    private fun named(items: List<ChatItem>): (String) -> Boolean = namedIn(items)

    /** Sees to [made] for one message. */
    fun lookAtMade(uuid: String) {
        val turn = turns(items.toList()).firstOrNull { (it.first() as? ChatItem.User)?.uuid == uuid } ?: return
        store.undo.did(setOf(uuid), named(turn)) { found, known, brought -> if (uuid in known) made[uuid] = and(found, changes(turn), brought) else made -= uuid }
    }

    /**
     * Files changed in all of the chat, and the messages they were changed for. A long one takes a while to read: those
     * of its end, which is there already, come first, and then all of them, which the last word says.
     */
    fun allMade(then: (List<FileChange>, Set<String>, Boolean) -> Unit) {
        if (hasEarlier && !loading) madeSoFar { list, messages -> then(list, messages, false) }
        loadAll { madeSoFar { list, messages -> then(list, messages, true) } }
    }

    private fun madeSoFar(then: (List<FileChange>, Set<String>) -> Unit) {
        val turns = turns(items.toList())
        val messages = turns.mapNotNullTo(HashSet()) { (it.first() as? ChatItem.User)?.uuid?.ifEmpty { null } }
        store.undo.did(
            messages,
            named(turns.flatten()),
            { found, known, brought ->
                val (seen, unseen) = turns.partition { (it.first() as? ChatItem.User)?.uuid in known }
                val here = and(found, changes(seen.flatten()), brought).associateBy { it.path }
                // Before the launcher kept files, or in another window.
                val older = changes(unseen.flatten()).associateBy { it.path }
                val both = older.map { (path, old) -> here[path]?.let { it.copy(edits = old.edits + it.edits, added = old.added + it.added, removed = old.removed + it.removed) } ?: old }
                both + here.values.filter { it.path !in older }
            },
        ) { then(it, messages) }
    }

    /** With what Claude's tools did where [ChatUndo] doesn't look, or to what had only just been [brought]. */
    private fun and(
        found: List<FileChange>,
        byTools: List<FileChange>,
        brought: Set<String>,
    ): List<FileChange> {
        val paths = found.mapTo(HashSet()) { it.path }
        return found + byTools.filter { it.path !in paths && (it.path in brought || !store.undo.holds(it.path)) }
    }

    /** One file as it was before [messages]. [then] gets what takes that back, or null when it didn't work. */
    fun fileBack(
        messages: Set<String>,
        path: String,
        then: (String?) -> Unit,
    ) = store.undo.back(messages, setOf(path), store.elsewhere.isNotEmpty()) { count, token ->
        if (count > 0) noteFilesBack(1, token)
        then(token.takeIf { count > 0 })
    }

    fun undoBack(token: String) {
        items.firstOrNull { it is ChatItem.Note && it.undo == token }?.let { undoBack(it as ChatItem.Note) }
    }

    fun bringBack(
        item: ChatItem.User,
        back: ChatBack,
        rows: Set<String>,
        then: (Int, String) -> Unit,
    ) {
        val paths = back.files.filter { it.first.path in rows }.flatMapTo(HashSet()) { it.second }
        val claudes: ((() -> Unit) -> Unit)? =
            if (back.edited.isEmpty()) {
                null
            } else {
                { done -> withClaude(done) { request(json("subtype" to "rewind_files", "user_message_id" to item.uuid)) { done() } } }
            }
        store.undo.back(messagesFrom(item), paths, store.elsewhere.isNotEmpty(), claudes) { _, token -> then(rows.size + back.edited.size, token) }
    }

    fun noteFilesBack(
        count: Int,
        token: String,
    ) = talk.note(context.resources.getQuantityString(R.plurals.chat_files_back, count, count), undo = token)

    /** As they were before they went back. */
    fun undoBack(note: ChatItem.Note) {
        val token = note.undo ?: return
        items.indexOfFirst { it.key == note.key }.takeIf { it >= 0 }?.let { items[it] = note.copy(undo = null) }
        store.undo.since(setOf(token), false) { found, _ ->
            store.undo.back(setOf(token), found.mapTo(HashSet()) { it.path }, false) { count, _ ->
                talk.note(words(if (count > 0) R.string.chat_files_back_undone else R.string.chat_files_back_none))
            }
        }
    }

    /** Fork: its last turn was cut off with the launcher or Claude's end, and Claude hasn't been told yet. */
    internal var cutOff = false

    fun goOn() {
        if (canHold && (id != null || held.isNotEmpty() || returned != null) && store.net.none()) return goOnLater()
        if (held.isNotEmpty()) return sayHeld()
        val back = takeReturned()
        if (back == null) {
            // In a new one there's nothing to go on with.
            if (id != null || from != null) say(goOnWords(context, R.string.chat_continue_message, behindLost), own = false)
        } else {
            if (say(back)) nameBy(back) else putBack(emptyList(), back)
            store.keepDrafts()
        }
    }

    /** What was in the background when Claude was cut off: it isn't told of that by itself. */
    private var behindLost = ""

    /** What Claude hadn't read and is in the field again; what was written besides stays there. */
    private fun takeReturned(): String? {
        val back = returned ?: return null
        val text = back.substringBefore(ChatThread.FILES_MARK)
        val now = written()
        returned = null
        // The user has changed it since.
        if (!now.startsWith(text)) {
            if (draft.text.isBlank() && files.isEmpty()) return null
            return withFiles(now.trim(), files).also {
                rewrite("")
                files.clear()
            }
        }
        rewrite(now.removePrefix(text).trimStart())
        files.removeAll(filesOf(back).toSet())
        return back
    }

    private fun sayHeld() {
        for (words in takeHeld()) if (say(words)) nameBy(words) else putBack(emptyList(), words)
        store.keepDrafts()
    }

    /** A place to go on from that's only known here would be lost with the launcher. */
    private val canHold get() = !busy && waiting == null && from == null && resumeAt == null && (plan == null || id != null)

    /** [own]: the user's words, rather than the app's. */
    private fun say(
        text: String,
        run: ChatSchedule.RunOf? = null,
        own: Boolean = true,
    ): Boolean {
        if (own && run == null && canHold && store.net.none()) {
            hold(ChatQueued(UUID.randomUUID().toString(), text))
            returned = null
            suggest(null)
            said++
            store.net.wait(this)
            return true
        }
        // What was said before it goes before it.
        if (held.isNotEmpty() && !store.net.absent) sayHeld()
        val id = id
        val closing = waiting
        if (process == null && closing == null && id == null && from == null && !start()) return false
        flush()
        store.reader.stop()
        // It goes on now.
        id?.let(store.schedule::dropGoOn)
        if (held.isEmpty()) store.net.drop(netKey)
        if (asks.isEmpty()) id?.let(store::past)
        netTries = -1
        behindLost = ""
        // Fork: Claude isn't told by itself that its last turn was cut off; the first words after say so, unseen.
        val message = ChatQueued(UUID.randomUUID().toString(), if (cutOff && !text.startsWith(words(R.string.chat_updated_message))) CUT_WORDS + text else text)
        cutOff = false
        if (busy) {
            queued += message
            store.keepUnread(this)
            if (run != null) toRun[message.uuid] = run
        } else {
            if (run != null) atRuns += run
            startedAt = System.currentTimeMillis()
            doing = ChatDoing.Waiting
            answered = false
            woken = false
            talk.user(text, message.uuid)
            unheard = message.takeIf { own }
            store.keepUnread(this)
        }
        returned = null
        busy = true
        busyElsewhere = false
        runningOn = null
        suggest(null)
        said++
        store.working(this, true)
        main.removeCallbacks(idle)
        when {
            process != null -> tell(message)
            closing != null -> closing += message
            from != null -> branchOff(message)
            id != null -> takeOver(id, message)
        }
        return true
    }

    /** Said while the one before them is still held up; null when none is. */
    private var behindFirst: ArrayList<ChatQueued>? = null

    private fun tell(message: ChatQueued) {
        val p = process

        fun send(one: ChatQueued) {
            if (process !== p) return
            val device = device
            val files = filesOf(one.message)
            if (device == null || files.isEmpty()) return write(json("type" to "user", "uuid" to one.uuid, "message" to json("role" to "user", "content" to one.message)))
            // Fork: files given to a chat on another computer go there first, and are named as they are there.
            thread(name = "chat-put", isDaemon = true) {
                val there = store.devices.put(device, files)
                val text = files.foldIndexed(one.message) { i, words, path -> there[i]?.let { words.replace(path, it) } ?: words }
                main.post { if (process === p) write(json("type" to "user", "uuid" to one.uuid, "message" to json("role" to "user", "content" to text))) }
            }
        }
        // What's read later is looked at when it's read.
        if (queued.any { it.uuid == message.uuid }) {
            // Fork: or Claude would read the second one first.
            behindFirst?.add(message) ?: send(message)
            return
        }
        val later = ArrayList<ChatQueued>()
        behindFirst = later
        store.undo.begin(this, message.uuid, store.elsewhere.isNotEmpty()) {
            send(message)
            if (behindFirst === later) behindFirst = null
            later.forEach(::send)
        }
    }

    /** Claude has read it. */
    private fun heard(uuid: String) {
        if (unheard?.uuid == uuid) gotIt()
        val message = queued.firstOrNull { it.uuid == uuid } ?: return
        woken = false
        flush()
        queued -= message
        store.keepUnread(this)
        toRun.remove(uuid)?.let { atRuns += it }
        talk.dropEmpty()
        talk.user(message.message, message.uuid)
        store.undo.begin(this, uuid, store.elsewhere.isNotEmpty())
    }

    /** Claude Code's own way to do it knows only places since the chat was compacted, and leaves what was before that behind. */
    private fun branchOff(message: ChatQueued) {
        val old = from ?: return
        val last = resumeAt
        val closing = arrayListOf(message)
        waiting = closing
        thread(name = "chat-branch", isDaemon = true) {
            val made = runCatching { store.copyUpTo(old, last, title) }.onFailure { Log.w(TAG, "can't branch the chat", it) }
            main.post {
                made.onSuccess {
                    id = it
                    from = null
                    resumeAt = null
                    fresh = false
                    store.keepOptions(this)
                }
                if (waiting !== closing) return@post
                waiting = null
                if (made.isSuccess && start()) {
                    store.working(this, true)
                    closing.forEach(::tell)
                } else {
                    made.onFailure { talk.note(words(R.string.chat_cant_start, it.message.orEmpty()), error = true) }
                    notBegun()
                }
            }
        }
    }

    /** Two Claudes in one chat would write over each other's turns, so the other window's ends and this one goes on. */
    private fun takeOver(
        id: String,
        message: ChatQueued,
    ) {
        val closing = arrayListOf(message)
        waiting = closing
        thread(name = "chat-take", isDaemon = true) {
            store.closeElsewhere(id)
            main.post {
                if (waiting !== closing) return@post
                waiting = null
                if (start()) closing.forEach(::tell) else notBegun()
            }
        }
    }

    /** Claude isn't there for what was said. */
    private fun notBegun(how: ChatSchedule.Run.How = ChatSchedule.Run.How.Failed) {
        busy = false
        store.working(this, false)
        val why = if (how == ChatSchedule.Run.How.Failed) lastNote() else ""
        ran(how, why, waiting = true)
        takeAllBack()
    }

    /** All that Claude hasn't read. */
    private fun takeAllBack() {
        val first = takeUnheard()
        val later = queued.toList()
        queued.clear()
        for (message in later) toRun.remove(message.uuid)?.let { store.schedule.ended(it, ChatSchedule.Run.How.Stopped, "", id) }
        putBack(later.map { it.message }, first)
        store.keepDrafts()
    }

    /** [all]: what waits to be read goes back to the field, or Claude would begin with that at once. */
    fun stop(all: Boolean = true) {
        if (waiting != null) {
            waiting = null
            val back = unheard != null
            notBegun(ChatSchedule.Run.How.Stopped)
            if (!back) talk.note(words(R.string.chat_stopped))
            return
        }
        val p = process ?: return
        if (!busy || stopping) return
        stopping = true
        asks.clear()
        id?.let(store::past)
        // It hasn't begun: asked to stop, it would first read the message, and then work on it.
        if (unheard != null) return end()
        // The last first: each goes before what's in the field.
        if (all) queued.toList().asReversed().forEach(::takeBack)
        request(json("subtype" to "interrupt"))
        main.postDelayed({ if (process === p && stopping) end() }, STOP_MS)
    }

    /** Lets it carry out its plan, in [mode] from there on. */
    fun begin(
        ask: ChatAsk,
        mode: ChatMode,
    ) = respond(ask, json("behavior" to "allow", "updatedInput" to ask.input, "updatedPermissions" to JSONArray().put(json("type" to "setMode", "mode" to mode.flag, "destination" to "session"))))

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

    fun deny(
        ask: ChatAsk,
        instead: String = "",
    ) {
        val said = instead.trim()
        val message =
            when {
                said.isEmpty() && ask.questions.isNotEmpty() -> "The user skipped this without answering. Don't ask it again now. That's no yes to anything that can't be undone or that others see. Go on as far as you can without the answer, choose what's easy to change later, and say what you assumed."
                said.isEmpty() -> "The user said no to this. Don't do it another way: say what you'd do instead, or ask."
                ask.tool == "ExitPlanMode" -> "The user wants the plan changed: $said"
                else -> "The user said no to this, and: $said"
            }
        respond(ask, json("behavior" to "deny", "message" to message))
    }

    /** From a notification, or the schedule: [run] is told how it ends. */
    internal fun sendWords(
        text: String,
        run: ChatSchedule.RunOf? = null,
    ) {
        if (text.isBlank()) return
        val own = listOf(R.string.chat_continue_message, R.string.chat_updated_message).none { text.startsWith(words(it)) }
        if (say(text.trim(), run, own)) return store.keepDrafts()
        if (run != null) store.schedule.ended(run, ChatSchedule.Run.How.Failed, lastNote(), id) else if (own) putBack(emptyList(), text.trim())
    }

    /** Claude is at them. */
    private val atRuns = ArrayList<ChatSchedule.RunOf>()

    /** They wait for it to read their message. */
    private val toRun = HashMap<String, ChatSchedule.RunOf>()

    private fun lastNote() = (items.lastOrNull() as? ChatItem.Note)?.text.orEmpty()

    private fun ran(
        how: ChatSchedule.Run.How,
        said: String = "",
        waiting: Boolean = false,
    ) {
        val over = if (waiting) atRuns + toRun.values else atRuns.toList()
        atRuns.clear()
        if (waiting) toRun.clear()
        for (run in over) store.schedule.ended(run, how, said, id)
    }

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
        tellNext()
    }

    /** What its notification is of. Several agents may ask, and a chat has one. */
    private var toldAsk: ChatAsk? = null

    /** Some of what was asked is settled: if that was told of, the next one is, or none. */
    private fun tellNext() {
        if (toldAsk in asks) return
        toldAsk = null
        val next = asks.firstOrNull()
        if (next != null) tellOf(next) else id?.let(store::past)
    }

    /** The user looked at the question and left: it's still there to answer, without a sound. */
    internal fun remind() {
        val ask = asks.firstOrNull() ?: return
        if (id?.let(store::tells) == false) tellOf(ask, silent = true)
    }

    private fun tellOf(
        ask: ChatAsk,
        silent: Boolean = false,
    ) {
        toldAsk = ask
        store.tell(this, if (ask.questions.isNotEmpty()) ChatNotice.What.Question else if (ask.tool == "ExitPlanMode") ChatNotice.What.Plan else ChatNotice.What.Permission, ask = ask, silent = silent)
    }

    /** Nothing of it is there yet. */
    internal fun beginAs(
        options: ChatStore.Options,
        cwd: String,
    ) {
        mode = options.mode
        model = options.model
        effort = options.effort
        who = options.who
        this.cwd = cwd
    }

    fun chooseWho(who: ChatWho) {
        if (who == this.who || id != null || from != null || busy || process != null || items.isNotEmpty()) return
        val usual = store.optionsOf(null, who)
        // What's only to look stays so.
        beginAs(if (topic?.readOnly == true) ChatStore.Options(ChatMode.Plan, usual.model, usual.effort, who) else usual, cwd)
        store.ask(who)
    }

    fun chooseMode(mode: ChatMode) {
        val before = this.mode
        this.mode = mode
        store.keepOptions(this)
        if (process == null || mode == before) return
        request(json("subtype" to "set_permission_mode", "mode" to mode.flag)) {
            // Not every model has each of them, and what's shown is what Claude asks by.
            if (it != null || this.mode != mode) return@request
            this.mode = before
            store.keepOptions(this)
            Toast.makeText(context, words(R.string.chat_mode_refused, words(mode.label)), Toast.LENGTH_LONG).show()
        }
    }

    fun chooseModel(model: String?) {
        this.model = model
        store.keepOptions(this)
        if (process != null) request(json("subtype" to "set_model", "model" to (model ?: "default")))
    }

    fun chooseEffort(effort: String?) {
        this.effort = effort
        store.keepOptions(this)
        // Its own choice can't be asked for while it runs: the next message starts it anew.
        if (effort == null && !busy && asks.isEmpty() && tasks.isEmpty()) end()
        if (process != null && effort != null) request(json("subtype" to "apply_flag_settings", "settings" to json("effortLevel" to effort)))
    }

    /** Claude Code reads it only as it begins: said to a running one it answers that it's done, and it isn't (2.1.358). */
    fun chooseWindow(tokens: Int?) {
        if (tokens == window) return
        window = tokens
        store.keepOptions(this)
        val room = tokens ?: store.roomOf(model)
        if (contextTokens > 0 && room > 0) {
            contextRoom = room
            context100 = (contextTokens * 100L / room).toInt().coerceIn(1, 100)
        }
        beginAnew()
    }

    /** Whether the next message finds it too long for [tokens]: it's compacted before it's answered. */
    fun compactsAt(tokens: Int?): Boolean = tokens != null && contextTokens > tokens - ChatHeld.SPARE

    fun stopTask(task: ChatTask) = request(json("subtype" to "stop_task", "task_id" to task.id))

    /** The command Claude waits for goes on in the background, so it reads this at once. */
    fun readNow(message: ChatQueued) {
        val at = queued.indexOf(message)
        if (at < 0 || process == null) return
        queued[at] = message.copy(urgent = true)
        request(json("subtype" to "background_tasks"))
    }

    /** What's said once the work is stopped. */
    private var afterStop: String? = null
    private var runAfterStop: ChatSchedule.RunOf? = null

    /** For words that change the work at hand: it ends, the command it runs too, and Claude begins from them. */
    fun stopAndSend(message: ChatQueued) {
        request(json("subtype" to "cancel_async_message", "message_uuid" to message.uuid)) { answer ->
            // Read in the meantime, then.
            if (answer?.optBoolean("cancelled") != true || !queued.removeAll { it.uuid == message.uuid }) return@request
            store.keepUnread(this)
            afterStop = message.message
            runAfterStop = toRun.remove(message.uuid)
            if (busy) stop(all = false) else sayAfterStop()
        }
    }

    private fun sayAfterStop() {
        val words = afterStop ?: return
        afterStop = null
        val run = runAfterStop
        runAfterStop = null
        say(words, run)
    }

    /** Back to the field, if Claude hasn't read it yet. */
    fun takeBack(message: ChatQueued) {
        // Claude isn't there yet.
        if (waiting?.removeAll { it.uuid == message.uuid } == true || behindFirst?.removeAll { it.uuid == message.uuid } == true) return tookBack(message)
        request(json("subtype" to "cancel_async_message", "message_uuid" to message.uuid)) { answer ->
            if (answer?.optBoolean("cancelled") == true) tookBack(message)
        }
    }

    private fun tookBack(message: ChatQueued) {
        if (!queued.removeAll { it.uuid == message.uuid }) return
        store.keepUnread(this)
        toRun.remove(message.uuid)?.let { store.schedule.ended(it, ChatSchedule.Run.How.Stopped, "", id) }
        giveBack(listOf(message.message))
    }

    fun compact() {
        say("/compact", own = false)
    }

    /** False while Claude isn't running: the transcript is then the store's to write. */
    internal fun rename(title: String): Boolean {
        this.title = title
        if (process == null) return false
        request(json("subtype" to "rename_session", "title" to title))
        return true
    }

    /** How full the context is, and the plan's limits. */
    fun measure() {
        if (process == null) return
        request(json("subtype" to "get_context_usage")) {
            it ?: return@request
            context100 = it.optInt("percentage", -1)
            contextTokens = it.optInt("totalTokens")
            contextRoom = it.optInt("maxTokens")
            fill = ChatFill.of(it)
            // This chat's own says nothing of the others'.
            if (window == null) store.learnRoom(it.optString("model"), it.optInt("maxTokens"), who)
        }
        request(json("subtype" to "get_usage")) { it?.optJSONObject("rate_limits")?.let { limits -> store.limited(limits, who) } }
    }

    /** Files on their way here: a message waits for them, or the user for none of them. */
    val copying = mutableStateListOf<Any>()

    /** [keep]: what the right to read them lasts as long as. */
    fun attach(
        uris: List<Uri>,
        keep: Any? = null,
    ) {
        val all = uris.map { it to Any() }
        copying.addAll(all.map { it.second })
        thread(name = "chat-attach", isDaemon = true) {
            for ((uri, one) in all) {
                val path = runCatching { store.copyIn(uri) }.onFailure { Log.w(TAG, "can't copy a file", it) }.getOrNull()
                main.post {
                    when {
                        !copying.remove(one) -> path?.let(store::discard)
                        path == null -> Toast.makeText(context, R.string.chat_share_failed, Toast.LENGTH_LONG).show()
                        path !in files -> files += path
                    }
                }
            }
            Reference.reachabilityFence(keep)
        }
    }


    internal fun command(): String {
        val device = device
        val prompt = (if (device == null) PROMPT else devicePrompt(device)) + (if (about == null) "" else "\n\n" + about) + (if (plan == null) "" else ChatPlan.PROMPT + (if (plan.quiet) ChatPlan.QUIET_PROMPT else ""))
        who.run(json("id" to id, "at" to resumeAt, "cwd" to cwd, "mode" to mode.flag, "model" to model, "effort" to effort, "prompt" to prompt))?.let { return "cd ${shellQuote(cwd)} 2>/dev/null || cd; $it" }
        val resume = id?.let { " --resume ${shellQuote(it)}" }.orEmpty() + resumeAt?.let { " --resume-session-at ${shellQuote(it)}" }.orEmpty()
        // Connectors that come after the first message are told of anew at each start, some 15,000 tokens of them: it waits for
        // them, a few seconds that go by as the user writes (warm), and not long for one that doesn't answer.
        val suggests = plan == null && store.suggests
        // Fork: Claude Code stops suggesting once a limit warns; we keep them on until SUGGEST_UNTIL.
        val now = System.currentTimeMillis()
        val roomy = store.limits.none { it.percent >= SUGGEST_UNTIL && (it.resetsAt == 0L || it.resetsAt > now) }
        Log.i(TAG, "starting with suggestions " + if (!suggests) "off" else if (roomy) "forced on" else "as Claude Code decides")
        val claude = "export CLAUDE_CODE_ENABLE_SDK_FILE_CHECKPOINTING=1 CLAUDE_CODE_ENABLE_TODO_TOOLS=1 MCP_CONNECTION_NONBLOCKING=false MCP_TIMEOUT=\${MCP_TIMEOUT:-$CONNECT_MS}" +
            (if (suggests && roomy) " CLAUDE_CODE_ENABLE_PROMPT_SUGGESTION=1" else "") +
            // Not --autocompact: an older one on another computer wouldn't begin with it.
            (window?.let { " CLAUDE_CODE_AUTO_COMPACT_WINDOW=$it" } ?: "") + (if (device == null) "; cd ${shellQuote(cwd)} 2>/dev/null || cd" else "") + "; exec claude -p --input-format stream-json --output-format stream-json --verbose " +
            "--include-partial-messages --replay-user-messages --thinking-display summarized " +
            "--permission-prompt-tool stdio --permission-mode ${mode.flag} " +
            (model?.let { "--model ${shellQuote(it)} " } ?: "") + (effort?.let { "--effort ${shellQuote(it)} " } ?: "") +
            "--append-system-prompt ${shellQuote(prompt)} --allowedTools Read,Glob,Grep${if (topic?.readOnly == true) "" else ",WebSearch"}" +
            (if (suggests) " --prompt-suggestions true" else "") + resume
        return if (device == null) claude else store.devices.command(device, cwd, claude, vpnAsked)
    }

    /** Fork: there the phone's folders aren't, and files are shown by fetching them. */
    private fun devicePrompt(device: ChatDevice) =
        "You run on the user's computer \"${device.name}\" over ssh; the user reads your replies in a chat app on their phone, not at this computer. " +
            "The screen is narrow: keep tables to two or three short columns and code lines short where you can. It also shows the description of each " +
            "command and task you run: write those in the user's language. A picture on a line of its own, ![what it is](/full/path.png), is fetched to the " +
            "phone and shown, as long as it's in ${device.home}; files the user sends are copied to ${device.home}/Downloads/Omarchat. The user is away " +
            "from this computer: what's to be done at it by hand, say so plainly."

    private var warming = false
    private var warmedAt = 0L

    private val canWarm get() = process == null && waiting == null && from == null && resumeAt == null && editing == null && !busy && !busyElsewhere && !store.net.absent

    /** The user begins to write: Claude is there by the time they send it, or ends as after any pause. */
    fun warm() {
        // Fork: one updated since it began begins anew.
        if (who == ChatWho.Claude) store.askClaude()
        val id = id ?: return
        // Not at each letter, if it can't be.
        if (warming || !canWarm || System.currentTimeMillis() - warmedAt < WARM_EVERY) return
        warming = true
        warmedAt = System.currentTimeMillis()
        thread(name = "chat-warm", isDaemon = true) {
            // One of its other windows may have it: that's only closed for a message.
            val free = runCatching { store.heldElsewhere(id) == null }.getOrDefault(false)
            main.post {
                warming = false
                if (free && canWarm && start(quietly = true)) scheduleIdle()
            }
        }
    }

    private fun start(quietly: Boolean = false): Boolean {
        vpnAsked = device?.let(store.devices::wantVpn) == true
        val p =
            runCatching { proot.process(command()).redirectErrorStream(false).start() }.getOrElse {
                if (!quietly) talk.note(words(R.string.chat_cant_start, it.message.orEmpty()), error = true)
                return false
            }
        process = p
        outdated = false
        complaints.clear()
        pending.clear()
        answers.clear()
        tasks.clear()
        begun.clear()
        behindFirst = null
        ended.clear()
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
        request(json("subtype" to "initialize")) { it?.let { init -> store.learned(init, who) } }
        return true
    }

    private fun request(
        request: JSONObject,
        then: ((JSONObject?) -> Unit)? = null,
    ) {
        val id = "chat${++requests}"
        if (then != null) answers[id] = then
        write(json("type" to "control_request", "request_id" to id, "request" to request))
    }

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

    internal fun read(ev: JSONObject) {
        when (ev.optString("type")) {
            "system" -> system(ev)
            "stream_event" -> if (ev.isNull("parent_tool_use_id")) ev.optJSONObject("event")?.let(::stream)
            "assistant" ->
                if (ev.isNull("parent_tool_use_id")) {
                    flush()
                    if (!ev.optBoolean("is_api_error_message")) {
                        if (retrying) talk.takeBack()
                        talk.whole()
                        retry = null
                    }
                    talk.lastAssistant = ev.optString("uuid").ifEmpty { talk.lastAssistant }
                    for (block in ev.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                        when (block.optString("type")) {
                            "tool_use" -> {
                                doing = ChatDoing.Tool
                                talk.tool(block.optString("id"), block.optString("name"), block.optJSONObject("input") ?: JSONObject(), System.currentTimeMillis())
                            }
                            // Claude Code's own words, such as an error's, aren't streamed.
                            "text" ->
                                if (ev.optString("error") == "rate_limit") {
                                    refused = block.optString("text")
                                } else if (ev.optBoolean("is_api_error_message")) {
                                    failed = block.optString("text")
                                } else if (!streamed) {
                                    talk.newText()
                                    talk.text(block.optString("text"))
                                    answered = true
                                }
                        }
                    }
                } else {
                    val call = ev.optString("parent_tool_use_id")
                    val last = ev.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty().lastOrNull { it.optString("type") == "tool_use" }
                    if (last?.optString("name") == ChatThread.HANDBACK) {
                        talk.agent({ it.id == call }) { it.copy(said = reportStart(last.optJSONObject("input")?.optString("message").orEmpty())) }
                    } else if (last != null) talk.agent({ it.id == call }) { it.copy(act = chatAct(last.optString("name"), last.optJSONObject("input") ?: JSONObject())) }
                }
            "user" ->
                if (ev.optBoolean("isReplay")) {
                    heard(ev.optString("uuid"))
                } else if (ev.isNull("parent_tool_use_id")) {
                    flush()
                    doing = ChatDoing.Waiting
                    for (block in ev.optJSONObject("message")?.optJSONArray("content")?.objects().orEmpty()) {
                        if (block.optString("type") == "tool_result") talk.result(block.optString("tool_use_id"), ChatThread.resultText(block.opt("content")), block.optBoolean("is_error"))
                    }
                }
            "rate_limit_event" ->
                ev.optJSONObject("rate_limit_info")?.let {
                    refusedUntil = if (it.optString("status") == "rejected" && !it.optBoolean("isUsingOverage")) it.optLong("resetsAt") * 1000 else 0
                    refusedFor = it.optString("rateLimitType")
                }
            "result" -> done(ev)
            // After what the user needs to do nothing about, there's nothing for them to say.
            "prompt_suggestion" -> {
                val words = ev.optString("suggestion").trim()
                // Fork: why one isn't shown is in logcat (`ekran adb logcat -s chat`); none there means Claude Code sent none.
                Log.i(TAG, "suggestion of ${words.length} chars" + if (words.isEmpty()) ", empty" else if (busy) ", busy" else if (saidQuietly) ", after a quiet reply" else ", shown")
                words.takeIf { it.isNotEmpty() && !busy && !saidQuietly }?.let(::suggest)
            }
            "control_request" -> ask(ev)
            "control_response" ->
                ev.optJSONObject("response")?.let { r ->
                    answers.remove(r.optString("request_id"))?.invoke(if (r.optString("subtype") == "success") r.optJSONObject("response") ?: JSONObject() else null)
                }
            "control_cancel_request" -> if (asks.removeAll { it.id == ev.optString("request_id") }) tellNext()
        }
    }

    private fun system(ev: JSONObject) {
        // It changes by itself too, when a plan is agreed to.
        ChatMode.entries.firstOrNull { it.flag == ev.optString("permissionMode") }?.takeIf { it != mode }?.let {
            mode = it
            store.keepOptions(this)
        }
        when (ev.optString("subtype")) {
            "init" -> {
                ev.optString("session_id").takeIf { it.isNotEmpty() && it != id }?.let {
                    id = it
                    store.keepOptions(this)
                    if (plan != null) {
                        store.schedule.began(plan, it)
                        rename(title)
                    }
                    if (busy) store.working(this, true)
                    store.refresh()
                }
                if (who == ChatWho.Claude) store.links.heard(ev.optJSONArray("mcp_servers"))
            }
            "api_retry" -> {
                gotIt()
                // What came so far stays to be read until it's said again, and may then come whole instead of bit by bit.
                flush()
                talk.dropEmpty()
                streamed = false
                doing = ChatDoing.Waiting
                retry = ChatTrouble.again(ev)
            }
            // What's said is written down as Claude's server is asked.
            "status" -> if (ev.optString("status") == "requesting") {
                val asked = ev.optJSONArray("user_message_uuids")
                if (asked == null || (0 until asked.length()).any { asked.optString(it) == unheard?.uuid }) gotIt()
            } else if (ev.optString("status") == "compacting") doing = ChatDoing.Compacting else if (doing == ChatDoing.Compacting) doing = ChatDoing.Waiting
            "compact_boundary" -> talk.note(words(R.string.chat_compacted))
            "task_started" -> {
                begun[ev.optString("task_id")] = System.currentTimeMillis()
                if (ev.optString("task_type") == "local_agent") {
                    val call = ev.optString("tool_use_id")
                    talk.agent({ it.id == call }) { it.copy(id = ev.optString("task_id"), how = null, ended = 0, behind = ev.optBoolean("is_backgrounded")) }
                }
            }
            "task_progress" -> {
                val call = ev.optString("tool_use_id")
                talk.agent({ it.id == call }) { it.copy(tools = maxOf(it.tools, ev.optJSONObject("usage")?.optInt("tool_uses") ?: 0)) }
            }
            "task_notification" -> {
                val usage = ev.optJSONObject("usage")
                val told = ChatEnded.of(ev.optString("task_id"), ev.optString("status"), ev.optString("summary"))
                val one = told.copy(about = told.about.ifEmpty { ev.optString("description").ifEmpty { nameOf(items, told.id) } }, tools = usage?.optInt("tool_uses") ?: 0, took = usage?.optLong("duration_ms") ?: 0)
                val report = ev.optBoolean("summary_is_report") || one.how != ChatEnded.How.Stopped && one.how != ChatEnded.How.Lost && agentStep(one.id) != null
                val over = if (report) one.copy(said = reportStart(ev.optString("summary").takeUnless { it.startsWith(ChatEnded.HANDED) }.orEmpty()), about = tasks.firstOrNull { it.id == one.id }?.about ?: one.about) else one
                val agent = talk.agent({ it.agent?.id == one.id }) { it.ended(over, System.currentTimeMillis()) }
                // One Claude waited for is no news.
                if (agent == null || agent.behind) ended += over.copy(about = agent?.about ?: over.about, said = over.said.ifEmpty { agent?.said.orEmpty() })
            }
            "background_tasks_changed" -> {
                val now = System.currentTimeMillis()
                tasks.clear()
                tasks += ev.optJSONArray("tasks")?.objects().orEmpty().map { ChatTask(it.optString("task_id"), it.optString("description"), begun.getOrPut(it.optString("task_id")) { now }) }
                store.behind(this)
                if (!busy && tasks.isEmpty()) store.undo.end(this, store.elsewhere.isNotEmpty())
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
                    woken = true
                    (items.lastOrNull { it is ChatItem.User } as? ChatItem.User)?.let { store.undo.begin(this, it.uuid, store.elsewhere.isNotEmpty()) }
                    store.working(this, true)
                    startedAt = System.currentTimeMillis()
                    talk.woke(ended.toList())
                }
                // Or it has read of them by now.
                ended.clear()
                if (retrying) talk.takeBack()
                talk.whole()
                retry = null
                streamed = false
                doing = ChatDoing.Waiting
                main.removeCallbacks(idle)
            }
            "content_block_start" ->
                when (e.optJSONObject("content_block")?.optString("type")) {
                    "text" -> {
                        flush()
                        talk.newText()
                        doing = ChatDoing.Writing
                    }
                    "thinking", "redacted_thinking" -> {
                        flush()
                        talk.newThought(System.currentTimeMillis())
                        doing = ChatDoing.Thinking
                    }
                    "tool_use" -> {
                        flush()
                        doing = ChatDoing.Writing
                    }
                }
            "content_block_delta" -> {
                val delta = e.optJSONObject("delta") ?: return
                val thought = delta.optString("type") == "thinking_delta"
                if (!thought && delta.optString("type") != "text_delta") return
                if (!thought) {
                    streamed = true
                    answered = true
                }
                if (pendingThought != thought) flush()
                pendingThought = thought
                if (pending.isEmpty()) main.postDelayed(flushing, FLUSH_MS)
                pending.append(delta.optString(if (thought) "thinking" else "text"))
            }
        }
    }

    private val flushing = Runnable { flush() }

    /** Words come many times a frame: shown together, the reply is laid out again once. */
    private fun flush() {
        main.removeCallbacks(flushing)
        if (pending.isEmpty()) return
        if (pendingThought) talk.thought(pending.toString()) else talk.text(pending.toString())
        pending.clear()
    }

    /** By the message they were made for. */
    private val toldFiles = HashSet<Pair<String, String>>()

    /** When what's in the background began. */
    private val begun = HashMap<String, Long>()

    /** Claude is at work by itself, because of that, and not of the user's words. */
    private var woken = false

    /** In the background, and Claude goes on because of it next. */
    private val ended = ArrayList<ChatEnded>()

    /** Claude Code's words on a limit that's used up, and what it knows of it. */
    private var refused: String? = null

    /** Its words on why its server gave no answer. */
    private var failed: String? = null
    private var refusedUntil = 0L
    private var refusedFor = ""

    /** A note with Claude Code's words on it says when it goes on instead, if that's known. */
    private fun explainLimit() {
        val note = items.lastOrNull() as? ChatItem.Note ?: return
        if (!note.error || !note.text.startsWith("You've hit your ")) return
        ofFree(note)?.let {
            items[items.lastIndex] = it
            return
        }
        val now = System.currentTimeMillis()
        // Said again only when it changes, and not in a chat that's just opened.
        val full = store.limitsOf(who).filter { it.percent >= 100 && it.resetsAt > now }.maxByOrNull { it.resetsAt }
        val until = if (refusedUntil > now) refusedUntil else full?.resetsAt ?: return
        val name = if (refusedUntil <= now) full!!.label else if (refusedFor == "five_hour") R.string.chat_limit_5h else if (refusedFor.startsWith("seven_day")) R.string.chat_limit_7d else R.string.chat_limit_any
        items[items.lastIndex] = note.copy(text = words(R.string.chat_limit_out, words(name), soon(context, until)), until = until)
    }

    private fun done(ev: JSONObject) {
        // Fork: what was said there comes here, for the list and to read again.
        device?.let { d -> id?.let { store.devices.sync(d, it) } }
        flush()
        val limit = refused
        refused = null
        val trouble = failed
        failed = null
        // It came to nothing before it was read, such as when the chat isn't there to go on with.
        val unread = ev.optBoolean("is_error") && unheard != null && !stopping
        if (!unread) gotIt()
        val said = if (ev.isNull("result")) "" else ev.optString("result")
        val wasStopped = stopping
        busy = false
        store.working(this, false)
        stopping = false
        retry = null
        // An agent in the background goes on, and waits for its answer. Claude Code takes back what nobody waits for.
        if (asks.removeAll { ask -> ask.agentId.isEmpty() }) tellNext()
        when {
            wasStopped -> talk.note(words(R.string.chat_stopped))
            limit != null -> {
                talk.note(limit, error = true, canContinue = true)
                explainLimit()
            }
            ev.optBoolean("is_error") ->
                // Also when there's half an answer: the rest isn't coming by itself.
                if (!answered || trouble != null) {
                    val why = trouble ?: said.ifEmpty { ev.optJSONArray("errors")?.optString(0).orEmpty() }.ifEmpty { ev.optString("subtype") }
                    talk.note(inWords(why) + if (unread) "\n\n" + words(R.string.chat_unheard) else "", error = true, canContinue = true)
                }
            // A command such as /context answers only here.
            !answered && said.isNotBlank() -> {
                talk.newText()
                talk.text(said)
            }
        }
        answered = false
        when {
            wasStopped -> ran(ChatSchedule.Run.How.Stopped)
            limit != null || ev.optBoolean("is_error") -> ran(ChatSchedule.Run.How.Failed, lastNote().ifEmpty { said })
            else -> ran(if (said.trimStart().startsWith(ChatPlan.QUIET)) ChatSchedule.Run.How.Quiet else ChatSchedule.Run.How.Done, said)
        }
        if (unread) takeAllBack()
        // It went on with the connection, and that's gone again; or it's the first time, and the user wants it so.
        val first = netTries < 0
        val left = if (!first) netTries else if (store.goesOnByNet && plan == null) ChatNet.TRIES else 0
        netTries = -1
        val waitsOn = left > 0 && !wasStopped && trouble != null && ChatTrouble.of(trouble) == ChatTrouble.Net && canHold
        if (waitsOn) waitForNet(left)
        talk.dropEmpty()
        talk.dropWoke()
        if (tasks.isEmpty()) store.undo.end(this, store.elsewhere.isNotEmpty()) else store.undo.pause(this, store.elsewhere.isNotEmpty())
        measure()
        val hushed = hush && !ev.optBoolean("is_error")
        hush = false
        // Claude had nothing to say of what ended in the background.
        val nothing = woken && !ev.optBoolean("is_error") && (said.isBlank() || said.trim() == ChatThread.NOTHING)
        // More of that is still at work, and the last of it is what's waited for. A server left running isn't.
        val partly = woken && tasks.any { System.currentTimeMillis() - it.at < SOON_MS }
        // With a network there, and no way to Claude, it may take the user to make one.
        val waitsSilently = waitsOn && !(first && !store.net.none())
        if (!wasStopped && !hushed && !waitsSilently && !nothing && !said.trimStart().startsWith(ChatPlan.QUIET)) {
            val note = items.lastOrNull() as? ChatItem.Note
            when {
                limit != null -> store.tell(this, ChatNotice.What.Limit, note?.text ?: limit, until = note?.until ?: 0)
                ev.optBoolean("is_error") -> store.tell(this, ChatNotice.What.Cut, note?.text ?: said)
                // What it waits for matters more, and there's one notification.
                asks.isNotEmpty() -> Unit
                else -> {
                    store.tell(this, ChatNotice.What.Done, said, silent = partly)
                    tellFiles(said)
                }
            }
        }
        store.refresh()
        scheduleIdle()
        // Signed in again, it's another Claude that knows of it.
        if ((outdated && queued.isEmpty() || trouble != null && ChatTrouble.of(trouble) == ChatTrouble.Login) && tasks.isEmpty()) end()
        sayAfterStop()
    }

    /** What it made for the user is known once the files have been looked at. */
    private fun tellFiles(said: String) {
        val id = id?.takeIf(store::tells) ?: return
        val turn = turns(items.toList()).lastOrNull() ?: return
        val uuid = (turn.first() as? ChatItem.User)?.uuid.orEmpty()
        val parts = parts(turn)
        val sent = given(parts.last()) + picturesIn(said)
        // It was told of them with an answer before this one.
        val before = shownIn(parts.dropLast(1).flatten())
        store.undo.did(setOf(uuid), named(turn)) { found, known, brought ->
            val made = if (uuid in known) createdFor(and(found, changes(turn), brought)).filter { it !in before && uuid to it !in toldFiles } else emptyList()
            toldFiles += made.map { uuid to it }
            store.tellFiles(id, sent + made)
        }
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
                input.optJSONArray("questions")?.objects().orEmpty().map(ChatQuestion::of)
            }
        val agent = req.optString("agent_id")
        // Nothing is agreed to unseen.
        val whole = toolDetail(tool, input, asked = true)
        val detail = whole.take(ASKED)
        val ask = ChatAsk(requestId, chatAct(tool, input), tool, detail, questions, input, req.optJSONArray("permission_suggestions") ?: JSONArray(), agentStep(agent)?.agent?.about, agent, whole.length - detail.length)
        asks += ask
        tellOf(ask)
    }

    /** By its own id, or its call's. */
    internal fun agentStep(id: String): ChatStep? {
        if (id.isEmpty()) return null
        for (i in items.indices.reversed()) (items[i] as? ChatItem.Tools)?.takeIf { it.ofAgents }?.steps?.firstOrNull { it.id == id || it.agent?.id == id }?.let { return it }
        return null
    }

    internal fun atWork(step: ChatStep): Boolean {
        val agent = step.agent ?: return false
        if (agent.id.isNotEmpty() && tasks.any { it.id == agent.id }) return true
        return agent.how == null && (busyElsewhere || busy && step.result == null && agent.began >= startedAt)
    }

    fun stopAgent(agent: ChatAgent) = stopTask(ChatTask(agent.id, agent.about))

    private val idle = Runnable { if (!busy && asks.isEmpty() && tasks.isEmpty()) end() }

    private fun scheduleIdle() {
        main.removeCallbacks(idle)
        if (!busy && tasks.isEmpty()) main.postDelayed(idle, IDLE_MS)
    }

    private var outdated = false

    /** What Claude reads only as it begins has changed: the next message finds another, what goes on is let be. */
    internal fun beginAnew() {
        if (process == null || who != ChatWho.Claude) return
        if (busy || waiting != null || asks.isNotEmpty() || tasks.isNotEmpty() || queued.isNotEmpty()) outdated = true else end()
    }

    /** Claude ends; the chat stays. */
    fun end() {
        if (waiting != null) stop()
        val p = process ?: return
        process = null
        // Fork: ended so after a while without work too, not only by itself; else its VPN was never let go.
        if (device != null) store.devices.ended { store.open.any { it.device != null && it.running } }
        val cut = busy
        // It's as if it hadn't been said.
        val back = unheard != null
        settle()
        if (cut && !back) talk.note(words(R.string.chat_stopped))
        bury(p)
        sayAfterStop()
    }

    private fun settle(
        goesOn: Boolean = false,
        why: String = "",
    ) {
        val wasStopped = stopping
        flush()
        store.undo.end(this, store.elsewhere.isNotEmpty())
        main.removeCallbacks(idle)
        busy = false
        store.working(this, false)
        stopping = false
        retry = null
        failed = null
        refused = null
        tasks.clear()
        store.behind(this)
        asks.clear()
        id?.let(store::past)
        answers.clear()
        talk.dropEmpty()
        if (goesOn) return queued.clear()
        ran(if (wasStopped) ChatSchedule.Run.How.Stopped else if (why.isEmpty()) ChatSchedule.Run.How.Cut else ChatSchedule.Run.How.Failed, why, waiting = true)
        // What Claude hadn't read goes back to the field rather than being lost.
        takeAllBack()
    }

    private fun giveBack(unread: List<String>) {
        if (unread.isEmpty()) return
        files += unread.flatMap(::filesOf).distinct().filter { it !in files }
        val back = unread.map { it.substringBefore(ChatThread.FILES_MARK) }.filter { it.isNotBlank() }.joinToString("\n\n")
        if (back.isEmpty()) return
        val now = written()
        rewrite(if (now.isEmpty()) back else back + "\n\n" + now)
    }

    private fun exited(
        p: Process,
        code: Int,
    ) {
        if (process !== p) return
        process = null
        if (device != null) store.devices.ended { store.open.any { it.device != null && it.running } }
        val why = complaints.joinToString("\n").trim()
        Log.i(TAG, "Claude exited $code, ${why.length} chars of complaints")
        ended(code, why)
        bury(p)
        sayAfterStop()
    }

    /** When it last went on by itself. */
    private var wentOnAt = 0L

    internal fun ended(
        code: Int,
        why: String,
    ) {
        // What it waited for in the background is gone with it.
        val waited = tasks.isNotEmpty() && code == KILLED
        val cut = (busy || waited) && !stopping
        if (cut && code == KILLED) behindLost = tasks.joinToString(", ") { it.about }
        // Once: if Android is at it again, the user has a say.
        val goesOn = cut && code == KILLED && (id != null || unheard != null) && System.currentTimeMillis() - wentOnAt > GO_ON_EVERY
        val lost = unheard != null
        val name = title
        val first = if (goesOn) takeUnheard() else null
        if (first != null) title = name
        val unread = queued.map { it.message }
        val toGoOn = queued.map { toRun[it.uuid] }
        // Killed, which here is Android, short of memory or at its limit of programs; 143 is a window of Claude Code's that took the chat.
        val killed = code == KILLED || code == 143 || why.isEmpty()
        settle(goesOn, if (killed) "" else why.takeLast(300))
        if (!cut) return
        cutOff = true
        val crowded = killed && crowded(context)
        val text = if (goesOn) words(R.string.chat_killed_goes_on) else (if (killed) words(R.string.chat_killed) else deviceWords(why) ?: inWords(why.takeLast(500))) + if (lost) "\n\n" + words(R.string.chat_unheard) else ""
        talk.note(if (crowded) text + "\n\n" + words(R.string.chat_killed_crowded) else text, error = true, canContinue = !goesOn, crowded = crowded)
        if (!goesOn) return store.tell(this, ChatNotice.What.Cut, if (crowded) words(R.string.chat_killed_crowded) else if (killed) words(R.string.chat_killed) else deviceWords(why) ?: inWords(why.takeLast(300)))
        wentOnAt = System.currentTimeMillis()
        val before = said
        goingOn = true
        main.postDelayed({
            goingOn = false
            if (said == before && !busy && !busyElsewhere && this in store.open) {
                if (first != null) say(first) else goOn()
                toRun.clear()
                unread.forEachIndexed { i, words -> say(words, toGoOn[i]) }
            } else {
                ran(ChatSchedule.Run.How.Cut, waiting = true)
                // Something else was said since: that's to go on with.
                if (busy) giveBack(listOfNotNull(first) + unread) else putBack(unread, first)
                store.keepUnread(this)
            }
        }, GO_ON_MS)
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

        /** What runs for longer than that in the background isn't waited for. */
        const val SOON_MS = 60 * 60_000L

        const val IDLE_MS = 5 * 60_000L
        const val CONNECT_MS = 8_000
        const val WARM_EVERY = 20_000L

        /** How often a chat open here asks the computer it's on of it: while Claude runs there, and while it doesn't. */
        const val THERE_EVERY = 10_000L
        const val THERE_IDLE = 60_000L

        /** By SIGKILL. */
        const val KILLED = 137
        const val GO_ON_MS = 3_000L
        const val GO_ON_EVERY = 10 * 60_000L
        const val STOP_MS = 8_000L
        const val FLUSH_MS = 50L

        /** Letters of what Claude asks leave for. */
        const val ASKED = 40_000

        /** Percent of a limit from which suggestions stop, to leave the rest for replies. */
        const val SUGGEST_UNTIL = 95

        const val PROMPT =
            "The user reads your replies in a chat app on their phone, not in a terminal. It renders markdown, but the screen is " +
                "narrow: keep tables to two or three short columns and code lines short where you can. It also shows the description of each " +
                "command and task you run: write those in the user's language. A picture on a line of its own, ![what it is](/full/path.png), is shown " +
                "in the reply, and a full path in backticks opens when it's tapped. What you make for the user to keep goes to /sdcard/Download, " +
                "/sdcard/Documents or /sdcard/Pictures. When something you left in the background ends and the user needs to know or do nothing because of it, begin that " +
                "message with ${ChatPlan.QUIET}: they then get no notification. When you need the user to pick between a few clear choices, " +
                "ask with the AskUserQuestion tool where you have it, your recommendation first, and multiSelect when several may go together: they tap an answer instead of typing it. " +
                "Ask open questions in plain text. What you say before a tool call, that one too, may reach the user only as a short retelling, with no pictures: " +
                "what they're to see or read goes in your last message, and a question there's a picture to is asked in words under it. When you're to predict what the user types next, predict only an answer you need or a wish of theirs: " +
                "nothing while they just wait for you, and nothing you could do without being told. " +
                // Fork: drawn as a checklist over the work (ChatChecklist), as the Claude app does with its plan.
                "For a task of several steps, keep a short plan with TaskCreate and TaskUpdate and mark each step in_progress and completed as you go: " +
                "the user sees it as a checklist over your work. Not for a task of one or two steps. " + ChatPlan.HOW
    }
}

/**
 * Android 12 and newer keep 32 programs started by all apps together, and end the rest at their next look. Some are gone
 * already when this one is.
 */
private fun crowded(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 31) return false
    val off = runCatching { Settings.Global.getString(context.contentResolver, "settings_enable_monitor_phantom_procs") }.getOrNull() == "false"
    return !off && descendants(android.os.Process.myPid()).size >= CROWD
}

private const val CROWD = 18
