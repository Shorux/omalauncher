@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.omalauncher.ui.chat

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.decodeSampled
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Fork: what helps to write a message: its place on the screen, what goes with it, dictated words, and finding a name by a few letters. */
internal const val LINES = 7

/** From so many on, the field can take the whole screen. */
internal const val MANY_LINES = 5

/** While the field has all the room, the talk above it stays as it was laid out, and is where it was afterwards. */
@Composable
internal fun Modifier.steady(held: Boolean): Modifier {
    val kept = remember { IntArray(1) }
    return clipToBounds().layout { it, limits ->
        if (!held) kept[0] = limits.maxHeight
        val height = if (held && kept[0] > 0) kept[0] else limits.maxHeight
        val drawn = it.measure(limits.copy(minHeight = if (held) height else limits.minHeight, maxHeight = height))
        layout(drawn.width, if (held) limits.maxHeight else drawn.height) { drawn.place(0, 0) }
    }
}

/** Those there is room for, the last of them cut short if need be; the first one always. */
@Composable
internal fun Fitting(
    modifier: Modifier,
    content: @Composable () -> Unit,
) = Layout(content, modifier) { all, limits ->
    var left = limits.maxWidth
    val drawn =
        all
            .asSequence()
            .withIndex()
            .takeWhile { (i, one) -> i == 0 || left >= 88.dp.roundToPx() || one.maxIntrinsicWidth(Constraints.Infinity) <= left }
            .map { (_, one) -> one.measure(Constraints(maxWidth = left.coerceAtLeast(0), maxHeight = limits.maxHeight)).also { left -= it.width } }
            .toList()
    val height = (drawn.maxOfOrNull { it.height } ?: 0).coerceIn(limits.minHeight, limits.maxHeight)
    layout(limits.maxWidth, height) {
        var x = 0
        for (one in drawn) {
            one.placeRelative(x, (height - one.height) / 2)
            x += one.width
        }
    }
}

/** So many characters at once aren't typed but pasted, by the field's menu or the keyboard: they go as a file. */
internal const val LONG_PASTE = 4000

internal fun longPaste(onPaste: (String) -> Unit) =
    InputTransformation {
        if (length - originalText.length < LONG_PASTE) return@InputTransformation
        val put = (0 until changes.changeCount).map { changes.getRange(it) }.maxByOrNull { it.length } ?: return@InputTransformation
        val text = asCharSequence().subSequence(put.min, put.max).toString()
        revertAllChanges()
        onPaste(text)
    }

internal fun attachPaste(
    context: Context,
    session: ChatSession,
    text: String,
) {
    val dir = File(context.cacheDir, "pasted")
    // Copied into Linux long ago.
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 60_000 }?.forEach { it.deleteRecursively() }
    val file = File(File(dir, System.nanoTime().toString()).apply { mkdirs() }, context.getString(R.string.chat_pasted) + ".txt")
    runCatching { file.writeText(text) }.onFailure { return Toast.makeText(context, R.string.chat_share_failed, Toast.LENGTH_LONG).show() }
    session.attach(listOf(Uri.fromFile(file)))
    Toast.makeText(context, R.string.chat_pasted_about, Toast.LENGTH_SHORT).show()
}

/** Where what's said goes: the cursor's place, or the end of what nobody has touched. With the spaces it needs around it. */
internal class Spoken(
    text: CharSequence,
    from: Int,
    to: Int,
    said: String,
) {
    val before = text.substring(0, from).let { if (it.isEmpty() || it.last().isWhitespace()) it else "$it " }
    val said = said.trim()
    val after = text.substring(to).let { if (it.isEmpty() || it.first().isWhitespace() || it.first() in ",.!?;:)»\"") it else " $it" }
}

internal fun spoken(
    draft: TextFieldState,
    touched: Boolean,
    said: String,
): Spoken {
    val text = draft.text
    return if (touched) Spoken(text, draft.selection.min, draft.selection.max, said) else Spoken(text, text.length, text.length, said)
}

