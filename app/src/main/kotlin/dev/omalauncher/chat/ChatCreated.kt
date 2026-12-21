package dev.omalauncher.chat

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.upgrade.writeAtomically
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** A file Claude made, and the chat it was made in last. */
@Immutable
data class Created(
    val path: String,
    val at: Long,
    val chat: String,
) {
    val picture get() = isImage(path)
}

/**
 * Fork: what Claude made in the chats on this phone, by their transcripts: files it wrote, those it gave the user, and
 * pictures it showed in its answers. Made by a command and never shown or given, one isn't told from what the command
 * needed for itself, so it isn't here. What was read of each transcript is kept in [kept].
 */
class ChatCreated internal constructor(
    private val projects: File,
    private val kept: File,
    /** Linux's file as Android has it. */
    private val place: (String) -> File?,
) {
    private class Read(
        upTo: Long = 0,
        end: Int = 0,
    ) : SoFar(upTo, end) {
        val made = LinkedHashMap<String, Long>()
    }

    /** The newest first, those that are still there; null until it's known. */
    var all by mutableStateOf<List<Created>?>(null)
        internal set

    private var known: HashMap<String, Read>? = null
    private val one = Mutex()

    suspend fun look() =
        withContext(Dispatchers.IO) {
            one.withLock {
                val reads = known ?: restore().also { known = it }
                val files = projects.walkTopDown().filter { it.name.endsWith(".jsonl") && it.isFile }.map { it to it.lastModified() }.sortedByDescending { it.second }.map { it.first }.toList()
                val names = files.map { it.relativeTo(projects).path }
                var new = reads.keys.retainAll(names.toSet())
                var told = System.currentTimeMillis()
                try {
                    for ((i, file) in files.withIndex()) {
                        ensureActive()
                        val read = reads.getOrPut(names[i]) { Read() }
                        new = runCatching { read.goOn(file, read.made::clear) { line, size -> take(line, size, read) } }.onFailure { Log.w(TAG, "can't read ${file.name}", it) }.getOrDefault(false) || new
                        // The first time takes a while: the newest are there meanwhile.
                        if (all.isNullOrEmpty() && System.currentTimeMillis() - told > 700) {
                            tell(reads)?.takeIf { it.isNotEmpty() }?.let { all = it }
                            told = System.currentTimeMillis()
                        }
                    }
                    all = tell(reads)
                } finally {
                    if (new) runCatching { keep(reads) }.onFailure { Log.w(TAG, "can't keep it", it) }
                }
            }
        }

    private fun tell(reads: Map<String, Read>): List<Created>? {
        val last = HashMap<String, Created>()
        for ((name, read) in reads) {
            val chat = name.substringAfter('/').substringBefore('/').removeSuffix(".jsonl")
            for ((path, at) in read.made) if ((last[path]?.at ?: -1) < at) last[path] = Created(path, at, chat)
        }
        return last.values.filter { place(it.path)?.isFile == true }.sortedByDescending { it.at }
    }

    private fun take(
        line: ByteArray,
        size: Int,
        read: Read,
    ) {
        if (!line.has(ANSWER, size) || WORDS.none { line.has(it, size) }) return
        val o = runCatching { JSONObject(String(line, 0, size)) }.getOrNull()?.takeIf { it.optString("type") == "assistant" } ?: return
        val parts = o.optJSONObject("message")?.optJSONArray("content") ?: return
        val at = runCatching { Instant.parse(o.optString("timestamp")).toEpochMilli() }.getOrNull() ?: return
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val input = part.optJSONObject("input")
            val paths =
                when {
                    part.optString("type") == "text" -> picturesIn(part.optString("text"))
                    input == null -> continue
                    part.optString("name") == "Write" -> listOf(input.optString("file_path"))
                    part.optString("name") == SEND_FILE -> input.optJSONArray("files")?.let { files -> List(files.length(), files::optString) }.orEmpty()
                    else -> continue
                }
            for (path in paths) if (path.startsWith("/") && !own(path)) read.made[path] = at
        }
    }

    /** What Claude keeps for itself, and what's there for a while only. */
    private fun own(path: String) = '\t' in path || '\n' in path || OWN.any(path::startsWith) || OWN_IN.any { it in path }

    private fun keep(all: Map<String, Read>) =
        writeAtomically(
            kept,
            buildString {
                append(FORMAT).append('\n')
                for ((name, read) in all) {
                    append(read.upTo).append('\t').append(read.end).append('\t').append(name).append('\n')
                    for ((path, at) in read.made) append('\t').append(at).append('\t').append(path).append('\n')
                }
            }.toByteArray(),
        )

    private fun restore(): HashMap<String, Read> {
        val all = HashMap<String, Read>()
        if (!kept.isFile) return all
        return runCatching {
            kept.useLines { lines ->
                var read = Read()
                for ((i, line) in lines.withIndex()) {
                    if (i == 0) {
                        if (line != FORMAT) return@useLines
                        continue
                    }
                    val p = line.split('\t', limit = 3)
                    if (p[0].isEmpty()) {
                        read.made[p[2]] = p[1].toLong()
                    } else {
                        read = Read(p[0].toLong(), p[1].toInt())
                        all[p[2]] = read
                    }
                }
            }
            all
        }.getOrElse { HashMap() }
    }

    private companion object {
        const val TAG = "chat-created"

        /** To be changed with what's taken. */
        const val FORMAT = "1"
        val ANSWER = "\"type\":\"assistant\"".toByteArray()
        val WORDS = listOf("\"Write\"", "\"$SEND_FILE\"", "](/", "](</").map { it.toByteArray() }
        val OWN = listOf("/tmp/", "/run/", "/var/", "/proc/", "/root/.claude/", "/root/.cache/", "/root/.codex/")
        val OWN_IN = listOf("/node_modules/", "/.git/")
    }
}
