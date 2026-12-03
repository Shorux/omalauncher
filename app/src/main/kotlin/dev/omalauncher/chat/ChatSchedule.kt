package dev.omalauncher.chat

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
    )

    var plans by mutableStateOf<List<ChatPlan>>(emptyList())
        private set

    var kept by mutableStateOf<Map<String, Kept>>(emptyMap())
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
                    Kept(k.getLong("since"), (0 until chats.length()).map(chats::getString), k.optLong("ranAt"))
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
            val wrong = ArrayList<String>()
            val read =
                dir.listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
                    runCatching { ChatPlan.parse(f.name.removeSuffix(".json"), f.readText()) }.onFailure { wrong += f.name + ": " + it.message }.getOrNull()
                }
            val errors = File(dir, "errors.txt")
            runCatching { if (wrong.isEmpty()) errors.delete() else errors.writeText(wrong.joinToString("\n", postfix = "\n")) }
            main.post { take(read) }
        }

    private fun take(read: List<ChatPlan>) {
        val now = System.currentTimeMillis()
        val before = plans.associateBy { it.name }
        val first = plans.isEmpty() && before.isEmpty()
        plans = read
        kept =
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
            if (plan.repeat == ChatPlan.Repeat.Once || now - due < LATE_MS) run(plan) else Log.i(TAG, "${plan.name} is too late")
            plan.next(at(now))?.let { wake = minOf(wake, it.toInstant().toEpochMilli()) }
        }
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, Receiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (wake == Long.MAX_VALUE) alarms.cancel(intent) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wake, intent)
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
    fun run(plan: ChatPlan) {
        val last = plan.chat ?: kept[plan.name]?.chats?.firstOrNull()
        // In a chat of the user's it waits for its turn.
        if (plan.chat == null && store.open.any { it.busy && (it.plan?.name == plan.name || it.id != null && it.id == last) }) return
        Log.i(TAG, "begins ${plan.name}")
        awake(context)
        kept = kept + (plan.name to (kept[plan.name] ?: Kept(System.currentTimeMillis())).copy(ranAt = System.currentTimeMillis()))
        save()
        store.begin(plan, last)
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
        save()
        files.execute { File(dir, plan.name + ".json").delete() }
        check()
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

    private fun save() {
        val o = JSONObject()
        for ((name, k) in kept) o.put(name, JSONObject().put("since", k.since).put("chats", JSONArray(k.chats)).put("ranAt", k.ranAt))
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
            if (runtime.linuxStopped) return
            awake(context)
            // In a new process Linux comes up first, and then looks at what's due.
            runtime.start()
            runtime.chats.schedule.check()
        }
    }

    companion object {
        private const val KEPT = "kept"
        private const val GO_ON = "limit-"
        private const val MAX_CHATS = 30
        private const val LATE_MS = 10 * 3_600_000L

        /** Until Claude works, which keeps the phone awake by itself (KeepAlive). */
        private fun awake(context: Context) =
            context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:schedule").acquire(90_000L)
    }
}
