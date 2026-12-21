package dev.omalauncher.chat

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.R
import org.json.JSONObject
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Fork: one thing of [ChatTasks]: a chat, or a task of the schedule, by where it stands. */
@Immutable
internal data class ChatJob(
    /** The same for as long as it's the same thing, so that it's seen to go from one part to another. */
    val key: String,
    val what: What,
    val title: String,
    /** When it came to be so. */
    val at: Long,
    /** What's asked, what went wrong, or what Claude said last. */
    val about: String = "",
    val cwd: String = "",
    val chat: String? = null,
    val session: ChatSession? = null,
    val plan: ChatPlan? = null,
    /** What "Start" says. */
    val words: String? = null,
    /** The computer it's at. */
    val device: String? = null,
    val unread: Boolean = false,
) {
    enum class Part { Working, Waiting, Offered, Done }

    /** Those of a part are in this order: what Claude can't go on without first. */
    enum class What(
        val part: Part,
    ) {
        Working(Part.Working),

        /** Told to begin, and it hasn't yet. */
        Beginning(Part.Working),

        /** In another window here, or on another computer. */
        Elsewhere(Part.Working),
        There(Part.Working),

        /** It waits for something of its own in the background. */
        Behind(Part.Working),

        /** It goes on by itself once there's a connection. */
        Net(Part.Working),
        Question(Part.Waiting),
        Permission(Part.Waiting),
        Plan(Part.Waiting),
        Limit(Part.Waiting),
        Cut(Part.Waiting),
        Failed(Part.Waiting),

        /** Of the schedule. */
        RunFailed(Part.Waiting),
        RunMissed(Part.Waiting),

        /** An answer not seen yet. */
        Ready(Part.Waiting),
        Suggested(Part.Offered),
        Soon(Part.Offered),
        Done(Part.Done),
        ;

        /** Claude itself waits for an answer: that can't be put away unanswered. */
        val asks get() = this == Question || this == Permission || this == Plan
    }

    val part get() = what.part

    /** Whether it's the user's to say that it's settled. */
    val settles get() = !what.asks && (part == Part.Waiting || what == What.Suggested)
}

/**
 * Fork: what's to be done, over all chats and the schedule: what's at work, what waits for the user, what Claude would do
 * next, and what's done. Nothing is kept of it but what the user put away: the rest is how the chats are.
 */
