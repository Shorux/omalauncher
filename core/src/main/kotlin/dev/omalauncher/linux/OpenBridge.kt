package dev.omalauncher.linux

import android.content.Context
import android.system.Os
import android.util.Log
import dev.omalauncher.LogText
import dev.omalauncher.system.openUrl
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import java.io.File
import kotlin.concurrent.thread

private const val TAG = "open"

/**
 * `xdg-open` for the guest: URLs are written to a FIFO in the shared runtime
 * dir and opened with Android's browser. That's what makes agent logins work:
 * the OAuth page opens on the phone and redirects back to the agent's
 * localhost listener, since the guest shares the phone's network.
 */
class OpenBridge(
    private val context: Context,
    private val proot: Proot,
    private val onOpenFiles: ((String) -> Unit)?,
    private val onOpenVoice: () -> Unit,
    private val onOpenTerminal: (() -> Unit)?,
    private val onEdit: (String, String) -> Unit,
    private val onOpenChat: (String?) -> Unit,
    /** A chat's id, the words, and whether it answers without a notification. */
    private val onSayInChat: (String, String, Boolean) -> Unit,
    /** The words, and the folder it's to be in, if one was said. */
    private val onBeginChat: (String, String?) -> Unit,
) {
    private val fifo = File(proot.runtimeDir, "open.fifo")
    private val guestFifo = "${Proot.GUEST_RUNTIME_DIR}/${fifo.name}"

    private var started = false

    fun start() {
        if (started) return
        started = true
        fifo.delete()
        thread(name = "open-bridge", isDaemon = true) {
            while (true) {
                // Each writer closes the FIFO after one URL; reopen for the next.
                try {
                    if (!fifo.exists()) Os.mkfifo(fifo.path, "600".toInt(8))
                    fifo.bufferedReader().useLines { lines -> lines.forEach(::open) }
                } catch (e: Exception) {
                    Log.w(TAG, "bridge failed; retrying", e)
                    Thread.sleep(1000)
                }
            }
        }
    }

    private fun open(target: String) {
        val url = target.trim()
        if (url.startsWith(FILES_PREFIX)) return onOpenFiles?.invoke(url.removePrefix(FILES_PREFIX)) ?: Unit
        if (url == VOICE_PREFIX) return onOpenVoice()
        // Fork: chats with Claude Code.
        SAY.matchEntire(url)?.destructured?.let { (id, how, name, folder) ->
            val words = File(proot.runtimeDir, name)
            val text = runCatching { words.readText() }.getOrDefault("")
            words.delete()
            if (text.isBlank() || text.length > MAX_WORDS) return
            if (id == "new") onBeginChat(text, folder.ifEmpty { null }) else onSayInChat(id, text, how == "hush")
            return
        }
        if (url.startsWith(CHAT_PREFIX)) return onOpenChat(url.removePrefix(CHAT_PREFIX).takeIf { CHAT_ID.matches(it) })
        if (url == TERMINAL_PREFIX) return onOpenTerminal?.invoke() ?: Unit
        // Written by the omarchy-edit shim: its reply FIFO (no spaces, made by mktemp) and the file.
        if (url.startsWith(EDIT_PREFIX)) {
            val (reply, path) = url.removePrefix(EDIT_PREFIX).split(' ', limit = 2).takeIf { it.size == 2 } ?: return
            return onEdit(path, proot.guestFile(reply)?.path ?: return)
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            Log.i(TAG, "ignoring non-URL ${LogText.url(url)}")
            return
        }
        if (!context.openUrl(url)) Log.w(TAG, "no browser for ${LogText.url(url)}")
    }

    /** The shims; /usr/local/bin precedes /usr/bin, so xdg-open wins over xdg-utils if that's installed. */
    fun managed(): List<Managed> {
        val bin = File(proot.rootfs, "usr/local/bin")
        return listOfNotNull(
            Managed.text(File(bin, "xdg-open"), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens URLs in the Android browser (see OpenBridge.kt)
                timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "${'$'}1"
                """.trimIndent() + "\n"
            },
            // npm's open package (DeepSeek Harness, agents' logins) runs its own copy of xdg-utils' xdg-open, which
            // skips BROWSER=xdg-open, so as not to call itself, and tries x-www-browser first.
            Managed.text(File(bin, "x-www-browser"), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens URLs in the Android browser, for scripts that look for a browser by this name
                exec xdg-open "${'$'}@"
                """.trimIndent() + "\n"
            },
            Managed.text(File(bin, FILES_COMMAND), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens the launcher's Files app, at a folder if given (see OpenBridge.kt)
                dir=${'$'}(realpath -- "${'$'}{1:-.}" 2>/dev/null) || dir=${'$'}PWD
                [ -d "${'$'}dir" ] || dir=${'$'}(dirname -- "${'$'}dir")
                timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$FILES_PREFIX${'$'}dir"
                """.trimIndent() + "\n"
            }.takeIf { onOpenFiles != null },
            Managed.text(File(bin, CHAT_COMMAND), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens the chats with Claude Code; with a session's id that chat, with "new" a new one.
                # <id> say [hush]: says there what's on stdin, without opening it; hush: no notification of the answer
                # new say [folder]: begins a chat with what's on stdin, and opens it
                if [ "${'$'}2" = say ]; then
                    words=${'$'}(mktemp ${Proot.GUEST_RUNTIME_DIR}/say.XXXXXX) || exit 1
                    cat > "${'$'}words"
                    if [ "${'$'}1" = new ]; then
                        say="new tell ${'$'}{words##*/}${'$'}{3:+ ${'$'}(realpath -- "${'$'}3")}"
                    else
                        say="${'$'}1 ${'$'}{3:-tell} ${'$'}{words##*/}"
                    fi
                    timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$SAY_PREFIX${'$'}say" && exit 0
                    rm -f "${'$'}words"
                    exit 4
                fi
                timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$CHAT_PREFIX${'$'}1"
                """.trimIndent() + "\n"
            },
            Managed.text(File(bin, VOICE_COMMAND), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens the launcher's voice screen, a spoken conversation with an agent (see OpenBridge.kt)
                timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$VOICE_PREFIX"
                """.trimIndent() + "\n"
            },
            Managed.text(File(bin, OMATERMINAL_COMMAND), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: opens a new window of the launcher's own terminal (see OpenBridge.kt)
                timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$TERMINAL_PREFIX"
                """.trimIndent() + "\n"
            }.takeIf { onOpenTerminal != null },
            Managed.text(File(bin, EDIT_COMMAND), Policy.Owned, executable = true) {
                """
                #!/bin/sh
                # omalauncher: $EDIT_COMMAND, Linux's ${'$'}EDITOR: edits a file in the launcher's editor and waits
                # until it's closed. micro gets anything else (options, several files, a folder), files the
                # editor can't take (big, binary), and everything while the launcher doesn't answer (see OpenBridge.kt).
                [ ${'$'}# -eq 1 ] && [ ! -d "${'$'}1" ] || exec micro "${'$'}@"
                case ${'$'}1 in -* | +*) exec micro "${'$'}@" ;; esac
                file=${'$'}(realpath -m -- "${'$'}1") || exec micro "${'$'}@"
                reply=${'$'}(mktemp -u ${Proot.GUEST_RUNTIME_DIR}/edit.XXXXXX)
                mkfifo -m 600 "${'$'}reply" || exec micro "${'$'}@"
                trap 'rm -f "${'$'}reply"; exit 130' INT TERM HUP
                if timeout 2 sh -c 'printf "%s\n" "${'$'}1" > $guestFifo' sh "$EDIT_PREFIX${'$'}reply ${'$'}file"; then
                    read -r answer < "${'$'}reply"
                    rm -f "${'$'}reply"
                    [ "${'$'}answer" = micro ] && exec micro "${'$'}@"
                    exit 0
                fi
                rm -f "${'$'}reply"
                exec micro "${'$'}@"
                """.trimIndent() + "\n"
            },
        )
    }

    private companion object {
        const val FILES_PREFIX = "omarchy-files:"
        const val EDIT_PREFIX = "omarchy-edit:"
        const val VOICE_PREFIX = "omarchy-voice:"
        const val CHAT_PREFIX = "omalauncher-chat:"
        val CHAT_ID = Regex("new|[0-9a-f-]{36}")
        const val SAY_PREFIX = "omalauncher-say:"
        val SAY = Regex("$SAY_PREFIX(new|[0-9a-f-]{36}) (tell|hush) (say\\.[A-Za-z0-9]{6})(?: (/.*))?")
        const val MAX_WORDS = 64 * 1024
        const val TERMINAL_PREFIX = "omaterminal:"
    }
}
