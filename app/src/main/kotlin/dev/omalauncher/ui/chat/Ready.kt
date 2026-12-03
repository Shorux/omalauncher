package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatReady
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.ui.Palette

internal sealed interface ReadyScreen {
    data object All : ReadyScreen

    /** [text]: for one that isn't kept yet. */
    data class One(
        val ready: ChatReady?,
        val text: String = "",
    ) : ReadyScreen
}

/** Fork: what the user asks for often. Only while there's nothing in the field and Claude does nothing: then it's the next thing to say. */
@Composable
internal fun ReadyRow(
    store: ChatStore,
    session: ChatSession,
    empty: Boolean,
    onScreen: (ReadyScreen) -> Unit,
) {
    if (!empty || session.busy || session.busyElsewhere || session.loading || session.editing != null) return
    // "Go on" is for a chat that has begun.
    val shown = if (session.items.isEmpty()) store.ready.filterNot(store::isFirst) else store.ready
    if (shown.isEmpty()) return
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (ready in shown) {
            key(ready.text) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Container)
                        .combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.chat_ready_one), onLongClick = { onScreen(ReadyScreen.One(ready)) }) {
                            session.draft.edit {
                                replace(0, length, ready.text)
                                placeCursorAtEnd()
                            }
                            if (ready.send) session.send()
                        }.heightIn(min = 40.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                BasicText(stringResource(R.string.chat_ready_about), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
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