internal class ChatTasks(
    private val context: Context,
    private val store: ChatStore,
) {
    private val prefs = context.getSharedPreferences("chat-tasks", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor { Thread(it, "chat-tasks").apply { isDaemon = true } }

    /** How a chat that isn't open ends: [note] is why it can't go on, [cut] that nobody finished it. */
    @Immutable
    private data class End(
        val of: Pair<Long, Long>,
        val suggested: String?,
        val note: ChatItem.Note?,
        val cut: Boolean,
    )

    private var ends by mutableStateOf<Map<String, End>>(emptyMap())
    private var looking = false

    /** The new task being written. */
    val draft = TextFieldState(prefs.getString(DRAFT, null).orEmpty())

    /** The launcher can go while one writes. */
    fun keepDraft() = prefs.edit { if (draft.text.isBlank()) remove(DRAFT) else putString(DRAFT, draft.text.toString()) }

    /** Parts put together to their name, as the user left them. */
    var folded by mutableStateOf(setOf(ChatJob.Part.Done))

    /** Only of this folder; null for all. */
    var folder by mutableStateOf<String?>(null)

    /** By chat or task, when what was put away had come to be: something newer is there again. */
    private var settled by mutableStateOf(runCatching { JSONObject(prefs.getString(SETTLED, null) ?: "{}").let { o -> o.keys().asSequence().associateWith(o::getLong) } }.getOrDefault(emptyMap()))

    /** Chats told to go on, and when. */
    private var begun by mutableStateOf<Map<String, Long>>(emptyMap())

    /** A new chat has no id until Claude answers. */
    private val keys = WeakHashMap<ChatSession, String>()
    private val keyOfId = HashMap<String, String>()

    private fun keyOf(session: ChatSession): String {
        val key = keys.getOrPut(session) { session.id?.let { keyOfId[it] ?: it } ?: "new-${System.identityHashCode(session)}" }
        session.id?.let { keyOfId[it] = key }
        return key
    }

    /** Reads how the latest chats end, those that changed. */
    fun look() {
        if (looking) return
        val now = System.currentTimeMillis()
        val open = store.open.mapNotNull { it.id }.toSet()
        val chats = store.saved.filter { now - it.at < RECENT_MS && it.id !in open }.take(MOST_READ)
        val before = ends
        looking = true
        files.execute {
            val read = chats.associate { c -> c.id to (c.file.lastModified() to c.file.length()).let { of -> before[c.id]?.takeIf { it.of == of } ?: endOf(c, of) } }
            main.post {
                looking = false
                if (read != ends) ends = read
            }
        }
    }

    @WorkerThread
    private fun endOf(
        chat: SavedChat,
        of: Pair<Long, Long>,
    ): End =
        runCatching {
            val items = ArrayList<ChatItem>()
            val thread = ChatThread(items)
            val stopped = context.getString(R.string.chat_stopped)
            for (line in ChatThread.tail(chat.file, END_BYTES)) {
                if ("\"type\":\"user\"" !in line && "\"type\":\"assistant\"" !in line) continue
                runCatching { thread.saved(JSONObject(line), stopped) }
            }
            thread.dropEmpty()
            val last = items.lastOrNull()
            End(of, store.suggestedIn(chat.id, thread.lastAssistant), (last as? ChatItem.Note)?.takeIf { it.error }, last is ChatItem.User || last is ChatItem.Tools)
        }.onFailure { Log.w(TAG, "can't read how ${chat.id} ends", it) }.getOrDefault(End(of, null, null, false))

    /** How many wait for the user, for a mark on the way here. */
    val waiting get() = jobs().count { it.part == ChatJob.Part.Waiting }

    /** All there is, each chat once, the parts one after another. */
    fun jobs(now: Long = System.currentTimeMillis()): List<ChatJob> {
        val schedule = store.schedule
        val past = schedule.past
        val saved = store.saved.associateBy { it.id }
        val all = LinkedHashMap<String, ChatJob>()
        for (s in store.open) if (s.id == null || s.id !in past) ofOpen(s, s.id?.let(saved::get), now)?.let { all[s.id ?: it.key] = it }
        for (c in store.saved) if (c.id !in past && c.id !in all) ofSaved(c, now)?.let { all[c.id] = it }
        for (plan in schedule.plans) {
            val run = schedule.kept[plan.name]?.runs?.firstOrNull() ?: continue
            val failed = run.how == ChatSchedule.Run.How.Failed || run.how == ChatSchedule.Run.How.Missed || run.how == ChatSchedule.Run.How.Cut && run.chat == null
            val ended = maxOf(run.began, run.ended)
            if (!failed || now - ended > RECENT_MS) continue
            // In a chat of its own that has gone on since, how the chat is says it all.
            val chat = run.chat?.let(all::get)
            if (chat != null && (chat.part == ChatJob.Part.Working || chat.what.asks || chat.at > ended + 60_000)) continue
            val what = if (run.how == ChatSchedule.Run.How.Missed) ChatJob.What.RunMissed else ChatJob.What.RunFailed
            val job = ChatJob("run " + plan.name, what, plan.title, ended, run.said.ifEmpty { chat?.about.orEmpty() }, plan.folder, run.chat, chat?.session, plan)
            if (isSettled(job)) continue
            run.chat?.let(all::remove)
            all[job.key] = job
        }
        for (plan in schedule.plans) {
            val next = schedule.nextOf(plan)?.toInstant()?.toEpochMilli() ?: continue
            if (next - now <= SOON_MS) all["plan " + plan.name] = ChatJob("plan " + plan.name, ChatJob.What.Soon, plan.title, next, plan.message, plan.folder, plan = plan)
        }
        val (done, rest) = all.values.partition { it.part == ChatJob.Part.Done }
        val order = compareBy<ChatJob>({ it.part }, { it.what }).then { a, b -> if (a.what == ChatJob.What.Soon) a.at.compareTo(b.at) else b.at.compareTo(a.at) }
        return rest.sortedWith(order) + done.sortedByDescending { it.at }.take(MOST_DONE)
    }

    private fun ofOpen(
        s: ChatSession,
        c: SavedChat?,
        now: Long,
    ): ChatJob? {
        val ask = s.asks.firstOrNull()
        val note = (s.items.lastOrNull() as? ChatItem.Note)?.takeIf { it.error && it.canContinue }
        val at = c?.at ?: s.startedAt.takeIf { it > 0 } ?: now
        val job =
            ChatJob(
                keyOf(s),
                ChatJob.What.Working,
                s.title.ifEmpty { c?.title }.orEmpty().ifEmpty { (s.items.firstOrNull { it is ChatItem.User } as? ChatItem.User)?.text.orEmpty().lineSequence().first() },
                at,
                c?.last.orEmpty(),
                s.cwd,
                s.id,
                s,
                device = s.device?.name,
                unread = s.id != null && s.id in store.unread,
            )
        // Since then Claude has waited.
        val asked = job.copy(at = maxOf(at, s.startedAt))
        return when {
            ask != null && ask.questions.isNotEmpty() -> asked.copy(what = ChatJob.What.Question, about = ask.questions.getOrElse(ask.told.size) { ask.questions.last() }.question)
            ask != null && ask.tool == "ExitPlanMode" -> asked.copy(what = ChatJob.What.Plan, about = plainStart(ask.detail, 200))
            ask != null -> asked.copy(what = ChatJob.What.Permission, about = ask.detail.replace('\n', ' ').trim().take(200))
            s.busy -> job.copy(at = s.startedAt)
            s.runningOn != null -> job.copy(what = ChatJob.What.There, device = s.runningOn)
            s.tasks.isNotEmpty() -> job.copy(what = ChatJob.What.Behind)
            s.held.isNotEmpty() || s.netKey in store.net.waits -> job.copy(what = ChatJob.What.Net)
            s.unused || s.id == null && s.items.isEmpty() -> null
            c != null && note == null -> ofSaved(c, now, s)
            goesOnLater(s.id) -> null
            note != null -> stuck(job, note, now)
            job.unread -> unlessSettled(job.copy(what = ChatJob.What.Ready), now)
            else -> unlessSettled(job.copy(what = ChatJob.What.Done), now)
        }
    }

    private fun ofSaved(
        c: SavedChat,
        now: Long,
        s: ChatSession? = null,
    ): ChatJob? {
        val end = if (s == null) ends[c.id] else null
        val there = store.devices.all.firstOrNull { it.runs(c.id) }
        val at = store.devices.of(c.cwd)
        val job = ChatJob(s?.let(::keyOf) ?: keyOfId[c.id] ?: c.id, ChatJob.What.Done, c.title, c.at, c.last, c.cwd, c.id, s, device = at?.name, unread = c.id in store.unread)
        val suggested = (if (s != null) s.suggested else end?.suggested)?.takeIf { store.suggests && it.isNotBlank() }
        val told = begun[c.id]
        return when {
            told != null && now - told < BEGINS_MS && c.at < told && (s?.startedAt ?: 0L) < told -> job.copy(what = ChatJob.What.Beginning, at = told)
            c.id in store.elsewhere -> job.copy(what = ChatJob.What.Elsewhere)
            s?.running != true && there != null -> job.copy(what = ChatJob.What.There, device = there.name)
            c.id in store.net.waits -> job.copy(what = ChatJob.What.Net)
            // The schedule has it.
            goesOnLater(c.id) -> null
            // On another computer it may be at work, or not all of it is here yet.
            c.id in store.cut || end?.cut == true && at == null -> unlessSettled(job.copy(what = ChatJob.What.Cut), now)
            end?.note != null -> stuck(job, end.note, now)
            c.id in store.unread && now - c.at < WEEK_MS -> unlessSettled(job.copy(what = ChatJob.What.Ready), now)
            suggested != null -> unlessSettled(job.copy(what = ChatJob.What.Suggested, title = suggested, about = c.title, words = suggested), now, job)
            else -> unlessSettled(job, now)
        }
    }

    /** It goes on by itself when the plan's limit begins anew. */
    private fun goesOnLater(id: String?) = store.schedule.goOnOf(id)?.let(store.schedule::nextOf) != null

    private fun stuck(
        job: ChatJob,
        note: ChatItem.Note,
        now: Long,
    ): ChatJob? {
        val limit = note.until > 0 || note.text.startsWith("You've hit your ")
        val cut = listOf(R.string.chat_cut, R.string.chat_cut_there).any { note.text.startsWith(context.getString(it).substringBefore('%').take(24)) }
        val why = ChatTrouble.of(note.text)?.let { context.getString(it.words) } ?: note.text
        val until = note.until.takeIf { it > 0 } ?: store.limitsOf(store.whoOf(job.chat)).filter { it.percent >= 100 }.maxOfOrNull { it.resetsAt } ?: 0
        val about =
            when {
                limit && until == 0L && store.limitsOf(store.whoOf(job.chat)).isEmpty() -> job.about
                limit -> context.getString(if (until > now) R.string.chat_tasks_limit_until else R.string.chat_tasks_limit_over, soon(context, until))
                cut -> job.about
                else -> why.replace('\n', ' ').take(200)
            }
        return unlessSettled(job.copy(what = if (limit) ChatJob.What.Limit else if (cut) ChatJob.What.Cut else ChatJob.What.Failed, about = about), now)
    }

    private fun isSettled(job: ChatJob) = (settled[job.chat?.takeIf { job.plan == null } ?: job.key] ?: 0L) >= job.at

    /** What was put away is done, and so are chats of the last days; older ones are only in the list of chats. */
    private fun unlessSettled(
        job: ChatJob,
        now: Long,
        whole: ChatJob = job,
    ): ChatJob? {
        val one = if (job.what != ChatJob.What.Done && isSettled(job)) whole.copy(what = ChatJob.What.Done) else job
        return one.takeUnless { it.what == ChatJob.What.Done && now - it.at > WEEK_MS }
    }

    /** The user is done with it as it is now. */
    fun settle(job: ChatJob) {
        val week = System.currentTimeMillis() - WEEK_MS * 2
        // Of a task of the schedule, how its chat ended is the same news.
        val at = maxOf(job.at, store.saved.firstOrNull { it.id == job.chat }?.at ?: 0L)
        settled = settled.filterValues { it > week } + listOfNotNull(job.key.takeIf { job.plan != null || job.chat == null }, job.chat).associateWith { at }
        prefs.edit { putString(SETTLED, JSONObject(settled).toString()) }
        job.chat?.let { store.mark(it, true) }
    }

    /** Shows its chat, at the end, where what it waits for is. */
    fun open(job: ChatJob) {
        // Seen, a failed run has no more to tell.
        if (job.what == ChatJob.What.RunFailed) settle(job)
        val saved = store.saved.firstOrNull { it.id == job.chat }
        when {
            job.session != null && job.session in store.open && job.session.stays -> store.show(job.session)
            saved != null -> store.openSaved(saved)
            job.session != null && job.session in store.open -> store.show(job.session)
            job.chat != null -> store.openId(job.chat)
        }
    }

    /** What was suggested in it is said there, and the chat isn't opened for that. */
    fun start(job: ChatJob) {
        val id = job.chat ?: return
        val words = job.words ?: return
        val now = System.currentTimeMillis()
        begun = begun.filterValues { now - it < BEGINS_MS } + (id to now)
        store.sayIn(id, words, hush = false)
    }

    /** A new chat that begins with [words], in [folder]; what's on the screen stays. */
    fun add(
        words: String,
        folder: String?,
    ) {
        if (words.isBlank()) return
        val there = store.devices.of(folder)
        val who = if (there != null || store.hasClaude && store.signed) ChatWho.Claude else (store.there - ChatWho.Claude).firstOrNull() ?: ChatWho.Claude
        val was = store.current
        store.beginOn(ChatTopic(folder = folder), who, null)
        val session = store.current ?: return
        session.toWrite = false
        if (there != null) session.cwd = folder!!
        session.sendWords(words)
        // Its words are back in its field when they couldn't go.
        if (session.items.isNotEmpty()) store.show(was)
    }

    private companion object {
        const val TAG = "chat-tasks"
        const val SETTLED = "settled"
        const val DRAFT = "draft"
        const val RECENT_MS = 3 * 24 * 3_600_000L
        const val WEEK_MS = 7 * 24 * 3_600_000L
        const val SOON_MS = 24 * 3_600_000L

        /** As long as Claude may take to begin; after it the chat is as it was, and what was offered is there again. */
        const val BEGINS_MS = 20_000L
        const val END_BYTES = 256L * 1024
        const val MOST_READ = 16
        const val MOST_DONE = 20
    }
}
