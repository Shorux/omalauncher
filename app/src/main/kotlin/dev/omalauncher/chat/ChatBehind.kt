package dev.omalauncher.chat

import android.content.Context
import dev.omalauncher.R
import java.io.File
import java.io.RandomAccessFile

/** Fork: what's known of something Claude left in the background. [output]: the file its words go to, as Linux names it. */
internal class ChatBehind(
    val command: String,
    val began: Long,
    val output: String?,
)

/** [words] to go on with, and what's to be begun again besides. */
internal fun goOnWords(
    context: Context,
    words: Int,
    lost: String,
) = context.getString(words) + if (lost.isBlank()) "" else " " + context.getString(R.string.chat_lost_message, lost)

/** What Claude called the command that has gone on as [id]; empty when that isn't here. */
internal fun nameOf(
    items: List<ChatItem>,
    id: String,
): String {
    if (id.isEmpty()) return ""
    for (item in items.asReversed()) (item as? ChatItem.Tools)?.steps?.firstOrNull { it.act != null && it.result?.contains(id) == true }?.let { return it.act!!.what.ifEmpty { it.detail.lineSequence().first() }.take(80) }
    return ""
}

/** How the task [id] ended, and when; null while it hasn't, or when that isn't known. */
internal fun endOf(
    items: List<ChatItem>,
    id: String,
): Pair<ChatEnded, Long>? {
    for (item in items.asReversed()) (item as? ChatItem.Woke)?.ended?.lastOrNull { it.id == id && it.how != ChatEnded.How.Told }?.let { return it to item.at }
    return null
}

/** All that ended in the background, the newest first, and when. */
internal fun ended(items: List<ChatItem>): List<Pair<ChatEnded, Long>> =
    items
        .filterIsInstance<ChatItem.Woke>()
        .flatMap { woke -> woke.ended.filter { it.how != ChatEnded.How.Told }.map { it to woke.at } }
        .asReversed()
        .let { all -> all.filterIndexed { i, (one, _) -> one.id.isEmpty() || all.indexOfFirst { it.first.id == one.id } == i } }

internal fun behind(
    items: List<ChatItem>,
    id: String,
): ChatBehind? {
    if (id.isEmpty()) return null
    for (item in items.asReversed()) {
        val step = (item as? ChatItem.Tools)?.steps?.firstOrNull { it.act != null && it.result?.contains(id) == true && "/$id.output" in it.result } ?: continue
        return ChatBehind(step.detail, step.at, Regex("(/\\S+/${Regex.escape(id)}\\.output)").find(step.result!!)?.groupValues?.get(1))
    }
    return null
}

/** The last lines of [file] as a terminal would show them; null when it's another agent's own record. */
internal fun lastWords(
    file: File,
    lines: Int = 60,
): String? {
    val text =
        RandomAccessFile(file, "r").use { f ->
            val from = (f.length() - 32 * 1024).coerceAtLeast(0)
            f.seek(from)
            val data = ByteArray((f.length() - from).toInt())
            f.readFully(data)
            String(data, Charsets.UTF_8).let { if (from > 0) it.substringAfter('\n', it) else it }
        }
    if (text.startsWith("{\"")) return null
    return text
        .replace(ESCAPES, "")
        .replace("\r\n", "\n")
        // Not lines(): a lone return isn't a new line, progress is written over itself with it.
        .split('\n')
        .map { it.trimEnd('\r').substringAfterLast('\r').trimEnd() }
        .joinToString("\n")
        .trim('\n')
        .lines()
        .takeLast(lines)
        .joinToString("\n")
}

internal val ESCAPES = Regex("\u001b(\\[[0-9;?]*[ -/]*[@-~]|\\][^\u0007\u001b]*(\u0007|\u001b\\\\)|[@-Z\\\\^_=>])")
