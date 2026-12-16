package dev.omalauncher.ui.chat

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.omalauncher.R
import dev.omalauncher.chat.ChatFind
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatQuote
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** A paragraph with the words looked for; [part]: how far down it they are. */
@Immutable
internal data class FoundAt(
    val key: Long,
    val block: Int,
    val part: Float,
)

/** Fork: what a chat was found by in the list is come to and marked for a while, in folded work and long answers too. */
@Stable
internal class Finding(
    val what: ChatFind,
) {
    val words get() = what.words

    var at by mutableStateOf<FoundAt?>(null)

    /** How much of its ground a quoted place has, see [glow]. */
    val glow = Animatable(0f)

    /** Where the paragraph at [at] is, once it's drawn. */
    var place: Pair<FoundAt, LayoutCoordinates>? = null

    /** How far the words are down the window; null when they aren't drawn. */
    fun y(): Float? {
        val (of, it) = place ?: return null
        return if (of == at && it.isAttached) it.positionInWindow().y + it.size.height * of.part else null
    }

    val texts = ConcurrentHashMap<Long, Pair<ChatItem, List<String>>>()
}

internal val LocalFinding = compositionLocalOf<Finding?> { null }

/** To mark in a paragraph; [here]: it's the one gone to. */
@Immutable
internal data class FoundWords(
    val words: String,
    val here: Boolean,
)

internal val LocalFoundWords = compositionLocalOf<FoundWords?> { null }

internal const val FIND_FROM = 2

/** A reply without what's for the launcher. */
internal fun shownWords(item: ChatItem.Reply) = item.text.trim().removePrefix(ChatPlan.QUIET).trim()

internal fun plain(text: String) = styled(text, Color.Unspecified, Color.Unspecified) {}.text

/** What's seen of it, a text for each paragraph. */
private fun texts(item: ChatItem): List<String> =
    when (item) {
        is ChatItem.User -> listOf(item.text)
        is ChatItem.Reply ->
            blocks(shownWords(item)).map { block ->
                when (block) {
                    is Block.Heading -> plain(block.text)
                    is Block.Paragraph -> plain(block.text)
                    is Block.Item -> plain(block.text)
                    is Block.Quote -> plain(block.text)
                    is Block.Code -> block.text
                    is Block.Table -> block.rows.joinToString("\n") { row -> row.joinToString("\t", transform = ::plain) }
                    is Block.Picture, Block.Rule -> ""
                }
            }
        else -> emptyList()
    }

internal fun find(
    items: List<ChatItem>,
    words: String,
    known: MutableMap<Long, Pair<ChatItem, List<String>>> = HashMap(),
): List<FoundAt> {
    if (words.length < FIND_FROM) return emptyList()
    val out = ArrayList<FoundAt>()
    for (item in items.asReversed()) {
        if (item !is ChatItem.User && item !is ChatItem.Reply) continue
        val texts = known[item.key]?.takeIf { it.first === item }?.second ?: texts(item).also { known[item.key] = item to it }
        for (i in texts.indices.reversed()) {
            val text = texts[i]
            val at = text.indexOf(words, ignoreCase = true)
            if (at < 0) continue
            // Lines that don't wrap are all as high; others are about as long.
            val lines = text.count { it == '\n' } + 1
            out += FoundAt(item.key, i, if (lines > 3) (text.substring(0, at).count { it == '\n' } + 0.5f) / lines else (at + words.length / 2f) / text.length)
        }
    }
    return out
}

internal fun AnnotatedString.marked(
    found: FoundWords,
    accent: Color,
    onAccent: Color,
): AnnotatedString {
    var at = text.indexOf(found.words, ignoreCase = true)
    if (at < 0) return this
    val style = if (found.here) SpanStyle(background = accent, color = onAccent) else SpanStyle(background = accent.copy(alpha = 0.35f))
    val out = AnnotatedString.Builder(this)
    while (at >= 0) {
        out.addStyle(style, at, at + found.words.length)
        at = text.indexOf(found.words, at + found.words.length, ignoreCase = true)
    }
    return out.toAnnotatedString()
}

/** Text that isn't markdown, with what's looked for marked. */
@Composable
internal fun withFound(text: String): AnnotatedString = withFound(remember(text) { AnnotatedString(text) })

@Composable
internal fun withFound(text: AnnotatedString): AnnotatedString {
    val found = LocalFoundWords.current
    val accent = Palette.accent
    val onAccent = Palette.background
    return remember(text, found, accent, onAccent) { if (found == null) text else text.marked(found, accent, onAccent) }
}

/** The newest place, however far back it is. */
@Composable
internal fun Find(
    session: ChatSession,
    finding: Finding,
) {
    val context = LocalContext.current
    LaunchedEffect(finding, session.items.size, session.hasEarlier, session.loading) {
        if (finding.at != null) return@LaunchedEffect
        val what = finding.what
        val quote = what.quote
        val items = session.items.toList().let { all -> if (what.before == null) all else all.takeWhile { it.key != what.before } }.filter { quote == null || (it is ChatItem.User) == quote.own }
        val places = withContext(Dispatchers.Default) { find(items, finding.words, finding.texts) }
        // The same words elsewhere are only for when it isn't there.
        finding.at = if (quote == null) places.firstOrNull() else placeOf(quote, items, places, finding.texts)
        if (finding.at != null) return@LaunchedEffect
        if (session.hasEarlier) return@LaunchedEffect session.loadAll()
        if (session.loading) return@LaunchedEffect
        finding.at = places.firstOrNull()
        if (finding.at != null) return@LaunchedEffect
        session.find = null
        // Of a quote one knows that it was there.
        if (quote != null) Toast.makeText(context, R.string.chat_quote_gone, Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(finding.at) {
        if (finding.at == null) return@LaunchedEffect
        if (finding.what.quote == null) {
            delay(MARKED_MS)
        } else {
            // Once it's come to.
            delay(150)
            finding.glow.animateTo(1f, tween(250))
            delay(1400)
            finding.glow.animateTo(0f, tween(900))
        }
        session.find = null
    }
}

/** Of the [places] with its words, the one a quote is from: by what's around it there, or by its time. */
internal fun placeOf(
    quote: ChatQuote,
    items: List<ChatItem>,
    places: List<FoundAt>,
    texts: Map<Long, Pair<ChatItem, List<String>>>,
): FoundAt? {
    val near = quote.near
    if (near.isNotEmpty()) return places.firstOrNull { near in texts[it.key]?.second?.getOrNull(it.block).orEmpty() } ?: places.firstOrNull { at -> texts[at.key]?.second.orEmpty().any { near in it } }
    if (quote.from.isEmpty()) return places.firstOrNull()
    val then = items.filter { quote.from == ChatQuote.time((it as? ChatItem.User)?.at ?: (it as? ChatItem.Reply)?.at ?: 0) }.mapTo(HashSet()) { it.key }
    return places.firstOrNull { it.key in then }
}

private const val MARKED_MS = 8_000L
