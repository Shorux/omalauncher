package dev.omalauncher.ui.setup

import android.content.Context
import dev.omalauncher.theme.LightPair
import dev.omalauncher.theme.ThemeColors
import java.io.File

/**
 * Fork: the fork's own look, the same files that look/install.sh brings to a launcher that's in use. They're in the app
 * (assets), so the first home is whole at once and without a connection.
 */
internal class Look(
    private val context: Context,
    /** Where a file of Linux's home is, which for these is before Linux is. */
    private val place: (String) -> File,
) {
    /** Programs come with the launcher's own (Runtime), once there's Linux to hold them. */
    private fun files() = context.assets.open(LIST).bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("bin/") }

    private fun copy(file: String) {
        val to = place(".config/$file")
        to.parentFile?.mkdirs()
        // Whole at once: the launcher follows these as they change.
        val new = File(to.path + ".new")
        context.assets.open("files/$file").use { from -> new.outputStream().use(from::copyTo) }
        new.renameTo(to)
    }

    /** Its colors by day or by night, for the first screens: nothing is written for a look at them. */
    fun colors(): Map<String, String>? = LightPair.shown(THEME) { name -> runCatching { ThemeColors.resolve(ThemeColors.parse(context.assets.open("files/omarchy/themes/$name/colors.toml").bufferedReader().readText())) }.getOrNull() }

    /** What was there, where look/install.sh keeps it and puts it back from with "undo". The first time's, not this look's own. */
    private fun keep(files: List<String>) {
        val kept = place(".local/share/omalauncher-look")
        val list = File(kept, "files.txt")
        val known = if (list.exists()) list.readLines().toSet() else emptySet()
        File(kept, "old").mkdirs()
        for (file in files - known) {
            place(".config/$file").takeIf { it.exists() }?.copyTo(File(kept, "old/$file").also { it.parentFile?.mkdirs() }, overwrite = true)
            list.appendText(file + "\n")
        }
        val layout = place(LAYOUT)
        if (layout.exists() && !File(kept, "layout.toml").exists()) layout.copyTo(File(kept, "layout.toml"))
        File(kept, "placed").createNewFile()
    }

    /**
     * [found]: the themes are there, before the style names one. [pause]: the launcher finds the new widgets and puts them
     * where there's room; their places are said after that.
     */
    suspend fun put(
        chats: Boolean,
        keep: Boolean,
        found: suspend () -> Unit,
        pause: suspend () -> Unit,
    ) {
        // Put there before, by this or by look/install.sh: the home is the user's since.
        val had = runCatching { HEADER in place(LAYOUT).readText() }.getOrDefault(false)
        val files = files().filter { chats || it != CHATS }
        if (keep) keep(files)
        val (themes, rest) = files.partition { it.startsWith("omarchy/") }
        themes.forEach(::copy)
        found()
        rest.forEach(::copy)
        pause()
        val layout = place(LAYOUT)
        if (had || !layout.exists()) return
        val new = File(layout.path + ".new")
        new.writeText(placed(layout.readText(), chats))
        new.renameTo(layout)
    }

    companion object {
        const val THEME = "ristretto"
        private const val LIST = "files.txt"
        private const val LAYOUT = ".config/omalauncher/home/layout.toml"
        private const val CHATS = "omalauncher/widgets/40-claude-history.owl"
        private const val HEADER = "07-comic-header.owl"
        private val OURS = Regex("07-comic-header\\.owl|08-ring-folder\\.owl|09-wellbeing\\.owl|40-claude-history\\.owl")

        private fun pages(chats: Boolean) =
            """
            [[page]]
            tiles = [
              { widget = "07-comic-header.owl", x = 0, y = 0, w = 4, h = 3 },
              { widget = "09-wellbeing.owl", x = 0, y = 3, w = 4, h = 1 },
              { widget = "08-ring-folder.owl", x = 1, y = 5, w = 2, h = 3 },
            ]

            """.trimIndent() + "\n" +
                if (!chats) "" else "[[page]]\ntiles = [\n  { widget = \"40-claude-history.owl\", x = 0, y = 0, w = 4, h = 7 },\n]\n\n"

        /** [layout] with our pages before the others, as look/install.sh does it; the rest stays as it was. */
        fun placed(
            layout: String,
            chats: Boolean,
        ): String {
            val lines = layout.lines().filterNot { OURS.containsMatchIn(it) && "tiles" !in it }
            val first = lines.indexOfFirst { it.startsWith("[") }.let { if (it < 0) lines.size else it }
            // The places are for the look's grid of four columns.
            val head = lines.take(first).map { if (it.startsWith("columns")) "columns = 4" else it }
            return head.joinToString("\n").trimEnd() + "\n\n" + pages(chats) + lines.drop(first).joinToString("\n").trimEnd() + "\n"
        }
    }
}
