package dev.omalauncher.theme

import androidx.annotation.WorkerThread
import dev.omalauncher.upgrade.writeAtomically
import java.io.File

/**
 * Fork: themes that come with the launcher and aren't Omarchy's. Their colors are in assets/themes like the others', but
 * no download brings their directories, and a new Omarchy release takes away what isn't its own, so they're put back
 * whenever the themes are read.
 */
internal object OwnThemes {
    val names = listOf("claude", "claude-light")

    @WorkerThread
    fun put(
        themes: File,
        colors: (String) -> String,
    ) {
        for (name in names) {
            val file = File(themes, "$name/colors.toml")
            val text = colors(name)
            if (!file.isFile || file.readText() != text) writeAtomically(file, text.toByteArray())
        }
    }
}
