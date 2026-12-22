package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatReady
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.theme.Palette

internal sealed interface ReadyScreen {
    data object All : ReadyScreen

    /** [text]: for one that isn't kept yet. */
    data class One(
        val ready: ChatReady?,
        val text: String = "",
    ) : ReadyScreen
}

/** Whether the next words are the user's: there's nothing in the field and Claude does nothing. */
internal fun turnIn(
    session: ChatSession,
    empty: Boolean,
) = empty && !session.busy && !session.busyElsewhere && !session.loading && session.editing == null

/** Fork: what's likely said next, by Claude: in the empty field, as in the Claude app, and its button makes it the user's words, to be sent or changed. */
@Composable
internal fun Suggested(
    words: String,
    onTake: () -> Unit,
) {
    val about = stringResource(R.string.chat_suggested_take)
    val edge = Palette.foreground.copy(alpha = 0.24f)
    val button =
        // It's drawn higher than the room it takes: the field stays as high as with words in it.
        InlineTextContent(Placeholder(38.sp, 16.sp, PlaceholderVerticalAlign.TextCenter)) {
            Box(
                Modifier.fillMaxWidth().requiredHeight(with(LocalDensity.current) { 24.sp.toDp() }).clip(CircleShape).border(1.dp, edge, CircleShape).clickable(role = Role.Button, onClick = onTake).semantics { contentDescription = about },
                contentAlignment = Alignment.Center,
            ) { Glyph(Mark.Right, Faint, 14) }
        }
    val shown = remember(words) { inLine(words).let { if (it.length > SUGGESTED) it.take(SUGGESTED).trimEnd() + "…" else it } }
    BasicText(
        buildAnnotatedString {
            append(shown)
            append("  ")
            appendInlineContent(TAKE, " ")
        },
        style = Sans.copy(color = Faint),
        inlineContent = mapOf(TAKE to button),
    )
}

private fun inLine(words: String) = words.replace(Regex("\\s+"), " ").trim()

/** Whether [Suggested] shows all of it, so that it can be sent as it is. */
internal fun seenWhole(words: String) = inLine(words).length <= SUGGESTED

private const val TAKE = "take"

/** All of it is there once it's taken. */
private const val SUGGESTED = 160

/** Fork: what the user asks for often, over the empty field. */
@Composable
internal fun ReadyRow(
    store: ChatStore,
    session: ChatSession,
    onScreen: (ReadyScreen) -> Unit,
) {
    fun say(
        text: String,
        send: Boolean,
    ) {
        session.draft.edit {
            replace(0, length, text)
            placeCursorAtEnd()
        }
        if (send) session.send()
    }
    val flight = LocalFlight.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (ready in store.ready) {
            key(ready.text) {
                val here = remember { Whence() }
                Box(
                    here.modifier
                        .raised(18.dp, lifted = false)
                        .combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.chat_ready_one), onLongClick = { onScreen(ReadyScreen.One(ready)) }) {
                            if (ready.send) flight?.begin(here.at)
                            say(ready.text, ready.send)
                        }
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(ready.text.lineSequence().first(), Modifier.widthIn(max = 220.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Palette.foreground), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun ReadySheet(
    store: ChatStore,
    screen: ReadyScreen,
    onScreen: (ReadyScreen) -> Unit,
    onDismiss: () -> Unit,
) = key(screen) {
    when (screen) {
        ReadyScreen.All ->
            Sheet(stringResource(R.string.chat_ready), onDismiss) {
                Meaning(stringResource(R.string.chat_ready_about))
                for (ready in store.ready) Choice(ready.text.lineSequence().first(), stringResource(if (ready.send) R.string.chat_ready_sends else R.string.chat_ready_fills), false) { onScreen(ReadyScreen.One(ready)) }
                Pills(Modifier.padding(top = 10.dp)) { Pill(stringResource(R.string.chat_ready_new), filled = true) { onScreen(ReadyScreen.One(null)) } }
            }
        is ReadyScreen.One -> {
            val old = screen.ready
            Sheet(stringResource(if (old == null) R.string.chat_ready_new else R.string.chat_ready_one), onDismiss) {
                val text = rememberTextFieldState(old?.text ?: screen.text)
                var send by remember { mutableStateOf(old?.send ?: true) }
                Field(text, stringResource(R.string.chat_ready_hint), Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp))
                Switch(stringResource(R.string.chat_ready_send), send) { send = it }

                fun keep(toFront: Boolean) {
                    store.keepReady(old, ChatReady(text.text.toString().trim(), send), toFront)
                    onDismiss()
                }
                if (old != null && store.ready.firstOrNull() != old && text.text.isNotBlank()) Action(stringResource(R.string.chat_ready_front), icon = ChatIcons.Ready) { keep(toFront = true) }
                Pills(Modifier.padding(top = 10.dp)) {
                    if (old == null) {
                        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
                    } else {
                        Pill(stringResource(R.string.chat_delete)) {
                            store.keepReady(old, null)
                            onDismiss()
                        }
                    }
                    Pill(stringResource(R.string.chat_save), filled = true, enabled = text.text.isNotBlank()) { keep(toFront = false) }
                }
            }
        }
    }
}
