package dev.omalauncher.linux

import android.content.Context
import dev.omalauncher.system.copyText
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.runtime.MediaListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fork: `omalauncher` commands of ours that need only the launcher itself. */
class ForkCommands(
    private val context: Context,
    /** Has the launcher look for a newer one of itself. */
    private val update: () -> Unit,
) {
    val all: Map<String, PhoneCommand> =
        linkedMapOf(
            "copy" to { args -> copy(args.getOrNull(0).orEmpty()) },
            "update" to { _ -> PhoneAnswer.Ok(null).also { update() } },
            "dismiss" to { args -> dismiss(args.filter { it.isNotEmpty() }) },
        )

    /** notifications a program took from their files. */
    private suspend fun dismiss(ids: List<String>): PhoneAnswer {
        if (ids.isEmpty()) return PhoneAnswer.Usage("dismiss: one or more ids")
        val listener = MediaListener.connected ?: return PhoneAnswer.Denied(NOT_ALLOWED.format("notifications"))
        return PhoneAnswer.Ok(Num(withContext(Dispatchers.IO) { NoticeFiles.dismiss(listener, ids) }.toDouble()))
    }

    /** wl-copy opens a window of its own to be let at the clipboard, which takes the keyboard from a field. */
    private fun copy(text: String): PhoneAnswer {
        if (text.isEmpty()) return PhoneAnswer.Usage("copy: a text")
        if (text.length > MAX_COPY) return PhoneAnswer.Usage("copy: $MAX_COPY characters at most")
        context.copyText("Linux", text)
        return PhoneAnswer.Ok(null)
    }

    private companion object {
        const val MAX_COPY = 100_000
    }
}
