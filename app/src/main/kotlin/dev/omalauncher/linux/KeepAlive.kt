package dev.omalauncher.linux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.FileObserver
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import dev.omalauncher.system.registerNotExported
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import java.io.File
import kotlin.concurrent.thread

private const val TAG = "keepalive"

/**
 * Fork: programs that should always be there (Claude's Remote Control, an Orca server), and a processor that stays on
 * only while Claude works.
 *
 * Every executable in ~/.config/omalauncher/background runs while Linux does. Android kills Linux processes when memory
 * is short; one that ended is started again, after a growing pause, or at once when the screen turns on.
 *
 * Claude Code's hooks (omalauncher-awake) keep a file per working session in the runtime dir's awake/. A wake lock is
 * held while one is there, so an answer isn't cut off by the screen turning off, and an idle Claude costs nothing.
 */
class KeepAlive(
    private val context: Context,
    private val proot: Proot,
) {
    private val programs = File(proot.rootfs, "root/.config/omalauncher/background")
    private val leases = File(proot.runtimeDir, "awake")

    private val lock = Object()

    // All under lock.
    private var linux = false
    private var screenOns = 0
    private val running = HashMap<String, Process?>()

    private var started = false
    private var receiver: BroadcastReceiver? = null
    private val observers = ArrayList<FileObserver>()

    fun managed(): List<Managed> =
        listOf(
            Managed.asset(context, "$COMMAND.sh", File(proot.rootfs, "usr/local/bin/$COMMAND"), Policy.Owned, executable = true),
            Managed.text(File(proot.rootfs, "etc/claude-code/managed-settings.d/omalauncher.json"), Policy.Owned) { HOOKS },
        )

    @MainThread
    fun linuxChanged(on: Boolean) {
        if (on) start()
        synchronized(lock) {
            linux = on
            lock.notifyAll()
        }
    }

    private fun start() {
        if (started) return
        started = true
        programs.mkdirs()
        leases.mkdirs()
        receiver =
            context.registerNotExported(IntentFilter(Intent.ACTION_SCREEN_ON)) {
                synchronized(lock) {
                    screenOns++
                    lock.notifyAll()
                }
            }
        for (dir in listOf(programs, leases)) {
            observers +=
                object : FileObserver(dir, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or ATTRIB) {
                    override fun onEvent(
                        event: Int,
                        path: String?,
                    ) = synchronized(lock) { lock.notifyAll() }
                }.also { it.startWatching() }
        }
        thread(name = "keepalive", isDaemon = true) { watchPrograms() }
        thread(name = "awake", isDaemon = true) { watchLeases() }
    }

    private fun wanted(name: String) = linux && File(programs, name).let { it.isFile && it.canExecute() }

    private fun watchPrograms() {
        synchronized(lock) {
            while (true) {
                if (linux) {
                    for (name in programs.list().orEmpty()) {
                        if (name.startsWith(".") || !NAME.matches(name) || name in running || !wanted(name)) continue
                        running[name] = null
                        thread(name = "keep-$name", isDaemon = true) { keep(name) }
                    }
                }
                for ((name, process) in running) {
                    if (process != null && !wanted(name)) thread(isDaemon = true) { killTree(process) }
                }
                lock.wait()
            }
        }
    }

    private fun keep(name: String) {
        var pause = FIRST_PAUSE_MS
        while (true) {
            synchronized(lock) {
                if (!wanted(name)) {
                    running.remove(name)
                    return
                }
            }
            val began = SystemClock.elapsedRealtime()
            val code =
                runCatching {
                    val p = proot.process("cd; exec ${Proot.GUEST_HOME}/.config/omalauncher/background/$name").start()
                    synchronized(lock) { running[name] = p }
                    p.inputStream.bufferedReader().use { out -> while (out.readLine() != null) Unit }
                    // Killed by Android, proot leaves its programs running untraced, with their locks and ports.
                    p.waitFor().also { if (it != 0) killTree(p) }
                }.getOrElse { -1 }
            val ran = SystemClock.elapsedRealtime() - began
            if (ran > STEADY_MS) pause = FIRST_PAUSE_MS
            Log.w(TAG, "$name exited $code after ${ran / 1000} s; again in ${pause / 1000} s")
            synchronized(lock) {
                running[name] = null
                val seen = screenOns
                val until = SystemClock.elapsedRealtime() + pause
                while (wanted(name) && screenOns == seen) {
                    val left = until - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    lock.wait(left)
                }
            }
            pause = (pause * 2).coerceAtMost(LAST_PAUSE_MS)
        }
    }

    private fun watchLeases() {
        val wake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omalauncher:claude").apply { setReferenceCounted(false) }
        var until = 0L
        // Under lock, so a file made while they're looked at isn't missed.
        synchronized(lock) {
            while (true) {
                val working = leases.listFiles().orEmpty().count(::alive) > 0
                val now = SystemClock.elapsedRealtime()
                if (working) until = now + GRACE_MS
                val hold = now < until && !batteryLow()
                if (hold != wake.isHeld) Log.i(TAG, if (hold) "Claude works: awake" else "Claude is idle: may sleep")
                // The timeout lets go of it if this thread ever can't.
                if (hold) wake.acquire(CHECK_MS * 3) else if (wake.isHeld) wake.release()
                lock.wait(if (now < until) CHECK_MS else IDLE_CHECK_MS)
            }
        }
    }

    fun claudeWorks(): Boolean = synchronized(lock) { leases.listFiles().orEmpty().count(::alive) > 0 }

    /** A killed claude leaves its file, and so does a turn interrupted with Esc, which runs no hook: that one runs out. */
    private fun alive(lease: File): Boolean {
        val pid = runCatching { lease.readText().trim().toIntOrNull() }.getOrNull()
        val age = System.currentTimeMillis() - lease.lastModified()
        // Just created, not written yet.
        if (pid == null) return age < GRACE_MS
        if (age < LEASE_MS && File("/proc/$pid").exists()) return true
        lease.delete()
        return false
    }

    private fun batteryLow(): Boolean {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0 && level < LOW_BATTERY
    }

    private companion object {
        const val COMMAND = "omalauncher-awake"

        val NAME = Regex("[A-Za-z0-9._-]+")

        const val FIRST_PAUSE_MS = 2_000L
        const val LAST_PAUSE_MS = 5 * 60_000L
        const val STEADY_MS = 2 * 60_000L

        /** After an answer, for its notification to go out and a quick reply to come in. */
        const val GRACE_MS = 2 * 60_000L

        /** Renewed by every tool call, so only a single step longer than this loses it. */
        const val LEASE_MS = 20 * 60_000L

        const val CHECK_MS = 60_000L
        const val IDLE_CHECK_MS = 30 * 60_000L

        const val LOW_BATTERY = 15

        private fun hook(state: String) = """[{"hooks":[{"type":"command","command":"$COMMAND $state","timeout":5}]}]"""

        val HOOKS =
            """{"hooks":{"UserPromptSubmit":${hook("on")},"PreToolUse":${hook("on")},"PostToolUse":${hook("on")},""" +
                """"Stop":${hook("off")},"StopFailure":${hook("off")},"SessionEnd":${hook("off")}}}""" + "\n"
    }
}
