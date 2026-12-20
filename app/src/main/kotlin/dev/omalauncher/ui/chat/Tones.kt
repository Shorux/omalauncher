package dev.omalauncher.ui.chat

import android.graphics.Color.RGBToHSV
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import dev.omalauncher.chat.Shade
import dev.omalauncher.theme.Palette
import dev.omalauncher.theme.ThemePalette

/**
 * Fork: colors that mean something, the same everywhere in the chat; what they say is always in words or a shape, too.
 * The theme's own where it's really of that color (one's "blue" can be orange), and always plain to read on its cards.
 */
internal object Tone {
    /** Claude is at it. */
    val working get() = tones.working

    /** It waits for the user, or wants a look. */
    val waiting get() = tones.waiting

    /** The same of a ring or a bar, which needn't be as dark as words to be seen. */
    val waitingMark get() = tones.waitingMark

    val good get() = tones.good
    val bad get() = tones.bad

    /** Thoughts and plans. */
    val thought get() = tones.thought
    val orange get() = tones.orange

    /** Of the kinds of words in code, and of what was put in and taken out of it. */
    val code get() = tones.code

    private var made: Tones? = null
    private val tones get() = made?.takeIf { it.of === Palette.current } ?: Tones(Palette.current).also { made = it }

    class Code(
        val comment: Color,
        val text: Color,
        val word: Color,
        val value: Color,
        val plus: Color,
        val minus: Color,
        /** Under a line put in or taken out, and under what's different in it. */
        val plusGround: Color,
        val minusGround: Color,
        val plusMark: Color,
        val minusMark: Color,
        /** All other words of a diff, also over those. */
        val words: Color,
    ) {
        fun of(shade: Shade) =
            when (shade) {
                Shade.Comment -> comment
                Shade.Text -> text
                Shade.Word -> word
                Shade.Value -> value
                Shade.Plus -> plus
                Shade.Minus -> minus
            }
    }

    private class Tones(
        val of: ThemePalette,
    ) {
        private val card = of.foreground.copy(alpha = 0.12f).compositeOver(of.background)

        private fun tone(
            names: List<String>,
            hues: ClosedFloatingPointRange<Float>,
            dark: Long,
            light: Long,
        ): Color {
            val own = names.mapNotNull { of.named[it] }.firstOrNull { it.hue()?.let { h -> h in hues || h + 360 in hues } == true }
            var color = own ?: Color(if (of.isLight) light else dark)
            repeat(20) { if (contrast(color, card) < READABLE) color = lerp(color, if (of.isLight) Color.Black else Color.White, 0.08f) }
            return color
        }

        val working = tone(listOf("blue", "bright_blue"), 195f..240f, 0xFF7DB4FF, 0xFF1F5FBF)
        val waiting = tone(listOf("yellow", "bright_yellow"), 36f..62f, 0xFFF5C95C, 0xFF805600)
        val waitingMark =
            if (of.isLight) {
                var color = Color(0xFFFAB219)
                repeat(30) { if (contrast(color, card) < SEEN) color = lerp(color, waiting, 0.08f) }
                color
            } else {
                waiting
            }
        val good = tone(listOf("green", "bright_green"), 75f..165f, 0xFF9FDB7A, 0xFF2E7033)
        val bad = tone(listOf("red", "bright_red"), 335f..375f, 0xFFFF7A8E, 0xFFBA1F3C)
        val thought = tone(listOf("magenta", "bright_magenta"), 236f..320f, 0xFFB9A7F5, 0xFF6A46B8)
        val orange = tone(listOf("orange"), 12f..36f, 0xFFFFA873, 0xFF9C4710)

        val code =
            run {
                // All that code is on: a card in a card, and the lines of a diff.
                val ground = of.foreground.copy(alpha = 0.16f).compositeOver(of.background)
                val plus = good.copy(alpha = 0.13f)
                val minus = bad.copy(alpha = 0.13f)
                val grounds = listOf(of.background, ground, plus.compositeOver(ground), minus.compositeOver(ground))

                val marks = listOf(good, bad).map { it.copy(alpha = 0.24f) }

                fun read(
                    color: Color,
                    to: Color,
                    over: List<Color> = grounds,
                ): Color {
                    var c = color
                    repeat(30) { if (over.any { contrast(c, it) < READABLE }) c = lerp(c, to, 0.08f) }
                    return c
                }
                val strong = if (of.isLight) Color.Black else Color.White

                // Nearer to the other words than a state's color is: it only helps to find one's way.
                fun quiet(color: Color) = read(lerp(color, of.foreground, 0.2f), strong)
                Code(
                    // In some themes the words themselves are barely dark enough for a line of a diff.
                    comment = read(read(lerp(of.foreground, of.background, 0.4f), of.foreground), strong),
                    text = quiet(good),
                    word = quiet(thought),
                    value = quiet(orange),
                    plus = read(good, strong),
                    minus = read(bad, strong),
                    plusGround = plus,
                    minusGround = minus,
                    plusMark = marks[0],
                    minusMark = marks[1],
                    words = read(of.foreground, strong, grounds + marks[0].compositeOver(grounds[2]) + marks[1].compositeOver(grounds[3])),
                )
            }
    }

    const val READABLE = 4.5f
    const val SEEN = 3f

    /** Null for a grey. */
    private fun Color.hue(): Float? {
        val hsv = FloatArray(3)
        val c = toArgb()
        RGBToHSV(c shr 16 and 255, c shr 8 and 255, c and 255, hsv)
        return hsv[0].takeIf { hsv[1] > 0.2f }
    }

    fun contrast(
        a: Color,
        b: Color,
    ): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }
}

/** Of a limit, or the context; with room left it says nothing, as all that is well: too many colors say nothing either. */
internal fun fullness(percent: Int) = if (percent >= 95) Tone.bad else if (percent >= 60) Tone.waitingMark else Palette.accent

/** What a file is shows before its name is read. */
@Composable
internal fun toneOfFile(name: String) =
    when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> Tone.bad
        "xls", "xlsx", "ods", "csv", "tsv", "apk" -> Tone.good
        "doc", "docx", "odt", "rtf", "txt", "md" -> Tone.working
        "ppt", "pptx", "odp", "html", "htm", "svg" -> Tone.orange
        "zip", "7z", "rar", "gz", "xz", "zst", "tar", "tgz" -> Tone.waiting
        "mp3", "ogg", "opus", "m4a", "wav", "flac", "mp4", "mkv", "webm", "mov" -> Tone.thought
        else -> Faint
    }
