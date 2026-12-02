package dev.omalauncher.theme

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import java.io.File

/**
 * Fork: the theme "system", made from Android's own colors (Material You), light or dark as the phone is. It's written as
 * a user's theme (~/.config/omarchy/themes/system), so everything that reads a theme, Linux's terminals included, follows.
 */
internal object SystemTheme {
    const val NAME = "system"

    /** Its wallpaper, one color, is named after that color: a new name is what makes the launcher load the new image. */
    const val WALLPAPER = "system-"

    /** In its colors.toml: these colors come from Android, so the live wallpaper mustn't report them back as its own. */
    const val FOLLOWS = "follows"
    const val SEED = "seed"

    val available get() = Build.VERSION.SDK_INT >= 31

    private fun isDark() = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** True when the theme's files changed. [seed] is what the live wallpaper goes on reporting to Android. */
    @Synchronized
    fun write(
        context: Context,
        themes: File,
        seed: String?,
    ): Boolean {
        if (!available) return false
        val dir = File(themes, NAME)
        val (colors, wallpaper) = colors(context, isDark())
        val text =
            buildString {
                appendLine("# Android's colors, written by Omalauncher+ whenever they change; edits are lost.")
                appendLine("$FOLLOWS = \"android\"")
                seed?.let { appendLine("$SEED = \"$it\"") }
                for ((key, value) in colors) appendLine("$key = \"$value\"")
            }
        val backgrounds = File(dir, "backgrounds")
        val image = File(backgrounds, WALLPAPER + wallpaper.removePrefix("#") + ".png")
        val toml = File(dir, "colors.toml")
        if (image.isFile && toml.isFile && toml.readText() == text) return false
        backgrounds.mkdirs()
        if (!image.isFile) {
            val bitmap = Bitmap.createBitmap(90, 200, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.parseColor(wallpaper))
            val part = File(dir, ".wallpaper.part")
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            check(part.renameTo(image)) { "$image can't be written" }
        }
        val part = File(dir, ".colors.part")
        part.writeText(text)
        check(part.renameTo(toml)) { "$toml can't be written" }
        backgrounds.listFiles { f -> f.name.startsWith(WALLPAPER) && f != image }?.forEach { it.delete() }
        return true
    }

    private fun colors(
        context: Context,
        dark: Boolean,
    ): Pair<Map<String, String>, String> {
        // A context of its own: the app's resources are wrapped for the launcher's language.
        val fresh = context.createConfigurationContext(Configuration())

        fun hex(id: Int) = "#%06x".format(fresh.getColor(id) and 0xFFFFFF)

        // The roles are Android 14's; before it, the same tones of the palettes they're picked from.
        fun role(
            light: Int,
            night: Int,
            lightTone: Int,
            nightTone: Int,
        ) = hex(if (Build.VERSION.SDK_INT >= 34) (if (dark) night else light) else (if (dark) nightTone else lightTone))

        val primary = role(android.R.color.system_primary_light, android.R.color.system_primary_dark, android.R.color.system_accent1_600, android.R.color.system_accent1_200)
        val secondary = role(android.R.color.system_secondary_container_light, android.R.color.system_secondary_container_dark, android.R.color.system_accent2_100, android.R.color.system_accent2_700)
        val tertiary = role(android.R.color.system_tertiary_light, android.R.color.system_tertiary_dark, android.R.color.system_accent3_600, android.R.color.system_accent3_200)
        // The phone's color fills everything: a deep or a candy backdrop, and tiles of the same hue that stand out from it.
        val deep = hex(android.R.color.system_accent1_900)
        val pale = hex(android.R.color.system_accent1_50)
        val mix = { a: String, b: String, by: Double -> ThemeColors.mix(a, b, by) }
        val neutral = hex(if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_10)
        // What widgets and screens call background is the backdrop; their cards and home's tiles are surface.
        val backdrop = if (dark) mix(deep, neutral, 0.35) else mix(hex(android.R.color.system_accent1_100), hex(android.R.color.system_accent1_200), 0.4)
        val tile = if (dark) mix(hex(android.R.color.system_accent1_800), neutral, 0.15) else mix(pale, "#ffffff", 0.35)
        val text = if (dark) pale else mix(deep, hex(android.R.color.system_neutral1_900), 0.3)
        val fixed =
            if (dark) {
                mapOf("red" to "#ffb4ab", "yellow" to "#eac16c", "orange" to "#ffb77c", "green" to "#a5d395", "cyan" to "#82d3e0", "blue" to "#aac7ff", "brown" to "#c8a78b")
            } else {
                mapOf("red" to "#ba1a1a", "yellow" to "#795900", "orange" to "#8e4e00", "green" to "#3a6a30", "cyan" to "#00687a", "blue" to "#3d5f92", "brown" to "#6f4e33")
            }
        val hues = fixed + ("magenta" to tertiary)
        val theme = LinkedHashMap<String, String>()
        theme["mode"] = if (dark) "dark" else "light"
        theme["accent"] = primary
        theme["selection"] = secondary
        theme["muted"] = mix(tile, primary, 0.3)
        theme["background"] = backdrop
        theme["dark_background"] = mix(backdrop, "#000000", if (dark) 0.25 else 0.06)
        theme["darker_background"] = mix(backdrop, "#000000", if (dark) 0.5 else 0.12)
        theme["lighter_background"] = tile
        theme["foreground"] = text
        theme["dark_foreground"] = mix(text, tile, if (dark) 0.35 else 0.3)
        theme["light_foreground"] = mix(text, tile, 0.15)
        theme["bright_foreground"] = text
        theme.putAll(hues)
        for (name in listOf("red", "yellow", "green", "cyan", "blue", "magenta")) theme["bright_$name"] = mix(hues.getValue(name), text, 0.2)
        return theme to backdrop
    }
}
