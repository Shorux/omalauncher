package dev.omalauncher.ui.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.omalauncher.theme.StyleFile
import dev.omalauncher.upgrade.writeAtomically
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fork: home as on a new phone, and the one before it back. What a home is made of (widgets with what they keep, places,
 * apps, style) is put aside whole before any of it changes, and coming back puts the present one in its place: there's
 * always the other one to return to. Linux, chats and files aren't a part of it.
 */
internal class HomeBefore(
    filesDir: File,
    private val launcher: Launcher,
    /** For the launcher to read a file that changed: "within a second", and what it writes itself after. */
    private val readMs: Long = 2_000,
) {
    /** What the launcher does as these files change. */
    interface Launcher {
        /** Returns once the widgets it has loaded are those of [names]. */
        suspend fun shows(names: Set<String>)

        /** The launcher's own widgets, as they came with it. */
        fun stock()

        /** Other apps' widgets, which no file holds: gone from home, and what brings them back. */
        fun takeAndroid(): String

        fun putAndroid(saved: String)

        /** Never to be put back. */
        fun dropAndroid(saved: String)
    }

    private val widgets = File(filesDir, "widgets")
    private val states = File(filesDir, "widget-state")
    private val style = File(filesDir, "style/${dev.omalauncher.theme.StyleStore.FILE}")
    private val layout = File(filesDir, "home/layout.toml")

    /** Here and not in Linux's home: widgets' secrets are in it. */
    private val kept = File(filesDir, "home-before")

    /** The one coming back, till it's all there: what's broken off goes on from it. */
    private val coming = File(filesDir, "home-coming")

    /** When the one kept was put aside; null when there's none. */
    var since by mutableStateOf(read())
        private set

    var busy by mutableStateOf(false)
        private set

    private fun read() = (if (coming.isDirectory) coming else kept).let { runCatching { File(it, AT).readText().trim().toLong() }.getOrNull() }

    private fun owls(dir: File) = dir.listFiles { f -> f.isFile && f.extension == "owl" && !f.name.startsWith(".") }.orEmpty().toList()

    private fun keep(android: String) {
        val new = File(kept.path + ".new")
        new.deleteRecursively()
        File(new, "widgets").mkdirs()
        for (f in owls(widgets)) f.copyTo(File(new, "widgets/${f.name}"))
        if (states.isDirectory) states.copyRecursively(File(new, "states"))
        for (f in listOf(style, layout)) if (f.isFile) f.copyTo(File(new, f.name))
        File(new, ANDROID).writeText(android)
        // The last: without it there's nothing to return to.
        File(new, AT).writeText(System.currentTimeMillis().toString())
        val old = File(kept, ANDROID).takeIf { it.isFile }?.readText()
        kept.deleteRecursively()
        check(new.renameTo(kept)) { "can't keep home" }
        old?.let(launcher::dropAndroid)
    }

    /** Aside, and after that nothing can be lost. */
    private suspend fun put(first: () -> Unit) {
        val android = launcher.takeAndroid()
        try {
            withContext(Dispatchers.IO) {
                first()
                keep(android)
            }
        } catch (e: Exception) {
            launcher.putAndroid(android)
            throw e
        }
    }

    private suspend fun clear() {
        withContext(Dispatchers.IO) { owls(widgets).forEach { it.delete() } }
        // It forgets what they kept, too.
        launcher.shows(emptySet())
    }

    /** As on a new phone. [theme]: the one that's coming next, or the launcher's own would be seen for a moment before it. */
    suspend fun reset(theme: String? = null) =
        working {
            put { }
            since = read()
            clear()
            withContext(Dispatchers.IO) {
                launcher.stock()
                writeAtomically(style, "${StyleFile.HEADER}version = ${StyleFile.VERSION}\n${theme?.let { "theme = \"$it\"\n" }.orEmpty()}".toByteArray())
            }
            val names = withContext(Dispatchers.IO) { owls(widgets).map { it.name }.toSet() }
            launcher.shows(names)
            delay(readMs)
            // The apps that aren't in it come off home; widgets stay where the launcher puts new ones.
            names.filter { it.first().isDigit() }.minOrNull()?.let { first ->
                withContext(Dispatchers.IO) { writeAtomically(layout, "version = 1\n\n[[page]]\ntiles = [\n  { widget = \"$first\" },\n]\n".toByteArray()) }
                delay(readMs)
            }
        }

    /** The one before, and the present one where that was. */
    suspend fun back() =
        working {
            if (!withContext(Dispatchers.IO) { coming.isDirectory }) {
                put { check(kept.renameTo(coming)) { "can't bring home back" } }
            }
            clear()
            withContext(Dispatchers.IO) {
                // Before the widgets, which read it as they start.
                File(coming, "states").takeIf { it.isDirectory }?.copyRecursively(states, overwrite = true)
                File(coming, style.name).takeIf { it.isFile }?.let { writeAtomically(style, it.readBytes()) }
                for (f in owls(File(coming, "widgets"))) writeAtomically(File(widgets, f.name), f.readBytes())
            }
            launcher.shows(withContext(Dispatchers.IO) { owls(widgets).map { it.name }.toSet() })
            delay(readMs)
            withContext(Dispatchers.IO) { File(coming, layout.name).takeIf { it.isFile }?.let { writeAtomically(layout, it.readBytes()) } }
            delay(readMs)
            launcher.putAndroid(withContext(Dispatchers.IO) { runCatching { File(coming, ANDROID).readText() }.getOrDefault("[]") })
            withContext(Dispatchers.IO) { coming.deleteRecursively() }
            since = read()
        }

    private suspend fun working(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        try {
            work()
        } finally {
            busy = false
        }
    }

    private companion object {
        const val AT = "at"
        const val ANDROID = "android.json"
    }
}
