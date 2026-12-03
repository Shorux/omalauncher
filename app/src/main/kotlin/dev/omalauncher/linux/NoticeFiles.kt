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
import java.util.concurrent.Executors

private const val TAG = "notices"

/**
 * Fork: notifications for a program in Linux. ~/.config/omalauncher/notices names the apps, a package per line; each
 * notification one of them posts becomes a JSON file in ~/.local/state/omalauncher/notices, which the program deletes.
 * Without that list nothing is written. One posted while the launcher wasn't running is written when it's back, if it's
 * still in the shade.
 */
object NoticeFiles {
    private const val MAX_WAITING = 500
    private const val MAX_SEEN = 400

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "notices").apply { isDaemon = true } }

    fun connected(listener: NotificationListenerService) {
        val shown = runCatching { listener.activeNotifications }.getOrNull().orEmpty()
        for (sbn in shown.sortedBy { it.postTime }) posted(listener, sbn)
    }

    fun posted(
        context: Context,
        sbn: StatusBarNotification,
    ) {
        val files = context.applicationContext.filesDir
        worker.execute { runCatching { take(files, sbn) }.onFailure { Log.w(TAG, "${sbn.packageName}: not written", it) } }
    }

    private fun take(
        files: File,
        sbn: StatusBarNotification,
    ) {
        val home = File(files, "arch/root")
        if (sbn.packageName !in packages(File(home, ".config/omalauncher/notices"))) return
        val n = sbn.notification
        val skipped = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE
        if (n.flags and skipped != 0 || sbn.user != Process.myUserHandle()) return
        val words = { name: String -> n.extras.getCharSequence(name)?.toString().orEmpty() }
        val title = words(Notification.EXTRA_TITLE)
        val text = words(Notification.EXTRA_BIG_TEXT).ifBlank { words(Notification.EXTRA_TEXT) }
        if (title.isBlank() && text.isBlank()) return

        // An app may post the same notification again, only to update it.
        val made = if (n.`when` > 0) n.`when` else sbn.postTime
        val mark = mark("${sbn.key}\n$made\n$title\n$text")
        val seenFile = File(files, "notices-seen")
        val seen = if (seenFile.isFile) seenFile.readLines() else emptyList()
        if (mark in seen) return

        val dir = File(home, ".local/state/omalauncher/notices")
        if (!dir.isDirectory) {
            dir.mkdirs()
            dir.setReadable(false, false)
            dir.setReadable(true, true)
            dir.setExecutable(false, false)
            dir.setExecutable(true, true)
        }
        if (dir.list().orEmpty().size >= MAX_WAITING) {
            Log.w(TAG, "nobody takes them: $MAX_WAITING are waiting")
            return
        }
        val id = "${sbn.postTime}-$mark"
        val json = JSONObject().put("id", id).put("package", sbn.packageName).put("title", title).put("text", text).put("at", sbn.postTime)
        val part = File(dir, ".$id")
        part.writeText(json.toString())
        check(part.renameTo(File(dir, "$id.json"))) { "can't rename $part" }
        seenFile.writeText((seen + mark).takeLast(MAX_SEEN).joinToString("\n"))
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
