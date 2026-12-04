package dev.omalauncher.theme

import android.content.res.Configuration
import android.content.res.Resources

/**
 * Fork: a theme can have a light twin, the theme named after it with "-light" (ristretto and ristretto-light). While the
 * phone is in light mode the twin shows in its place, or as [Style.MODE] says; style.toml goes on naming the theme itself.
 */
internal object LightPair {
    const val SYSTEM = "system"
    const val LIGHT = "light"
    const val DARK = "dark"
    private const val TWIN = "-light"

    fun day(mode: String = SYSTEM) =
        when (mode) {
            LIGHT -> true
            DARK -> false
            else -> Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO
        }

    /** The theme to show for [picked], the twin first when it's day and there is one. */
    fun <T : Any> shown(
        picked: String,
        mode: String = SYSTEM,
        load: (String) -> T?,
    ): T? = (if (day(mode)) load(picked + TWIN) else null) ?: load(picked)

    /** The theme that [name] is the light twin of, or itself. */
    fun of(
        name: String,
        names: Collection<String>,
    ) = name.removeSuffix(TWIN).takeIf { it in names } ?: name

    /** Whether [name] is one of two. */
    fun has(
        name: String,
        names: Collection<String>,
    ) = of(name, names) + TWIN in names
}
