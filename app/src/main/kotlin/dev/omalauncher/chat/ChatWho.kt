package dev.omalauncher.chat

import android.content.Context
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.shellQuote
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Fork: who answers in a chat. Claude Code speaks for itself; the rest through a [bridge] that answers as Claude Code does:
 * assets/codex-chat.py, and assets/acp-chat.py for any that speaks ACP, where one more is a few lines and a try of it.
 */
enum class ChatWho(
    val title: String,
    /** Where what's said goes. */
    val server: String,
    /** As the launcher knows it (AGENTS). */
    val bin: String,
    val login: String,
    private val bridge: String? = null,
    private val named: String = "",
    /** One of these is there when it can answer. */
    private val signs: List<String>,
    /** It says how much of a plan is used. */
    val tellsLimits: Boolean = true,
    /** What's shown of its models before the rest is asked for. */
    val newest: Int = 0,
) {
    /** Installed by the launcher, or by its own installer or npm. */
    Claude("Claude", "Anthropic", "claude", "claude /login", signs = listOf("root/.local/share/mise/shims/claude", "root/.local/bin/claude", "usr/local/bin/claude", "usr/bin/claude")),

    /** It can't without an account. */
    Codex("Codex", "OpenAI", "codex", "codex login", "codex-chat.py", signs = listOf("root/.codex/auth.json"), newest = 4),

    /** It has free models for those without one. */
    OpenCode("OpenCode", "OpenCode", "opencode", "opencode auth login", "acp-chat.py", " opencode", listOf("root/.local/share/mise/shims/opencode", "root/.opencode/bin/opencode", "root/.local/bin/opencode", "usr/local/bin/opencode", "usr/bin/opencode"), tellsLimits = false, newest = 8),
    ;

    /** Nothing looks after what the others would do by themselves: Codex's own checks can't work under proot. */
    val modes get() = if (this == Claude) ChatMode.entries.toList() else ChatMode.entries - ChatMode.Auto

    /** Their files are links to places in Linux, which aren't there as Android sees it. */
    internal fun isThere(proot: Proot) = signs.any { Files.exists(File(proot.rootfs, it).toPath(), LinkOption.NOFOLLOW_LINKS) } && (bridge == null || File(proot.rootfs, "usr/bin/python3").exists())

    /** Null for Claude Code, which is begun with its own options. */
    internal fun run(how: JSONObject) = ask("run")?.let { "$it ${shellQuote(how.toString())}" }

    /** Its models and limits. */
    internal val about get() = ask("about")

    /** It keeps a chat of its own. */
    internal fun delete(id: String) = ask("delete")?.let { "$it ${shellQuote(id)}" }

    private fun ask(what: String) = bridge?.let { "exec python3 $LIB/$it $what$named" }

    /** The app's words are of Claude; of another they say the same. */
    fun said(words: String) = if (this == Claude) words else words.replace("Claude Code", title).replace("Claude", title)

    /** What's put into the words may have that name in it, too, and keeps it. */
    fun words(
        context: Context,
        id: Int,
        vararg with: Any,
    ): String = if (this == Claude) context.getString(id, *with) else said(context.getString(id)).let { if (with.isEmpty()) it else it.format(context.resources.configuration.locales[0], *with) }

    companion object {
        private const val LIB = "/usr/local/lib/omalauncher"

        fun managed(
            context: Context,
            proot: Proot,
        ) = (entries.mapNotNull { it.bridge } + ChatDevices.SCRIPT).map { Managed.asset(context, it, File(proot.rootfs, "${LIB.drop(1)}/$it"), Policy.Owned, executable = true) }

        fun named(name: String?) = entries.firstOrNull { it.name == name } ?: Claude

        /** Whose words these are, where they name who it is. */
        fun of(
            text: String,
            words: String,
        ) = entries.firstOrNull { text.startsWith(it.said(words)) }
    }
}
