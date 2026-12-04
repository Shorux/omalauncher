package dev.omalauncher.linux

import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.concurrent.Executors
import kotlin.math.abs

private const val TAG = "notices"

/**
 * Fork: notifications for a program in Linux. ~/.config/omalauncher/notices names the apps, a package per line; each
 * notification one of them posts becomes a JSON file in ~/.local/state/omalauncher/notices, which the program deletes.
 * Without that list nothing is written. One posted while the launcher wasn't running is written when it's back, if it's
 * still in the shade. What came and what was done with it, without its words, is in notices.log next to that folder.
 */
object NoticeFiles {
    private const val MAX_WAITING = 500
    private const val MAX_SEEN = 400
    private const val MAX_LOG = 64 * 1024L

    // A summary and the notification it sums up say the same at the same time.
    private const val TOGETHER_MS = 10_000L

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "notices").apply { isDaemon = true } }

    /** When each app last said these words; only the worker touches it. */
    private val said = HashMap<String, Long>()

    fun connected(listener: NotificationListenerService) {
        val shown = runCatching { listener.activeNotifications }.getOrNull().orEmpty()
        for (sbn in shown.sortedBy { it.postTime }) posted(listener, sbn)
    }

    fun posted(
        context: Context,
        sbn: StatusBarNotification,
    ) {
        val files = context.applicationContext.filesDir
        worker.execute {
            runCatching { take(files, sbn) }
                .onSuccess { done -> if (done != null) note(files, sbn, done) }
                .onFailure {
                    Log.w(TAG, "${sbn.packageName}: not written", it)
                    note(files, sbn, "not written: ${it.javaClass.simpleName}")
                }
        }
    }

    private fun note(
        files: File,
        sbn: StatusBarNotification,
        done: String,
    ) = runCatching {
        val log = File(files, "arch/root/.local/state/omalauncher/notices.log")
        log.parentFile?.mkdirs()
        if (log.length() > MAX_LOG) log.renameTo(File(log.path + ".1"))
        log.appendText("${LocalDateTime.now().withNano(0)} ${sbn.packageName} flags=${sbn.notification.flags.toString(16)} $done\n")
    }

    /** What was done with it; null when its app isn't in the list. */
    private fun take(
        files: File,
        sbn: StatusBarNotification,
    ): String? {
        val home = File(files, "arch/root")
        if (sbn.packageName !in packages(File(home, ".config/omalauncher/notices"))) return null
        val n = sbn.notification
        // Summaries and ongoing ones are taken too: some apps mark all they post so.
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return "skipped: a service's"
        if (sbn.user != Process.myUserHandle()) return "skipped: another profile's"
        val (title, text) = words(n)
        if (title.isBlank() && text.isBlank()) return "skipped: no words"

        // An app may post the same notification again, only to update it.
        val mark = mark(sbn)
        val seenFile = File(files, "notices-seen")
        val seen = if (seenFile.isFile) seenFile.readLines() else emptyList()
        if (mark in seen) return "skipped: seen"
        val same = mark("${sbn.packageName}\n$title\n$text")
        if (said[same]?.let { abs(sbn.postTime - it) < TOGETHER_MS } == true) return "skipped: said just now"

        val dir = File(home, ".local/state/omalauncher/notices")
        if (!dir.isDirectory) {
            dir.mkdirs()
            dir.setReadable(false, false)
            dir.setReadable(true, true)
            dir.setExecutable(false, false)
            dir.setExecutable(true, true)
        }
        if (dir.list().orEmpty().size >= MAX_WAITING) {
            return "skipped: $MAX_WAITING are waiting, nobody takes them"
        }
        val id = "${sbn.postTime}-$mark"
        val json = JSONObject().put("id", id).put("package", sbn.packageName).put("title", title).put("text", text).put("at", sbn.postTime)
        val part = File(dir, ".$id")
        part.writeText(json.toString())
        check(part.renameTo(File(dir, "$id.json"))) { "can't rename $part" }
        seenFile.writeText((seen + mark).takeLast(MAX_SEEN).joinToString("\n"))
        said.values.removeAll { sbn.postTime - it > TOGETHER_MS }
        said[same] = sbn.postTime
        return "written"
    }

    /**
     * Takes away the notifications these files were of, with any of the same app saying the same at that time. One whose
     * words have changed since stays, as does one the phone won't let be swiped away. How many went.
     */
    fun dismiss(
        listener: NotificationListenerService,
        ids: List<String>,
    ): Int {
        val listed = packages(File(listener.applicationContext.filesDir, "arch/root/.config/omalauncher/notices"))
        val shown = listener.activeNotifications.orEmpty().filter { it.packageName in listed && it.isClearable }
        val marks = ids.mapTo(HashSet()) { it.substringAfterLast('-') }
        val taken = shown.filter { mark(it) in marks }
        val gone =
            shown.filter { one ->
                taken.any { it.packageName == one.packageName && words(it.notification) == words(one.notification) && abs(it.postTime - one.postTime) < TOGETHER_MS }
            }
        for (sbn in gone) listener.cancelNotification(sbn.key)
        return gone.size
    }

    private fun words(n: Notification): Pair<String, String> {
        val extra = { name: String -> n.extras.getCharSequence(name)?.toString().orEmpty() }
        val text =
            extra(Notification.EXTRA_BIG_TEXT)
                .ifBlank { extra(Notification.EXTRA_TEXT) }
                .ifBlank { n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n").orEmpty() }
                .ifBlank { n.tickerText?.toString().orEmpty() }
        return extra(Notification.EXTRA_TITLE) to text
    }

    private fun mark(sbn: StatusBarNotification): String {
        val made = if (sbn.notification.`when` > 0) sbn.notification.`when` else sbn.postTime
        val (title, text) = words(sbn.notification)
        return mark("${sbn.key}\n$made\n$title\n$text")
    }

    internal fun packages(list: File): Set<String> =
        if (!list.isFile) {
            emptySet()
        } else {
            list.readLines().map { it.substringBefore('#').trim() }.filterTo(HashSet()) { it.isNotEmpty() }
        }

    internal fun mark(words: String): String =
        MessageDigest.getInstance("SHA-256").digest(words.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
}
