package dev.omalauncher.chat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.omalauncher.voice.json
import dev.omalauncher.voice.objects
import org.json.JSONArray
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Fork: chats that go on by themselves once there's a connection: those that broke off without one, unless the user
 * doesn't want it ([ChatStore.goesOnByNet]), and messages sent without one. They're kept, so the launcher may be closed meanwhile.
 */
@MainThread
internal class ChatNet(
    private val context: Context,
    private val store: ChatStore,
) {
    @Immutable
    data class Wait(
        /** The chat's id, or what one without an id yet is called here. */
        val key: String,
        val began: Long,
        /** Not said yet. With none, Claude goes on from where it was. */
        val words: List<String>,
        val cwd: String,
        /** How many times more it may try, when the connection goes away again. */
        val tries: Int,
        val fresh: Boolean,
    )

    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** By [Wait.key]. */
    var waits by mutableStateOf(read())
        private set

    /** The phone has no network at all. */
    var absent by mutableStateOf(!there())
        private set

    /** There's a network, and no way to Claude through it. */
    var blocked by mutableStateOf(false)
        private set

    private fun there() = runCatching { connectivity.activeNetwork != null }.getOrDefault(true)

    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            private var valid = false

            override fun onAvailable(network: Network) {
                valid = false
                found()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                // It comes with each change of the signal, too.
                val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (now && !valid) found()
                valid = now
            }

            // Asleep, Android may keep the network from the launcher, and then it looks as if there were none.
            override fun onBlockedStatusChanged(
                network: Network,
                blocked: Boolean,
            ) {
                if (!blocked && absent) found()
            }

            override fun onLost(network: Network) = lost()
        }

    init {
        runCatching { connectivity.registerDefaultNetworkCallback(callback, main) }.onFailure { Log.w(TAG, "can't follow the network", it) }
    }

    internal fun found() {
        absent = false
        looked = 0
        look()
    }

    internal fun lost() {
        absent = true
        blocked = false
        going.clear()
        main.removeCallbacks(looking)
    }

    /** Asked as something is about to be said. */
    fun none(): Boolean {
        // The callback may be late with it.
        if (!there()) absent = true
        return absent
    }

    /** The user looks: what's shown of it is to be so. */
    fun check() {
        if (there() && absent) found()
    }

    private var ready = false

    /** Once Linux is there to go on in. */
    fun begin() {
        if (ready) return
        ready = true
        waits.values.filter { it.fresh }.forEach(store::openHeld)
        look()
    }

    fun wait(
        session: ChatSession,
        tries: Int = TRIES,
    ) = wait(session.netKey, session.cwd, session.held.map { it.message }, tries, session.id == null)

    fun wait(
        key: String,
        cwd: String,
        words: List<String> = emptyList(),
        tries: Int = TRIES,
        fresh: Boolean = false,
    ) {
        going -= key
        waits = waits + (key to Wait(key, System.currentTimeMillis(), words, cwd, tries, fresh))
        save()
        looked = 0
        look()
    }

    /** It went on, or isn't to. */
    fun drop(key: String) {
        going -= key
        if (key !in waits) return
        waits = waits - key
        save()
        if (waits.isEmpty()) {
            blocked = false
            main.removeCallbacks(looking)
        }
    }

    /** On their way already. */
    private val going = HashSet<String>()
    private val looking = Runnable(::look)
    private var asking = false
    private var looked = 0

    /** Whether Claude can be reached. Claude itself would try for minutes and then give up. */
    internal var reach: () -> Boolean = { reached() }

    private fun look() {
        main.removeCallbacks(looking)
        if (!ready || absent || asking || waits.keys.all { it in going }) return
        asking = true
        thread(name = TAG, isDaemon = true) {
            val there = reach()
            main.post {
                asking = false
                blocked = !there && !absent && waits.isNotEmpty()
                if (absent) return@post
                if (there) release() else main.postDelayed(looking, PAUSES[minOf(looked++, PAUSES.lastIndex)])
            }
        }
    }

    private fun release() {
        val all = waits.values.filter { it.key !in going }.sortedBy { it.began }
        if (all.isEmpty()) return
        // Until Claude works, which keeps the phone awake by itself (KeepAlive).
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:net").acquire(90_000L)
        all.forEachIndexed { i, one ->
            going += one.key
            // Unless the user thought better of it.
            main.postDelayed({ if (one.key in going && waits[one.key] == one) store.goOnWith(one) }, i * ONE_BY_ONE_MS)
        }
    }

    private fun save() =
        prefs.edit {
            putString(KEPT, JSONArray(waits.values.map { json("key" to it.key, "began" to it.began, "words" to JSONArray(it.words), "cwd" to it.cwd, "tries" to it.tries, "fresh" to it.fresh) }).toString())
        }

    private fun read(): Map<String, Wait> =
        runCatching {
            JSONArray(prefs.getString(KEPT, null) ?: "[]").objects().associate { o ->
                val words = o.getJSONArray("words")
                o.getString("key") to Wait(o.getString("key"), o.getLong("began"), List(words.length(), words::getString), o.getString("cwd"), o.getInt("tries"), o.getBoolean("fresh"))
            }
        }.getOrDefault(emptyMap())

    companion object {
        private const val TAG = "chat-net"
        private const val KEPT = "net"
        private const val HOST = "api.anthropic.com"
        private const val ANSWER_MS = 6_000
        private const val ONE_BY_ONE_MS = 2_000L

        /** A connection that comes and goes isn't to spend the plan. */
        const val TRIES = 5

        private val PAUSES = longArrayOf(10_000, 30_000, 60_000, 120_000, 300_000)

        /** Only its door is knocked at. A hotel's login page stands at any door, but not with Claude's certificate. */
        @WorkerThread
        private fun reached() =
            runCatching {
                (SSLSocketFactory.getDefault().createSocket() as SSLSocket).use {
                    it.soTimeout = ANSWER_MS
                    it.connect(InetSocketAddress(HOST, 443), ANSWER_MS)
                    it.startHandshake()
                }
            }.isSuccess
    }
}
