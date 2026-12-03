package dev.omalauncher.ui.chat

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.omalauncher.chat.CodeShades
import dev.omalauncher.chat.Shaded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** Read in less time than a frame has; what's longer gets its colors a moment later, which moves nothing. */
private const val AT_ONCE = 1_500

/** Longer than that it's a file rather than something to read here. */
private const val MAX_COLORED = 20_000

private val known = LruCache<String, List<Shaded>>(24)

/** Fork: [text] with the kinds of its words told apart, if it's in a [language] that's known. */
@Composable
internal fun colored(
    text: String,
    language: String?,
): AnnotatedString {
    val plain = remember(text) { AnnotatedString(text) }
    if (language == null || text.length > MAX_COLORED || !CodeShades.knows(language)) return plain
    // While it's being written, what was read of it is there until the next is.
    val last = remember(language) { arrayOf(emptyList<Shaded>()) }
    val shades = if (text.length <= AT_ONCE) remember(text, language) { CodeShades.of(language, text) } else later(text, language, last[0])
    last[0] = shades
    val tones = Tone.code
    return remember(plain, shades, tones) { plain.shaded(shades, tones) }
}

@Composable
private fun later(
    text: String,
    language: String,
    before: List<Shaded>,
): List<Shaded> {
    var shades by remember(language) { mutableStateOf(known["$language\n$text"] ?: before) }
    val now by rememberUpdatedState(text)
    // One that's begun is always ended: new words come faster than long code is read.
    LaunchedEffect(language) {
        snapshotFlow { now }.conflate().collect { t ->
            val key = "$language\n$t"
            shades = known[key] ?: withContext(Dispatchers.Default) { CodeShades.of(language, t).also { known.put(key, it) } }
        }
    }
    return shades
}

internal fun AnnotatedString.shaded(
    shades: List<Shaded>,
    tones: Tone.Code,
    changed: List<IntRange> = emptyList(),
    mark: SpanStyle = SpanStyle(),
): AnnotatedString {
    if (shades.isEmpty() && changed.isEmpty()) return this
    val out = AnnotatedString.Builder(this)
    for (s in shades) if (s.from < length) out.addStyle(SpanStyle(color = tones.of(s.shade)), s.from, minOf(s.to, length))
    for (r in changed) if (r.first < length) out.addStyle(mark, r.first, minOf(r.last + 1, length))
    return out.toAnnotatedString()
}

/** What's different in a line stands out by what's under it, so it's as plain to read as can be. */
internal fun markOf(
    ground: Color,
    words: Color,
) = SpanStyle(background = ground, color = words)
