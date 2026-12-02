package dev.omalauncher.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatPlan
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.ui.Palette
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

/** Fork: looking for words in the chat that's open. */
@Stable
internal class Finding(
    words: String,
) {
    val field = TextFieldState(words)

    /** What [all] is for. */
    var words by mutableStateOf("")

    /** The newest first. */
    var all by mutableStateOf<List<FoundAt>>(emptyList())
    var at by mutableStateOf<FoundAt?>(null)

    /** Where the paragraph at [at] is, once it's drawn. */
    var place: Pair<FoundAt, LayoutCoordinates>? = null

    val number get() = all.indexOf(at)

    fun go(by: Int) {
        all.getOrNull(number + by)?.let { at = it }
    }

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

private fun plain(text: String) = styled(text, Color.Unspecified, Color.Unspecified) {}.text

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
internal fun withFound(text: String): AnnotatedString {
    val found = LocalFoundWords.current
    val accent = Palette.accent
    val onAccent = Palette.background
    return remember(text, found, accent, onAccent) { AnnotatedString(text).let { if (found == null) it else it.marked(found, accent, onAccent) } }
}

/** Finds, over all of the chat as it comes. */
@Composable
internal fun Find(
    session: ChatSession,
    finding: Finding,
) {
    LaunchedEffect(finding) { session.loadAll() }
    val words = finding.field.text.toString().trim()
    LaunchedEffect(words, session.items.size, session.hasEarlier) {
        val anew = words != finding.words
        if (anew && finding.words.isNotEmpty()) delay(250)
        val items = session.items.toList()
        val all = withContext(Dispatchers.Default) { find(items, words, finding.texts) }
        finding.words = words
        finding.all = all
        if (anew || finding.at !in all) finding.at = all.firstOrNull()
    }
}

/** In place of the chat's title. */
@Composable
internal fun FindField(
    finding: Finding,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    // Come to from the list of chats, the words are there and it's the place that's wanted.
    LaunchedEffect(Unit) { if (finding.field.text.isEmpty()) focus.requestFocus() }
    BackHandler(onBack = onClose)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        RoundButton(Mark.Back, stringResource(R.string.chat_find_close), Palette.foreground, onClick = onClose)
        Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Container).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(finding.field, stringResource(R.string.chat_find), Modifier.weight(1f).focusRequester(focus).padding(vertical = 12.5.dp), lines = 1)
            if (finding.field.text.isNotEmpty()) {
                RoundButton(Mark.Close, stringResource(R.string.chat_find_clear), Faint, size = 47) {
                    finding.field.clearText()
                    focus.requestFocus()
                }
            }
        }
    }
}

/** In place of the composer, by the thumb. */
@Composable
internal fun FindBar(
    session: ChatSession,
    finding: Finding,
) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val words = finding.field.text.toString().trim()
    val says =
        when {
            words.length < FIND_FROM -> ""
            finding.all.isNotEmpty() -> stringResource(R.string.chat_find_count, finding.number + 1, finding.all.size) + if (session.hasEarlier) "…" else ""
            session.hasEarlier || session.loading || words != finding.words -> stringResource(R.string.chat_searching)
            else -> stringResource(R.string.chat_not_found)
        }
    BasicText(says, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
    val older = finding.number in 0 until finding.all.lastIndex
    val newer = finding.number > 0
    RoundButton(Mark.Up, stringResource(R.string.chat_find_older), if (older) Palette.foreground else Faint.copy(alpha = 0.3f), enabled = older) { finding.go(1) }
    RoundButton(Mark.Down, stringResource(R.string.chat_find_newer), if (newer) Palette.foreground else Faint.copy(alpha = 0.3f), enabled = newer) { finding.go(-1) }
}
