package dev.omalauncher.chat

import android.util.Log
import androidx.annotation.WorkerThread
import dev.omalauncher.linux.Proot
import dev.omalauncher.upgrade.writeAtomically
import org.json.JSONObject
import java.io.File

/** Fork: what Claude Code keeps for all chats, for the settings' screen. */
@WorkerThread
internal class ChatHeld(
    private val proot: Proot,
    private val undo: File,
) {
    /** Bytes. */
    class Room(
        val chats: Long,
        val undo: Long,
        val files: Long,
    )

    private val settings get() = proot.guestFile("$CLAUDE/settings.json")

    /** Claude Code itself erases chats nobody went on with for as many days. */
    fun days(): Int = runCatching { JSONObject(settings!!.readText()).optInt(DAYS, USUAL_DAYS) }.getOrDefault(USUAL_DAYS)

    /** Whether it's written; the rest of the file stays as it is, and one that can't be read isn't touched. */
    fun days(days: Int): Boolean =
        runCatching {
            val file = settings!!.canonicalFile
            val all = if (file.exists()) JSONObject(file.readText()) else JSONObject()
            // Android's own writer escapes each slash.
            writeAtomically(file, (all.put(DAYS, days).toString(2).replace("\\/", "/") + "\n").toByteArray())
        }.onFailure { Log.w("chat-held", "can't set how long chats are kept", it) }.isSuccess

    /** Who is logged in. */
    fun account(): String? =
        runCatching { JSONObject(proot.guestFile("${Proot.GUEST_HOME}/.claude.json")!!.readText()).optJSONObject("oauthAccount")?.optString("emailAddress") }.getOrNull()?.ifEmpty { null }

    /** The user's words to Claude for all chats: there to be written, if there are none yet. */
    fun rules(): String {
        runCatching {
            proot.guestFile(RULES)!!.let {
                it.parentFile?.mkdirs()
                it.createNewFile()
            }
        }
        return RULES
    }

    fun room() = Room(sizeOf(proot.guestFile("$CLAUDE/projects")), sizeOf(undo), sizeOf(proot.guestFile("${Proot.GUEST_DOWNLOADS}/chat")))

    private fun sizeOf(dir: File?) = dir?.walkTopDown()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

    companion object {
        private const val CLAUDE = "${Proot.GUEST_HOME}/.claude"
        private const val RULES = "$CLAUDE/CLAUDE.md"
        private const val DAYS = "cleanupPeriodDays"
        const val USUAL_DAYS = 30

        /** As long as it's of any use to ask for. */
        const val ALWAYS_DAYS = 3650
    }
}
