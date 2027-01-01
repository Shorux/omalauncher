package dev.omalauncher.chat

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.App
import dev.omalauncher.R
import dev.omalauncher.linux.Proot
import dev.omalauncher.system.registerNotExported
import dev.omalauncher.upgrade.writeAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Executors

private const val TAG = "chat-schedule"

/** Fork: starts chats for [ChatPlan]s when it's time, also from the phone's sleep, and those that were missed as soon as it can. */
@MainThread
class ChatSchedule(
    private val context: Context,
    private val proot: Proot,
    private val store: ChatStore,
) {
    @Immutable
    data class Kept(
        /** Times up to here are done with. */
        val since: Long,
        /** Chats it began, the latest first. */
        val chats: List<String> = emptyList(),
        val ranAt: Long = 0,
        /** The latest first. */
        val runs: List<Run> = emptyList(),
    )

    /** One time a task's time came, and what came of it. */
    @Immutable
    data class Run(
        /** When it should have begun. */
        val due: Long,
        val began: Long,
        val ended: Long = 0,
        val how: How = How.Working,
        val chat: String? = null,
        /** The answer's beginning, or what went wrong. */
        val said: String = "",
    ) {
        enum class How { Working, Done, Quiet, Failed, Stopped, Cut, Missed, Busy }

        val late get() = (began - due).takeIf { it >= SOME_MS && how != How.Missed && how != How.Busy } ?: 0L

        fun toJson(): JSONObject = JSONObject().put("due", due).put("began", began).put("ended", ended).put("how", how.name).put("chat", chat ?: JSONObject.NULL).put("said", said)

        companion object {
            /** Less isn't late: Linux and Claude take a while to come up. */
            const val SOME_MS = 5 * 60_000L

            fun of(o: JSONObject) =
                Run(
                    o.getLong("due"),
                    o.getLong("began"),
                    o.getLong("ended"),
                    // It went with the launcher.
                    How.entries.firstOrNull { it.name == o.getString("how") }?.takeIf { it != How.Working } ?: How.Cut,
                    if (o.isNull("chat")) null else o.getString("chat"),
                    o.getString("said"),
                )
        }
    }

    /** Which one a chat is at. */
    internal data class RunOf(
        val plan: String,
        val began: Long,
    )

    var plans by mutableStateOf<List<ChatPlan>>(emptyList())
        private set

    var kept by mutableStateOf<Map<String, Kept>>(emptyMap())
        private set

    /** A file that says no task, and why: what it was for doesn't run. */
    @Immutable
    data class Wrong(
        val name: String,
        val why: String,
    ) {
        val path get() = "${ChatPlan.DIR}/$name.json"
    }

    var wrong by mutableStateOf<List<Wrong>>(emptyList())
        private set

    private val prefs = context.getSharedPreferences("chat-schedule", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor { Thread(it, TAG).apply { isDaemon = true } }
    private val dir get() = proot.hostFile(ChatPlan.DIR)
    private var observer: FileObserver? = null
    private var started = false

    /** Whether Linux is there to run them. */
    private var ready = false

    init {
        runCatching {
            val o = JSONObject(prefs.getString(KEPT, null) ?: "{}")
            kept =
                o.keys().asSequence().associateWith { name ->
                    val k = o.getJSONObject(name)
                    val chats = k.getJSONArray("chats")
                    val runs = k.optJSONArray("runs") ?: JSONArray()
                    Kept(k.getLong("since"), (0 until chats.length()).map(chats::getString), k.optLong("ranAt"), (0 until runs.length()).mapNotNull { i -> runCatching { Run.of(runs.getJSONObject(i)) }.getOrNull() })
                }
        }
    }

    /** Once Linux runs. */
    fun start() {
        ready = true
        if (started) return check()
        started = true
        files.execute {
            dir.mkdirs()
            main.post {
                observer =
                    object : FileObserver(dir, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE) {
                        override fun onEvent(
                            event: Int,
                            path: String?,
                        ) {
                            if (path?.endsWith(".json") == true && !path.startsWith(".")) main.post(::load)
                        }
                    }.also { it.startWatching() }
            }
        }
        // Its times are the clock's on the wall.
        context.registerNotExported(IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }) { check() }
        load()
    }

    fun load() =
        files.execute {
            val wrong = ArrayList<Wrong>()
            val read =
                dir.listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
                    runCatching { ChatPlan.parse(f.name.removeSuffix(".json"), f.readText()) }.onFailure { wrong += Wrong(f.name.removeSuffix(".json"), it.message.orEmpty()) }.getOrNull()
                }
            val errors = File(dir, "errors.txt")
            runCatching { if (wrong.isEmpty()) errors.delete() else errors.writeText(wrong.joinToString("\n", postfix = "\n") { it.name + ".json: " + it.why }) }
            main.post { take(read, wrong) }
        }

    private fun take(
        read: List<ChatPlan>,
        broken: List<Wrong>,
    ) {
        val now = System.currentTimeMillis()
        val before = plans.associateBy { it.name }
        val first = plans.isEmpty() && before.isEmpty()
        plans = read
        wrong = broken
        // How a task went isn't forgotten for a comma missing in its file.
        val known = kept.filterKeys { name -> broken.any { it.name == name } }
        kept =
            known +
            read.associate { plan ->
                val old = kept[plan.name]
                val was = before[plan.name]
                // One just made, or moved to another time, isn't late for the times before that.
                plan.name to if (old == null) Kept(now) else if (!first && (was == null || plan.retimed(was))) old.copy(since = now) else old
            }
        save()
        check()
    }

    fun nextOf(plan: ChatPlan): ZonedDateTime? = if (!plan.on) null else plan.next(at(maxOf(kept[plan.name]?.since ?: 0L, System.currentTimeMillis())))

    private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

    /** Begins what's due, and sees to being woken for the next. */
    fun check() {
        val now = System.currentTimeMillis()
        var wake = Long.MAX_VALUE
        for (plan in plans) {
            if (!plan.on) continue
            val since = kept[plan.name]?.since ?: continue
            // A clock set back would hold it up until then.
            val due = plan.next(at(minOf(since, now)))?.toInstant()?.toEpochMilli() ?: continue
            if (due > now) {
                wake = minOf(wake, due)
                continue
            }
            if (!ready) continue
            done(plan, now)
            // Hours late, a morning's news is no news; the next time isn't far. What's for once is done all the same.
            if (plan.repeat == ChatPlan.Repeat.Once || now - due < LATE_MS) run(plan, due) else add(plan, Run(due, now, now, Run.How.Missed))
            plan.next(at(now))?.let { wake = minOf(wake, it.toInstant().toEpochMilli()) }
        }
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, Receiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (wake == Long.MAX_VALUE) alarms.cancel(intent) else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wake, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wake, intent)
        }
    }

    private fun done(
        plan: ChatPlan,
        now: Long,
    ) {
        kept = kept + (plan.name to (kept[plan.name] ?: Kept(now)).copy(since = now))
        save()
        if (plan.repeat == ChatPlan.Repeat.Once) put(plan.copy(on = false))
    }

    /** Now, whatever its time. */
    fun run(
        plan: ChatPlan,
        due: Long = System.currentTimeMillis(),
    ) {
        val now = System.currentTimeMillis()
        val last = plan.chat ?: kept[plan.name]?.chats?.firstOrNull()
        // In a chat of the user's it waits for its turn.
        if (plan.chat == null && store.open.any { it.busy && (it.plan?.name == plan.name || it.id != null && it.id == last) }) return add(plan, Run(due, now, now, Run.How.Busy))
        Log.i(TAG, "begins ${plan.name}")
        awake(context)
        kept = kept + (plan.name to (kept[plan.name] ?: Kept(now)).copy(ranAt = now))
        val run = Run(due, now, chat = plan.chat)
        add(plan, run)
        // A reminder to go to bed is another thing in the morning.
        val message = if (run.late == 0L) plan.message else plan.message + "\n\n" + context.getString(R.string.chat_run_late_note, hour(due, at(due).toLocalDate() != at(now).toLocalDate()), hour(now, false))
        store.begin(plan, last, message, RunOf(plan.name, now))
    }

    private fun hour(
        ms: Long,
        day: Boolean,
    ) = at(ms).let { "%d:%02d".format(it.hour, it.minute) + if (day) " (%02d.%02d)".format(it.dayOfMonth, it.monthValue) else "" }

    private fun add(
        plan: ChatPlan,
        run: Run,
    ) {
        val old = kept[plan.name] ?: Kept(run.began)
        kept = kept + (plan.name to old.copy(runs = (listOf(run) + old.runs).take(MAX_RUNS)))
        save()
    }

    internal fun ended(
        of: RunOf,
        how: Run.How,
        said: String,
        chat: String?,
    ) {
        val old = kept[of.plan] ?: return
        val words = plainStart(said.trim().removePrefix(ChatPlan.QUIET).trim(), MAX_SAID)
        kept = kept + (of.plan to old.copy(runs = old.runs.map { if (it.began == of.began && it.how == Run.How.Working) it.copy(ended = System.currentTimeMillis(), how = how, said = words, chat = chat ?: it.chat) else it }))
        save()
    }

    internal fun began(
        plan: ChatPlan,
        id: String,
    ) {
        val old = kept[plan.name] ?: return
        kept = kept + (plan.name to old.copy(chats = (listOf(id) + old.chats).distinct().take(MAX_CHATS)))
        save()
    }

    /** Chats that gave way to a later one of the same task: they're found under it. */
    val past get() = kept.values.flatMapTo(HashSet()) { it.chats.drop(1) }

    fun put(plan: ChatPlan) {
        val text = plan.toJson().toString(2).replace("\\/", "/") + "\n"
        val old = plans.firstOrNull { it.name == plan.name }
        plans = if (old == null) plans + plan else plans.map { if (it.name == plan.name) plan else it }
        if (old == null || plan.retimed(old)) kept = kept + (plan.name to (kept[plan.name] ?: Kept(0)).copy(since = System.currentTimeMillis()))
        save()
        files.execute { runCatching { writeAtomically(File(dir, plan.name + ".json"), text.toByteArray()) }.onFailure { Log.w(TAG, "can't write ${plan.name}", it) } }
        check()
    }

    fun remove(plan: ChatPlan) {
        plans = plans.filter { it.name != plan.name }
        kept = kept - plan.name
        keepUnsaved(plan.name, null)
        save()
        files.execute { File(dir, plan.name + ".json").delete() }
        check()
    }

    /** One begun or changed and not saved; [name]: of one the list has, or null for a new one. */
    internal fun unsaved(name: String?): ChatPlan? =
        runCatching {
            val o = JSONObject(prefs.getString(UNSAVED + name.orEmpty(), null) ?: return null)
            // A name of its own is the task's first words; here it's what was written.
            ChatPlan.parse(o.getString("name"), o.getString("plan")).copy(title = JSONObject(o.getString("plan")).optString("title"))
        }.getOrNull()

    internal fun keepUnsaved(
        name: String?,
        plan: ChatPlan?,
    ) = prefs.edit {
        if (plan == null || plan.message.isBlank()) remove(UNSAVED + name.orEmpty()) else putString(UNSAVED + name.orEmpty(), JSONObject().put("name", plan.name).put("plan", plan.toJson().toString()).toString())
    }

    /** The one that goes on in the chat [id] once the plan's limit begins anew. */
    fun goOnOf(id: String?) = plans.firstOrNull { it.on && id != null && it.chat == id && it.name == GO_ON + id.take(8) }

    /** A minute later, so the limit has surely begun anew. */
    fun goOnAt(
        session: ChatSession,
        until: Long,
    ) {
        goOnAt(session.id ?: return, session.title, session.cwd, until)
    }

    fun goOnAt(
        id: String,
        name: String,
        cwd: String,
        until: Long,
    ) {
        val time = at(until + 60_000L)
        val title = context.getString(R.string.chat_go_on_title, name.ifEmpty { context.getString(R.string.chat_new) })
        put(ChatPlan(GO_ON + id.take(8), title, context.getString(R.string.chat_continue_message), cwd, ChatPlan.Repeat.Once, time.toLocalTime().withSecond(0).withNano(0), date = time.toLocalDate(), chat = id))
    }

    /** It went on, or isn't to. */
    fun dropGoOn(id: String) {
        plans.firstOrNull { it.chat == id && it.name == GO_ON + id.take(8) }?.let(::remove)
    }

    internal fun keepForCheck(all: Map<String, Kept>) {
        kept = all
    }

    private fun save() {
        val o = JSONObject()
        for ((name, k) in kept) o.put(name, JSONObject().put("since", k.since).put("chats", JSONArray(k.chats)).put("ranAt", k.ranAt).put("runs", JSONArray(k.runs.map { it.toJson() })))
        prefs.edit { putString(KEPT, o.toString()) }
    }

    /** Asleep, Android lets an app it watches the battery use of do little even then. */
    fun held() = !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    class Receiver : BroadcastReceiver() {
        override fun onReceive(
            context: Context,
            intent: Intent,
        ) {
            val runtime = (context.applicationContext as? App)?.runtime ?: return
            if (runtime.linux.stopped) return
            awake(context)
            // In a new process Linux comes up first, and then looks at what's due.
            runtime.start()
            runtime.chats.schedule.check()
        }
    }

    companion object {
        private const val KEPT = "kept"
        private const val UNSAVED = "unsaved:"
        private const val GO_ON = "limit-"
        private const val MAX_CHATS = 30
        private const val MAX_RUNS = 20
        private const val MAX_SAID = 240
        private const val LATE_MS = 10 * 3_600_000L

        /** Until Claude works, which keeps the phone awake by itself (KeepAlive). */
        private fun awake(context: Context) =
            context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:schedule").acquire(90_000L)
    }
}
