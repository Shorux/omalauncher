package dev.omalauncher.chat

import java.io.File
import java.io.RandomAccessFile

/**
 * Fork: how much of a transcript was read. They only grow, and some are tens of megabytes, so the next time only what's
 * new in it is read ([ChatSpent], [ChatCreated]).
 */
internal open class SoFar(
    var upTo: Long,
    /** What's right before that place: another there means it was written anew. */
    var end: Int,
) {
    /** Whether there was more in it. [anew]: all that was taken from it before is to be forgotten. A line is so many bytes of the array. */
    fun goOn(
        file: File,
        anew: () -> Unit,
        take: (ByteArray, Int) -> Unit,
    ): Boolean =
        RandomAccessFile(file, "r").use { f ->
            val length = f.length()
            if (length < upTo || upTo > 0 && before(f, upTo) != end) {
                upTo = 0
                anew()
            }
            if (length == upTo) return false
            f.seek(upTo)
            val part = ByteArray(PART)
            var line = ByteArray(PART)
            var n = 0
            var at = upTo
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
                        take(line, n + i - from)
                    }
                    n = 0
                    from = i + 1
                    upTo = at + from
                }
                val left = got - from
                if (n + left <= LONGEST) {
                    if (n + left > line.size) line = line.copyOf(maxOf(n + left, line.size * 2))
                    part.copyInto(line, n, from, got)
                }
                n += left
                at += got
            }
            end = before(f, upTo)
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

    private companion object {
        const val PART = 1 shl 18
        const val LONGEST = 4 shl 20
        const val NEWLINE = '\n'.code.toByte()
    }
}

/** Among its first [size] bytes. */
internal fun ByteArray.has(
    what: ByteArray,
    size: Int,
): Boolean {
    for (i in 0..size - what.size) if (this[i] == what[0] && what.indices.all { this[i + it] == what[it] }) return true
    return false
}
