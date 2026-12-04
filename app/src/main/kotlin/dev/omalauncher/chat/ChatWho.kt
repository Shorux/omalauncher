package dev.omalauncher.chat

import android.content.Context
import dev.omalauncher.linux.Proot
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import java.io.File

/** Fork: who answers in a chat. Codex is spoken to through assets/codex-chat.py, which answers as Claude Code does. */
enum class ChatWho(
    val title: String,
    val server: String,
) {
    Claude("Claude", "Anthropic"),
    Codex("Codex", "OpenAI"),
    ;

    val other get() = if (this == Claude) Codex else Claude

    /** Nothing looks after what Codex would do by itself: its own checks can't work under proot. */
    val modes get() = if (this == Claude) ChatMode.entries.toList() else ChatMode.entries - ChatMode.Auto

    /** The app's words are of Claude; of another they say the same. */
    fun said(words: String) = if (this == Claude) words else words.replace("Claude Code", title).replace("Claude", title)

    /** What's put into the words may have that name in it, too, and keeps it. */
    fun words(
        context: Context,
        id: Int,
        vararg with: Any,
    ): String = if (this == Claude) context.getString(id, *with) else said(context.getString(id)).let { if (with.isEmpty()) it else it.format(context.resources.configuration.locales[0], *with) }

    companion object {
        const val BRIDGE = "/usr/local/lib/omalauncher/codex-chat.py"

        fun managed(
            context: Context,
            proot: Proot,
        ) = listOf(Managed.asset(context, "codex-chat.py", File(proot.rootfs, BRIDGE.drop(1)), Policy.Owned, executable = true))

        fun named(name: String?) = entries.firstOrNull { it.name == name } ?: Claude
    }
}
