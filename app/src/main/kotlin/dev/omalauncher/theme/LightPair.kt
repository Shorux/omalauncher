package dev.omalauncher.theme

import android.content.res.Configuration
import android.content.res.Resources

/**
 * Fork: a theme can have a light twin, the theme named after it with "-light" (ristretto and ristretto-light). While the
 * phone is in light mode the twin shows in its place; style.toml goes on naming the theme itself.
 */
internal object LightPair {
    private val day get() = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO

    /** The theme to show for [picked], the twin first when it's day and there is one. */
    fun <T : Any> shown(
        picked: String,
        load: (String) -> T?,
    ): T? = (if (day) load("$picked-light") else null) ?: load(picked)
}
