package dev.omalauncher.chat

import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Fork: what took long in the chat, in Linux's ~/.local/state/claude-chats/times: there's no other way to see it on the phone. */
internal object ChatTimes {
    @Volatile var file: File? = null

    /** On the screen's thread this much is felt. */
    const val FRAME_MS = 24L
    const val LONG_MS = 150L
    private const val MAX_BYTES = 100_000L

    inline fun <T> of(
        what: String,
        atLeast: Long = LONG_MS,
        about: (T) -> String = { "" },
        work: () -> T,
    ): T {
        val began = System.nanoTime()
        val out = work()
        val ms = (System.nanoTime() - began) / 1_000_000
        if (ms >= atLeast) keep("$what $ms ms ${about(out)}")
        return out
    }

    fun keep(line: String) {
        val to = file ?: return
        writer.execute {
            runCatching {
                to.parentFile?.mkdirs()
                if (to.length() > MAX_BYTES) to.delete()
                to.appendText("${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)} ${line.trim()}\n")
            }
        }
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "chat-times").apply { isDaemon = true } }
}
