package dev.omalauncher.chat

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.system.registerNotExported
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/** Fork: another computer of the user's, where Claude Code runs over ssh (assets/chat-device.py, FORK.md). */
@Immutable
data class ChatDevice(
    val name: String,
    val ssh: String,
    /** "tailscale": the chat turns it on for a chat there, and off after. */
    val vpn: String,
    /** Its home; a chat whose folder is in it is a chat there. Empty until it has once answered. */
    val home: String,
    /** Where its chats were held, the latest first. */
    val folders: List<String>,
    /** How many chats it has, and how many of them are here; the rest come when asked (more, find). */
    val total: Int = 0,
    val have: Int = 0,
    /** The chats Claude Code is at there, whoever began them, as of [ok] (seconds; 0: not reached yet). */
    val running: Set<String> = emptySet(),
    val ok: Long = 0,
) {
    /** It answered lately, so what it said of its chats still holds. */
    val heard get() = System.currentTimeMillis() / 1000 - ok < HEARD_S

    /** [id] runs there now, as far as is known. */
    fun runs(id: String) = heard && id in running

    private companion object {
        const val HEARD_S = 180
    }
}

/** Fork: the devices of chat-devices.toml, their chats mirrored here, and the VPN that reaches them. */
@MainThread
class ChatDevices(
    private val context: Context,
    private val proot: Proot,
    /** Its chats came anew. */
    private val onSynced: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val state get() = File(proot.rootfs, "root/.local/state/omarchat/devices.json")
    private val config get() = File(proot.rootfs, "root/.config/omalauncher/chat-devices.toml")

    var all by mutableStateOf(emptyList<ChatDevice>())
        internal set

    init {
        thread(name = "chat-devices", isDaemon = true) { if (config.isFile) read().let { main.post { all = it } } }
    }

    /** The device a chat in [cwd] runs on; null for this phone. */
    fun of(cwd: String?): ChatDevice? = cwd?.let { c -> all.firstOrNull { it.home.isNotEmpty() && it.home != Proot.GUEST_HOME && (c == it.home || c.startsWith(it.home + "/")) } }

    private var syncedAt = 0L
    private var syncing = false
    private var again: Pair<ChatDevice, String?>? = null

    /** The newest chats of each, now and then; of one device and [chat] at once. */
    fun sync(
        device: ChatDevice? = null,
        chat: String? = null,
    ) {
        val now = System.currentTimeMillis()
        if (syncing && device != null) again = device to chat
        if (syncing || device == null && now - syncedAt < SYNC_EVERY) return
        syncing = true
        thread(name = "chat-devices-sync", isDaemon = true) {
            // Without the file there's nothing to ask, and nothing is started.
            val there = config.isFile
            if (there) {
                val reachable = if (device != null) listOf(device) else read().filter { it.vpn.isEmpty() || vpnUp() }
                for (d in reachable) run("sync ${shellQuote(d.ssh)}" + (chat?.let { " " + shellQuote(it) } ?: ""))
                if (reachable.isEmpty()) run("list")
            }
            val got = if (there) read() else all
            main.post {
                syncing = false
                syncedAt = System.currentTimeMillis()
                if (there) {
                    all = got
                    onSynced()
                }
                again?.let { (d, c) ->
                    again = null
                    sync(d, c)
                }
            }
        }
    }

    /**
     * One not reached yet, so with no home to begin in: chosen for a new chat, it's reached now (its VPN on first), and [done] has it
     * as it answered, or null when it didn't. Without this it could only show up once a chat there had begun: none could begin.
     */
    fun learn(
        device: ChatDevice,
        done: (ChatDevice?) -> Unit,
    ) {
        val asked = wantVpn(device)
        thread(name = "chat-devices-learn", isDaemon = true) {
            if (asked) {
                val until = System.currentTimeMillis() + VPN_WAIT_MS
                while (!vpnUp() && System.currentTimeMillis() < until) Thread.sleep(250)
            }
            run("sync ${shellQuote(device.ssh)}")
            val got = read()
            main.post {
                all = got
                onSynced()
                // Turned on for this, it goes off again unless a chat there begins.
                // Also when it was up already: asking for it put off its going off, which was to come (ended() minds whose it is).
                ended(stillRunning)
                done(got.firstOrNull { it.ssh == device.ssh && it.home.isNotEmpty() })
            }
        }
    }

    /** What's being brought from which, by its ssh: [MORE], or the words being looked for. */
    var asking by mutableStateOf(emptyMap<String, String>())
        private set

    /** The chats found there with those words, by the words; the list shows them though their words may be in a part not brought. */
    var hits by mutableStateOf(emptyMap<String, Set<String>>())
        private set

    /** Those that didn't answer when last asked to bring some. */
    var missed by mutableStateOf(emptySet<String>())
        private set

    /** More of its chats, older than those here, or those with [words] in them: brought here, its VPN on for it. */
    fun bring(
        device: ChatDevice,
        words: String? = null,
    ) {
        if (device.ssh in asking) return
        asking = asking + (device.ssh to (words ?: MORE))
        val asked = wantVpn(device)
        thread(name = "chat-devices-bring", isDaemon = true) {
            if (asked) {
                val until = System.currentTimeMillis() + VPN_WAIT_MS
                while (!vpnUp() && System.currentTimeMillis() < until) Thread.sleep(250)
            }
            val said = run(if (words == null) "more ${shellQuote(device.ssh)}" else "find ${shellQuote(device.ssh)} ${shellQuote(words)}")
            val answer = runCatching { JSONObject(said.orEmpty()) }.getOrNull()
            val found = answer?.optJSONArray("found")?.let { a -> (0 until a.length()).map(a::optString).toSet() }
            val failed = answer == null || answer.optJSONArray("devices")?.objects().orEmpty().any { it.optString("ssh") == device.ssh && it.optString("error").isNotEmpty() }
            val got = read()
            main.post {
                asking = asking - device.ssh
                missed = if (failed) missed + device.ssh else missed - device.ssh
                if (words != null && !failed) hits = hits + (words to (hits[words].orEmpty() + found.orEmpty()))
                all = got
                onSynced()
                // Also when it was up already: asking for it put off its going off, which was to come (ended() minds whose it is).
                ended(stillRunning)
            }
        }
    }

    /**
     * A chat goes on elsewhere: [there] one of here goes on [device], from its transcript [what], or one of there comes here, by its id
     * [what]; in [cwd] of where it goes. [done] says whether it went.
     */
    fun move(
        device: ChatDevice,
        there: Boolean,
        what: String,
        cwd: String,
        done: (Boolean) -> Unit,
    ) {
        val asked = wantVpn(device)
        thread(name = "chat-devices-move", isDaemon = true) {
            if (asked) {
                val until = System.currentTimeMillis() + VPN_WAIT_MS
                while (!vpnUp() && System.currentTimeMillis() < until) Thread.sleep(250)
            }
            val said = run((if (there) "move-to " else "move-from ") + shellQuote(device.ssh) + " " + shellQuote(what) + " " + shellQuote(cwd))
            val ok = runCatching { JSONObject(said.orEmpty()).optBoolean("ok") }.getOrDefault(false)
            val got = read()
            main.post {
                all = got
                onSynced()
                // Also when it was up already: asking for it put off its going off, which was to come (ended() minds whose it is).
                ended(stillRunning)
                done(ok)
            }
        }
    }

    /** Files given to a chat there go there too; where each is, or null for one that didn't. */
    @WorkerThread
    fun put(
        device: ChatDevice,
        files: List<String>,
    ): List<String?> {
        val said = run("put ${shellQuote(device.ssh)} " + files.joinToString(" ") { shellQuote(it) }) ?: return files.map { null }
        val there = runCatching { JSONArray(said.trim()) }.getOrNull() ?: return files.map { null }
        return files.indices.map { i -> there.optString(i).takeIf { it.isNotEmpty() } }
    }

    private val missing = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** A file Claude names there, brought here to be shown. */
    @WorkerThread
    fun fetch(path: String): File? {
        val device = all.firstOrNull { it.home.isNotEmpty() && path.startsWith(it.home + "/") } ?: return null
        val local = File(context.cacheDir, "share/devices/${device.ssh}/${path.trimStart('/')}")
        if (local.isFile) return local
        if (System.currentTimeMillis() - (missing[path] ?: 0L) < SYNC_EVERY) return null
        local.parentFile?.mkdirs()
        val part = File(local.path + ".part")
        val ok =
            runCatching {
                val p = proot.process("exec ssh -T -o BatchMode=yes -o ConnectTimeout=10 ${shellQuote(device.ssh)} ${shellQuote("cat " + shellQuote(path))}").redirectErrorStream(false).start()
                p.outputStream.close()
                part.outputStream().use { p.inputStream.copyTo(it) }
                p.waitFor() == 0 && part.length() > 0
            }.getOrDefault(false)
        if (ok) part.renameTo(local) else part.delete().also { missing[path] = System.currentTimeMillis() }
        return local.takeIf { it.isFile }
    }

    @WorkerThread
    private fun run(what: String): String? =
        runCatching {
            val p = proot.process("exec python3 $LIB/$SCRIPT $what").redirectErrorStream(false).start()
            p.outputStream.close()
            val said = p.inputStream.bufferedReader().readText()
            p.waitFor()
            said
        }.onFailure { Log.w(TAG, "can't $what", it) }.getOrNull()

    @WorkerThread
    private fun read(): List<ChatDevice> =
        runCatching {
            JSONObject(state.readText()).optJSONArray("devices")?.objects().orEmpty().map {
                ChatDevice(it.optString("name"), it.optString("ssh"), it.optString("vpn"), it.optString("home"), it.optJSONArray("folders")?.let { a -> (0 until a.length()).map(a::optString) }.orEmpty(), it.optInt("total"), it.optInt("have"),
                    it.optJSONArray("running")?.let { a -> (0 until a.length()).map(a::optString).toSet() }.orEmpty(), it.optLong("ok"))
            }
        }.getOrDefault(emptyList())

    /** What starts Claude Code there, with [claude] as it would start here. */
    fun command(
        device: ChatDevice,
        cwd: String,
        claude: String,
        waitForVpn: Boolean,
    ): String {
        // Its own shell, as at its terminal, where Claude Code is found; the Keychain is shut over ssh, so the login is a token's.
        val there = "export PATH=\"\$HOME/.local/bin:/opt/homebrew/bin:/usr/local/bin:\$PATH\"; [ -f ~/.claude/$TOKEN_FILE ] && . ~/.claude/$TOKEN_FILE; " +
            "cd ${shellQuote(cwd)} 2>/dev/null || cd; $claude"
        val ssh = "exec ssh -T -o BatchMode=yes -o ConnectTimeout=10 -o ServerAliveInterval=15 -o ServerAliveCountMax=4 ${shellQuote(device.ssh)} " +
            shellQuote("exec \"\${SHELL:-/bin/sh}\" -lc " + shellQuote(there))
        // A VPN just asked for takes a moment, and its names longer.
        if (!waitForVpn) return ssh
        val host = "\$(ssh -G ${shellQuote(device.ssh)} 2>/dev/null | sed -n 's/^hostname //p' | head -1)"
        return "h=$host; i=0; while [ \$i -lt ${VPN_WAIT_MS / 500} ] && ! getent hosts \"\$h\" >/dev/null 2>&1; do sleep 0.5; i=\$((i+1)); done; $ssh"
    }

    // The VPN: on for a chat there when it's off, and off again once none has needed it for a while, if it was this that turned it on.

    // Kept over a restart of the launcher (an update ends it): it used to forget it had turned the VPN on, and so never turned it off.
    private val kept = context.getSharedPreferences("chat-devices", Context.MODE_PRIVATE)

    private var vpnOurs = kept.getBoolean(VPN_OURS, false)
        set(value) {
            field = value
            kept.edit().putBoolean(VPN_OURS, value).apply()
        }

    /** When it's to go off, by the wall clock: a Handler's wait doesn't count the time the phone sleeps. 0: not yet asked. */
    private var letGoAt = kept.getLong(LET_GO_AT, 0L)
        set(value) {
            field = value
            kept.edit().putLong(LET_GO_AT, value).apply()
        }

    init {
        context.registerNotExported(IntentFilter(Intent.ACTION_SCREEN_ON)) { lookAgain() }
        main.post { lookAgain() }
    }

    /** After a restart or a sleep: what this turned on goes off when it was to, or [LET_GO_MS] from now when no chat said. */
    private fun lookAgain() {
        if (!vpnOurs) return
        if (!vpnUp()) {
            // Turned off meanwhile, by the user or Android.
            vpnOurs = false
            letGoAt = 0L
            return
        }
        val now = System.currentTimeMillis()
        if (letGoAt == 0L) letGoAt = now + LET_GO_MS
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, (letGoAt - now).coerceIn(0L, LET_GO_MS))
    }

    fun vpnUp(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return connectivity.allNetworks.any { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    /** Whether its VPN app is there at all. */
    fun hasVpn(device: ChatDevice) = device.vpn != TAILSCALE || runCatching { context.packageManager.getPackageInfo(TAILSCALE_APP, 0) }.isSuccess

    /** Before a chat there begins; true when it was just asked for and is yet to come up. */
    fun wantVpn(device: ChatDevice): Boolean {
        main.removeCallbacks(letGo)
        letGoAt = 0L
        if (device.vpn != TAILSCALE || vpnUp() || !hasVpn(device)) return false
        tell(CONNECT)
        vpnOurs = true
        return true
    }

    /** A chat there ended: if none runs [LET_GO_MS] from now, what this turned on is turned off. */
    fun ended(running: () -> Boolean) {
        if (!vpnOurs) return
        main.removeCallbacks(letGo)
        stillRunning = running
        letGoAt = System.currentTimeMillis() + LET_GO_MS
        main.postDelayed(letGo, LET_GO_MS)
    }

    private var stillRunning: () -> Boolean = { false }

    private val letGo =
        Runnable {
            if (!vpnOurs || stillRunning()) return@Runnable
            tell(DISCONNECT)
            vpnOurs = false
            letGoAt = 0L
        }

    /** Tailscale takes these from any app (its IPNReceiver), as tasker apps do. */
    internal var tell: (String) -> Unit = { action ->
        runCatching { context.sendBroadcast(Intent(action).setComponent(ComponentName(TAILSCALE_APP, "$TAILSCALE_APP.IPNReceiver"))) }
            .onFailure { Log.w(TAG, "can't tell Tailscale $action", it) }
    }

    companion object {
        private const val TAG = "chat-devices"
        const val SCRIPT = "chat-device.py"
        const val MORE = ""
        private const val LIB = "/usr/local/lib/omalauncher"

        /** Where a device keeps the token Claude Code logs in with over ssh (`claude setup-token`). */
        const val TOKEN_FILE = "omarchat.env"
        const val TAILSCALE = "tailscale"
        const val TAILSCALE_APP = "com.tailscale.ipn"
        const val CONNECT = "$TAILSCALE_APP.CONNECT_VPN"
        const val DISCONNECT = "$TAILSCALE_APP.DISCONNECT_VPN"
        const val SYNC_EVERY = 60_000L
        const val VPN_WAIT_MS = 10_000L
        const val LET_GO_MS = 10 * 60_000L
        private const val VPN_OURS = "vpn_ours"
        private const val LET_GO_AT = "vpn_let_go_at"

        /** ssh's own words when it doesn't get there, before anything of Claude's. */
        private val AWAY = Regex("^ssh: |^kex_exchange_identification|^Connection (closed|reset) by|Could not resolve hostname|Connection timed out|No route to host|Host is down|Network is unreachable|Operation timed out", RegexOption.MULTILINE)

        fun away(said: String) = AWAY.containsMatchIn(said.take(400))
    }
}
