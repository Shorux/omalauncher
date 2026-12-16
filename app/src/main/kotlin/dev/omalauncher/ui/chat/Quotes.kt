package dev.omalauncher.ui.chat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatFind
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatQuote
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.theme.Palette

/** Fork: answering one message, or some words of it. */
internal fun quoteOf(item: ChatItem): ChatQuote? =
    when (item) {
        is ChatItem.User -> ChatQuote.of(item.text.ifBlank { item.files.joinToString { shownName(it) } }, own = true, at = item.at)
        is ChatItem.Reply -> ChatQuote.of(seen(shownWords(item)), own = false, at = item.at)
        else -> null
    }

/** An answer as it's read. */
private fun seen(words: String) =
    blocks(words).joinToString("\n") { block ->
        when (block) {
            is Block.Heading -> plain(block.text)
            is Block.Paragraph -> plain(block.text)
            is Block.Item -> bullet(block.mark) + plain(block.text)
            is Block.Quote -> plain(block.text)
            is Block.Code -> block.text
            is Block.Table -> block.rows.joinToString("\n") { row -> row.joinToString(" · ", transform = ::plain) }
            is Block.Picture, Block.Rule -> ""
        }
    }

private fun bullet(mark: String) = (if (mark == "•") "-" else mark) + " "

private val MARK = Regex("•|☐|☑|\\d{1,3}[.)]")

/** A list's marks are texts of their own, beside what they're of. */
internal fun chosenWords(texts: List<String>): String {
    val out = StringBuilder()
    var mark = ""
    for (text in texts) {
        if (text.isEmpty()) continue
        if (MARK.matches(text)) {
            mark = bullet(text)
            continue
        }
        if (out.isNotEmpty()) out.append('\n')
        out.append(mark).append(text)
        mark = ""
    }
    return out.toString()
}

/** Less than that says little of where it is. */
private const val ENOUGH = 120
private const val MOST = 900

/** Where the words [chosen] are, of [all] that's there: their whole paragraph, and those beside it when it's short. [at]: how far into the first one they begin. */
internal fun placeOf(
    all: List<String>,
    chosen: List<String>,
    at: Int,
): String {
    val texts = all.filter { it.isNotEmpty() }
    val words = chosen.filter { it.isNotEmpty() }
    if (words.isEmpty()) return ""

    fun fits(
        i: Int,
        here: Boolean,
    ) = (if (here) texts[i].startsWith(words[0], at) else words[0] in texts[i]) && (1 until words.size).all { texts.getOrNull(i + it)?.startsWith(words[it]) == true }
    val first = texts.indices.firstOrNull { fits(it, true) } ?: texts.indices.firstOrNull { fits(it, false) } ?: return ""
    var from = first
    var to = first + words.size - 1
    if (from == to && texts[from].length > MOST) {
        val text = texts[from]
        val start = (at - MOST / 2).coerceIn(0, text.length - MOST)
        return (if (start > 0) "…" else "") + text.substring(start, start + MOST) + (if (start + MOST < text.length) "…" else "")
    }

    fun size() = (from..to).sumOf { texts[it].length }
    while (size() < ENOUGH) {
        val before = texts.getOrNull(from - 1)?.takeIf { it.length < MOST }
        val after = texts.getOrNull(to + 1)?.takeIf { it.length < MOST }
        if (before == null && after == null) break
        if (before != null) from--
        if (after != null) to++
    }
    if (from > 0 && MARK.matches(texts[from - 1])) from--
    return chosenWords(texts.subList(from, to + 1)).let { if (it.length <= MOST * 3) it else "" }
}

/** How far into its first text what's chosen begins. Only what's kept of it tells. */
private fun beginOf(state: SelectionState): Int =
    runCatching {
        val kept = with(SelectionState.Saver) { SaverScope { true }.save(state) } as List<*>
        (if (kept[7] == true) kept[4] else kept[1]) as Int
    }.getOrDefault(0)

private data object ReplyKey

private data object CopyKey

private data object AllKey

private data class AppKey(
    val name: String,
)

