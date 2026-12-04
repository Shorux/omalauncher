package dev.omalauncher.chat

import android.util.Base64
import androidx.annotation.WorkerThread
import dev.omalauncher.voice.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/**
 * Fork: pictures as Claude saw them. Most are drawn to be looked at once, and then go or are drawn over, but the transcript
 * keeps each. They're taken from it into [dir] when they come in sight.
 */
internal class ChatSeen(
    private val dir: File,
) {
    /** Where a transcript's pictures are: from which byte to which. It's gone through only once, from its end back. */
    private class Found(
        var top: Long,
        var bottom: Long,
    ) {
        val at = HashMap<String, Pair<Long, Long>>()
    }

    private val known = HashMap<String, Found>()

    /** One that's been taken out already, or null. */
    fun there(
        step: String,
        path: String,
    ): String? = nameOf(step, path).takeIf { file(it).isFile }

    fun file(name: String) = File(dir, name.removePrefix(SEEN))

    /** What [step] of the chat in [transcript] saw as [path], to be asked for as any other file; null when it isn't there. */
    @WorkerThread
    @Synchronized
    fun take(
        transcript: File,
        step: String,
        path: String,
    ): String? {
        there(step, path)?.let { return it }
        val name = nameOf(step, path)
        return runCatching {
            RandomAccessFile(transcript, "r").use { f ->
                val length = f.length()
                val found = known.getOrPut(transcript.path) { Found(length, length) }
                // Written anew: nothing in it is where it was.
                if (length < found.top) {
                    found.at.clear()
                    found.top = length
                    found.bottom = length
                }
                if (length > found.top) {
                    walk(f, found, length, found.top) { false }
                    found.top = length
                }
                if (step !in found.at) found.bottom = walk(f, found, found.bottom, 0) { step in found.at }
                val (from, to) = found.at[step] ?: return null
                val line = ByteArray((to - from).toInt())
                f.seek(from)
                f.readFully(line)
                val data = pictureIn(JSONObject(String(line, Charsets.UTF_8)), step) ?: return null
                val out = file(name)
                out.parentFile!!.mkdirs()
                clean()
                val tmp = File(out.path + ".part")
                tmp.writeBytes(Base64.decode(data, Base64.DEFAULT))
                if (tmp.renameTo(out)) name else null
            }
        }.getOrNull()
    }

    /** To where it came. */
    private fun walk(
        f: RandomAccessFile,
        found: Found,
        from: Long,
        downTo: Long,
        enough: () -> Boolean,
    ): Long {
        val back = LinesBack(f, from)
        while (back.end > downTo && !enough()) {
            val end = back.end
            val line = back.next() ?: break
            if ("\"type\":\"image\"" !in line) continue
            for (one in ID.findAll(line)) found.at[one.groupValues[1]] = back.end to minOf(end, back.end + MOST)
        }
        return back.end
    }

    private fun clean() {
        val all = dir.listFiles().orEmpty()
        if (all.size > MANY) all.sortedBy { it.lastModified() }.take(all.size - MANY / 2).forEach { it.deleteRecursively() }
    }

    companion object {
        const val SEEN = "seen:/"
        private const val MANY = 300
        private const val MOST = 64L * 1024 * 1024
        private val ID = Regex("\"tool_use_id\":\"([^\"]+)\"")

        private fun nameOf(
            step: String,
            path: String,
        ) = SEEN + step.filter { it.isLetterOrDigit() || it == '_' || it == '-' } + "/" + path.substringAfterLast('/')

        private fun pictureIn(
            line: JSONObject,
            step: String,
        ): String? {
            val content = line.optJSONObject("message")?.optJSONArray("content") ?: return null
            val result = content.objects().firstOrNull { it.optString("tool_use_id") == step } ?: return null
            return (result.opt("content") as? JSONArray)?.objects()?.firstOrNull { it.optString("type") == "image" }?.optJSONObject("source")?.optString("data")?.takeIf { it.isNotEmpty() }
        }
    }
}