internal fun TextFieldState.put(words: Spoken) {
    if (words.said.isEmpty()) return
    edit {
        replace(0, length, words.before + words.said + words.after)
        placeCursorBeforeCharAt(words.before.length + words.said.length)
    }
}

/** The message as it will be with what's heard so far, in the field's own place and shape: nothing moves when it lands. */
@Composable
internal fun Heard(
    words: Spoken,
    hint: String,
    whole: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val scroll = rememberScrollState()
    var drawn by remember { mutableStateOf<TextLayoutResult?>(null) }
    var height by remember { mutableIntStateOf(0) }
    val end = words.before.length + words.said.ifEmpty { hint }.length
    LaunchedEffect(drawn, height) {
        val d = drawn ?: return@LaunchedEffect
        if (height > 0) scroll.scrollTo((d.getLineBottom(d.getLineForOffset(end.coerceAtMost(d.layoutInput.text.length))).toInt() - height).coerceAtLeast(0))
    }
    val most = with(LocalDensity.current) { Sans.lineHeight.toDp() } * LINES
    Box(modifier.clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.chat_dictate_done), onClick = onClick).then(if (whole) Modifier else Modifier.heightIn(max = most)).onSizeChanged { height = it.height }.verticalScroll(scroll)) {
        val text =
            buildAnnotatedString {
                append(words.before)
                // Till then it's said where the words will go.
                withStyle(SpanStyle(color = if (words.said.isEmpty()) Faint else Palette.accent)) { append(words.said.ifEmpty { hint }) }
                append(words.after)
            }
        BasicText(text, style = Sans, onTextLayout = { drawn = it })
    }
}

private val BARS = listOf(0.45f, 0.75f, 1f, 0.75f, 0.45f)

/** That it hears, by how loud it is. */
@Composable
internal fun Loudness(level: () -> Float) {
    val color = Palette.accent
    Box(
        Modifier.size(28.dp, 20.dp).drawBehind {
            val w = 3.dp.toPx()
            val gap = (size.width - w * BARS.size) / (BARS.size - 1)
            BARS.forEachIndexed { i, part ->
                val h = w + (size.height - w) * part * level().coerceIn(0f, 1f)
                drawRoundRect(color, Offset(i * (w + gap), (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
            }
        },
    )
}

/** What goes with the message, in its order: a tap opens it, the cross takes it away. */
@Composable
internal fun Attachments(session: ChatSession) {
    if (session.files.isEmpty() && session.copying.isEmpty()) return
    val scroll = rememberScrollState()
    val count = session.files.size + session.copying.size
    var had by remember { mutableIntStateOf(count) }
    LaunchedEffect(count, scroll.maxValue) {
        // The newest is in sight.
        if (count > had) scroll.animateScrollTo(scroll.maxValue)
        if (count < had) had = count
    }
    Row(Modifier.fillMaxWidth().padding(6.dp).clip(RoundedCornerShape(18.dp)).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (file in session.files.toList()) Attached(file) { session.files.remove(file) }
        if (session.copying.isNotEmpty()) {
            Row(Modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(Container).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spot(Tone.working)
                BasicText(stringResource(R.string.chat_copying, session.copying.size), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp), maxLines = 1)
                RoundButton(Mark.Close, stringResource(R.string.chat_cancel), Faint, glyph = 14) { session.copying.clear() }
            }
        }
    }
}

@Composable
private fun Attached(
    path: String,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val store = LocalStore.current
    val open = LocalOpenFile.current
    val focus = LocalFocusManager.current
    val name = shownName(path)
    val size by produceState(0L, path) { value = withContext(Dispatchers.IO) { store.file(path)?.length() ?: 0L } }
    val image by produceState<ImageBitmap?>(null, path) { if (isImage(path)) value = withContext(Dispatchers.IO) { store.file(path)?.let { f -> runCatching { decodeSampled(f, 160, maxBytes = 8L * 1024 * 1024) }.getOrNull()?.asImageBitmap() } } }
    Row(Modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(Container), verticalAlignment = Alignment.CenterVertically) {
        val opens =
            Modifier.clickable(onClickLabel = stringResource(R.string.chat_look), role = Role.Button) {
                // Or the keyboard would stay over it.
                focus.clearFocus()
                open(path)
            }
        if (isImage(path)) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Container).then(opens).semantics { contentDescription = name }) { image?.let { Image(it, null, Modifier.size(64.dp), contentScale = ContentScale.Crop) } }
        } else {
            Row(opens.heightIn(min = 64.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(ChatIcons.File, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(toneOfFile(path)))
                Column(Modifier.widthIn(max = 170.dp)) {
                    BasicText(name, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    if (size > 0) BasicText(Formatter.formatShortFileSize(context, size), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint), maxLines = 1)
                }
            }
        }
        RoundButton(Mark.Close, stringResource(R.string.chat_detach_one, name), Faint, glyph = 14, onClick = onRemove)
    }
}