/** What's chosen in it can be answered. That comes first in the menu: added to Android's own items it'd be behind the dots, after other apps. */
@Composable
internal fun Selectable(
    /** The words, and what's around them. */
    onReply: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = rememberSelectionState()
    val context = LocalContext.current
    val reply = stringResource(R.string.chat_reply)
    val answer by rememberUpdatedState(onReply)
    val menu =
        remember(state, context, reply) {
            Modifier
                .filterTextContextMenuComponents { it.key !== TextContextMenuKeys.CopyKey && it.key !== TextContextMenuKeys.SelectAllKey && it.key !is ProcessTextKey }
                .appendTextContextMenuComponents {
                    val texts = state.selectedTexts
                    val words = chosenWords(texts.map { it.text })
                    if (words.isBlank()) return@appendTextContextMenuComponents
                    item(ReplyKey, reply) {
                        answer(words, placeOf(state.getSelectableTexts().map { it.text }, texts.map { it.text }, beginOf(state)))
                        state.clear()
                        close()
                    }
                    item(CopyKey, context.getString(android.R.string.copy)) {
                        copyText(context, words)
                        state.clear()
                        close()
                    }
                    if (texts.sumOf { it.length } < state.getSelectableTexts().sumOf { it.length }) item(AllKey, context.getString(android.R.string.selectAll)) { state.selectAll() }
                    for ((name, open) in others(context, words)) {
                        item(AppKey(name), name) {
                            runCatching { context.startActivity(open) }
                            close()
                        }
                    }
                }
        }
    SelectionContainer(state, modifier.then(menu), content)
}

/** Apps that take words, a translator for one. */
private fun others(
    context: Context,
    words: String,
): List<Pair<String, Intent>> {
    val intent = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
    val apps = runCatching { context.packageManager.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
    return apps
        .map { it.activityInfo to it }
        // The chat's own is for other apps.
        .filter { (app, _) -> app.name != "dev.omalauncher.AskChat" }
        .filter { (app, _) -> app.packageName == context.packageName || app.exported && (app.permission == null || context.checkSelfPermission(app.permission) == PackageManager.PERMISSION_GRANTED) }
        .map { (app, one) ->
            one.loadLabel(context.packageManager).toString() to
                Intent(intent).setClassName(app.packageName, app.name).putExtra(Intent.EXTRA_PROCESS_TEXT, words).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }.distinctBy { it.first }
}

/** Pulled to the left it's answered, as in other messengers. The same is done by a button or a menu. */
@Composable
internal fun Pulled(
    onReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    val far = with(LocalDensity.current) { 64.dp.toPx() }
    val half = with(LocalDensity.current) { 20.dp.toPx() }
    val view = LocalView.current
    var by by remember { mutableFloatStateOf(0f) }
    var at by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    var enough by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().onSizeChanged { height = it.height.toFloat() }.draggable(
            rememberDraggableState {
                by = (by + it).coerceIn(-far * 1.2f, 0f)
                val now = by <= -far
                if (now && !enough) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                enough = now
            },
            Orientation.Horizontal,
            onDragStarted = { at = it.y },
            onDragStopped = {
                if (enough) onReply()
                enough = false
                animate(by, 0f) { value, _ -> by = value }
            },
        ),
    ) {
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX = by }) { content() }
        if (by < 0f) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    // By the finger: a long answer's middle isn't on the screen.
                    .offset { IntOffset(0, (at - half).coerceIn(0f, (height - half * 2).coerceAtLeast(0f)).toInt()) }
                    .graphicsLayer {
                        val part = (-by / far).coerceIn(0f, 1f)
                        alpha = part
                        scaleX = 0.6f + 0.4f * part
                        scaleY = scaleX
                    }.size(40.dp)
                    .clip(CircleShape)
                    .background(if (enough) Palette.accent else Container),
                contentAlignment = Alignment.Center,
            ) { Image(ChatIcons.Reply, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(if (enough) Palette.background else Palette.foreground)) }
        }
    }
}

/** Whose words, and how they begin. */
@Composable
internal fun Quoted(
    quote: ChatQuote,
    who: ChatWho,
    lines: Int,
    modifier: Modifier = Modifier,
) = Column(modifier.bar(Palette.accent).padding(start = 12.dp)) {
    BasicText(if (quote.own) stringResource(R.string.chat_you) else who.title, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent), maxLines = 1)
    BasicText(quote.text, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Palette.foreground.copy(alpha = 0.85f)), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** In the field, over what's written: what that answers. */
@Composable
internal fun Answering(
    session: ChatSession,
    quote: ChatQuote,
) = Row(Modifier.fillMaxWidth().padding(6.dp).clip(RoundedCornerShape(18.dp)).background(Container), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f).clickable(onClickLabel = stringResource(R.string.chat_quote_open), role = Role.Button) { session.find = ChatFind(quote.mark, quote) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) { Quoted(quote, session.who, 2) }
    RoundButton(Mark.Close, stringResource(R.string.chat_quote_drop), Faint, glyph = 14) { session.quote = null }
}
