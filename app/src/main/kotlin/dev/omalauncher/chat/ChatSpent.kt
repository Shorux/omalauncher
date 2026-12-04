package dev.omalauncher.chat

import android.util.Log
import androidx.annotation.WorkerThread
import dev.omalauncher.upgrade.writeAtomically
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/**
 * Fork: how much of the plan each chat with Claude took, its agents with it, by what the transcripts say of each answer.
 * How the plan itself counts isn't told: these are the prices of Claude's API, so only shares are shown. The transcripts are
 * hundreds of megabytes, and only grow: what was read of each is kept in [kept], and the next time only the rest is read.
 */
internal class ChatSpent(
    private val projects: File,
    private val kept: File,
) {
    private class Answer(
        val at: Long,
        val cost: Double,
    )

    private class Read(
        var upTo: Long = 0,
        /** What's right before that place: another there means it was written anew. */
        var end: Int = 0,
        val answers: LinkedHashMap<String, Answer> = LinkedHashMap(),
    )

    private var known: HashMap<String, Read>? = null

    /** The cost of each chat since each of [times], the dearest first. */
    @WorkerThread
    @Synchronized
    fun since(
        vararg times: Long,
        now: Long = System.currentTimeMillis(),
    ): List<List<Pair<String, Double>>> {
        val all = known ?: restore().also { known = it }
        val from = minOf(times.min(), now - KEEP_MS)
        val files = projects.walkTopDown().filter { it.name.endsWith(".jsonl") && it.lastModified() >= from && it.isFile }.sortedBy { it.lastModified() }.toList()
        val names = files.map { it.relativeTo(projects).path }
        var new = all.keys.retainAll(names.toSet())
        for ((i, file) in files.withIndex()) {
            val read = all.getOrPut(names[i]) { Read() }
            new = runCatching { goOn(file, read) }.onFailure { Log.w(TAG, "can't read ${file.name}", it) }.getOrDefault(false) || new
            read.answers.values.removeAll { it.at < from }
        }
        if (new) runCatching { keep(all) }.onFailure { Log.w(TAG, "can't keep it", it) }
        // A chat that went on from another has its answers, too: they're the first one's.
        val counted = HashSet<String>()
        val costs = times.map { HashMap<String, Double>() }
        for (name in names) {
            val chat = name.substringAfter('/').substringBefore('/').removeSuffix(".jsonl")
            for ((id, answer) in all.getValue(name).answers) {
                if (!counted.add(id)) continue
                for ((i, time) in times.withIndex()) if (answer.at >= time) costs[i].merge(chat, answer.cost, Double::plus)
            }
        }
        return costs.map { c -> c.toList().sortedByDescending { it.second } }
    }

    private fun goOn(
        file: File,
        read: Read,
    ): Boolean =
        RandomAccessFile(file, "r").use { f ->
            val length = f.length()
            if (length < read.upTo || read.upTo > 0 && before(f, read.upTo) != read.end) {
                read.upTo = 0
                read.answers.clear()
            }
            if (length == read.upTo) return false
            f.seek(read.upTo)
            val part = ByteArray(PART)
            var line = ByteArray(PART)
            var n = 0
            var at = read.upTo
            while (true) {
                val got = f.read(part)
                if (got <= 0) break
                var from = 0
                for (i in 0 until got) {
                    if (part[i] != NEWLINE) continue
                    // One with a picture is long, and no answer.
                    if (n + i - from <= LONGEST) {
                        if (n + i - from > line.size) line = line.copyOf(n + i - from)
                        part.copyInto(line, n, from, i)
                        take(line, n + i - from, read)
                    }
                    n = 0
                    from = i + 1
                    read.upTo = at + from
                }
                val left = got - from
                if (n + left <= LONGEST) {
                    if (n + left > line.size) line = line.copyOf(maxOf(n + left, line.size * 2))
                    part.copyInto(line, n, from, got)
                }
                n += left
                at += got
            }
            read.end = before(f, read.upTo)
            true
        }

    private fun before(
        f: RandomAccessFile,
        at: Long,
    ): Int {
        val bytes = ByteArray(minOf(at, 200L).toInt())
        f.seek(at - bytes.size)
        f.readFully(bytes)
        return bytes.contentHashCode()
    }

    private fun take(
        line: ByteArray,
        size: Int,
        read: Read,
    ) {
        if (!line.has(USAGE, size) || !line.has(ANSWER, size)) return
        val o = runCatching { JSONObject(String(line, 0, size)) }.getOrNull()?.takeIf { it.optString("type") == "assistant" } ?: return
        val message = o.optJSONObject("message") ?: return
        val usage = message.optJSONObject("usage") ?: return
        val at = runCatching { Instant.parse(o.optString("timestamp")).toEpochMilli() }.getOrNull() ?: return
        // Each part of an answer has a line, with what the whole took so far.
        val id = message.optString("id").ifEmpty { return }
        val cost = cost(message.optString("model"), usage)
        if (cost > 0) read.answers[id] = Answer(at, cost)
    }

    private fun ByteArray.has(
        what: ByteArray,
        size: Int,
    ): Boolean {
        for (i in 0..size - what.size) if (this[i] == what[0] && what.indices.all { this[i + it] == what[it] }) return true
        return false
    }

    private fun keep(all: Map<String, Read>) =
        writeAtomically(
            kept,
            buildString {
                append(FORMAT).append('\n')
                for ((name, read) in all) {
                    append(read.upTo).append('\t').append(read.end).append('\t').append(name).append('\n')
                    for ((id, a) in read.answers) append('\t').append(a.at).append('\t').append(a.cost).append('\t').append(id).append('\n')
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
                    val p = line.split('\t', limit = 4)
                    if (p[0].isEmpty()) {
                        read.answers[p[3]] = Answer(p[1].toLong(), p[2].toDouble())
                    } else {
                        read = Read(p[0].toLong(), p[1].toInt())
                        all[p.drop(2).joinToString("\t")] = read
                    }
                }
            }
            all
        }.getOrElse { HashMap() }
    }

    companion object {
        private const val TAG = "chat-spent"
        private const val KEEP_MS = 8 * 24 * 3600_000L
        private const val PART = 1 shl 18
        private const val LONGEST = 4 shl 20
        private const val NEWLINE = '\n'.code.toByte()

        /** To be changed with the prices: what's kept is counted by them. */
        private const val FORMAT = "1"
        private val USAGE = "\"usage\":{".toByteArray()
        private val ANSWER = "\"type\":\"assistant\"".toByteArray()

        /** In dollars for a million tokens, as Claude Code 2.1.334 has them: of what's asked, and of it read again from the cache. */
        fun cost(
            model: String,
            usage: JSONObject,
        ): Double {
            val again = usage.optDouble("cache_read_input_tokens", 0.0)
            val kept = usage.optDouble("cache_creation_input_tokens", 0.0)
            val briefly = usage.optJSONObject("cache_creation")?.optDouble("ephemeral_5m_input_tokens", 0.0) ?: 0.0
            val new = usage.optDouble("input_tokens", 0.0)
            val (asked, cached) =
                when {
                    "haiku" in model -> if (again + kept + new > 100_000) 0.5 to 0.05 else 0.1 to 0.01
                    "sonnet" in model -> 2.0 to 0.1
                    "fable" in model || "mythos" in model -> 8.0 to 0.2
                    "opus" in model -> 4.0 to 0.2
                    // Claude Code's own notes have no model.
                    else -> return 0.0
                }
            return (asked * (new + 1.25 * briefly + 2 * (kept - briefly) + 5 * usage.optDouble("output_tokens", 0.0)) + cached * again) / 1e6
        }
    }
}