/** How well a name answers to what's typed of it, the less the better; null is not at all. Letters left out are no matter. */
internal fun fit(
    typed: String,
    name: String,
    about: String = "",
): Int? {
    if (typed.isEmpty() || name.startsWith(typed, ignoreCase = true)) return 0
    var at = name.indexOf(typed, ignoreCase = true)
    if (at >= 0) {
        while (at > 0) {
            if (!name[at - 1].isLetterOrDigit()) return 1
            at = name.indexOf(typed, at + 1, ignoreCase = true)
        }
        return 2
    }
    at = about.indexOf(typed, ignoreCase = true)
    while (at >= 0) {
        if (at == 0 || !about[at - 1].isLetterOrDigit()) return 3
        at = about.indexOf(typed, at + 1, ignoreCase = true)
    }
    if (typed.length < 2) return null
    // "cr" is code-review, and "wthr" is weather.owl.
    var next = 0
    for (i in name.indices) {
        if (next < typed.length && name[i].equals(typed[next], ignoreCase = true) && (next > 0 || i == 0 || !name[i - 1].isLetterOrDigit())) next++
    }
    return if (next == typed.length) 4 else null
}

/** Of a file the name counts first, then its folders. */
internal fun fitPath(
    typed: String,
    path: String,
): Int? {
    fit(typed, path.substringAfterLast('/'))?.let { return it }
    return if (path.contains(typed, ignoreCase = true)) 5 else null
}

/** The best first, and of equals those [used] last. */
internal fun <T> best(
    all: List<T>,
    used: List<String>,
    name: (T) -> String,
    fits: (T) -> Int?,
): List<T> = all.mapNotNull { one -> fits(one)?.let { Triple(it, used.indexOf(name(one)).let { n -> if (n < 0) Int.MAX_VALUE else n }, one) } }.sortedWith(compareBy({ it.first }, { it.second })).take(30).map { it.third }

/** The commands and files picked last, the newest first. */
internal object Picked {
    const val COMMANDS = "/"
    private const val KEPT = 12

    private fun prefs(context: Context) = context.getSharedPreferences("chat-picked", Context.MODE_PRIVATE)

    fun of(
        context: Context,
        what: String,
    ): List<String> = prefs(context).getString(what, null)?.lines().orEmpty()

    fun add(
        context: Context,
        what: String,
        one: String,
    ) = prefs(context).edit().putString(what, (listOf(one) + (of(context, what) - one)).take(KEPT).joinToString("\n")).apply()
}

/** A list over the field, of what its last word may become. */
@Composable
internal fun Offers(
    modifier: Modifier,
    content: @Composable () -> Unit,
) = Column(modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(20.dp)).background(Container).verticalScroll(rememberScrollState()).padding(6.dp)) { content() }

@Composable
internal fun Offer(
    name: String,
    about: String,
    onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
    BasicText(name, style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    if (about.isNotEmpty()) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1, overflow = TextOverflow.Ellipsis)
}

/** Words that are pressed, as tall as a finger. */
@Composable
internal fun Words(
    text: String,
    color: androidx.compose.ui.graphics.Color = Palette.accent,
    mark: Mark? = null,
    onClick: () -> Unit,
) = Row(
    Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    BasicText(text, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = color))
    if (mark != null) Glyph(mark, color, 14)
}
