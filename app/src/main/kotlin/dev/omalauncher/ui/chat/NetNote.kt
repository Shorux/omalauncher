package dev.omalauncher.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.ChatTrouble

/** Whether [item], the chat's last, is to be a [NetNote]: it waits for a connection, or broke off without one. */
@Composable
internal fun forNet(
    store: ChatStore,
    session: ChatSession,
    item: ChatItem.Note,
) = session.netKey in store.net.waits || ChatTrouble.told(LocalContext.current, item.text)?.ofNet == true

/** Fork: the chat stands still for want of a connection. It goes on with that by itself, if the user says so. */
@Composable
internal fun NetNote(
    store: ChatStore,
    session: ChatSession,
    item: ChatItem.Note,
) {
    val waits = session.netKey in store.net.waits
    val unsaid = session.held.isNotEmpty()
    val offline = store.net.absent
    // Nothing is broken once it's known how it goes on.
    val tone = if (waits) Tone.waiting else Tone.bad
    val gone = waits && !unsaid && item.text == wordsOf(session.who, R.string.chat_trouble_net)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(if (gone) wordsOf(session.who, R.string.chat_net_gone) else item.text, style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp))
            if (waits && !unsaid) BasicText(stringResource(R.string.chat_net_planned), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium))
        }
        Pills {
            if (waits) {
                Pill(stringResource(if (unsaid) R.string.chat_net_dont_send else R.string.chat_go_on_drop), onClick = session::stopWaiting)
                // The phone thinks there's a connection, and the user may know better than this does whether it's of use.
                if (store.net.blocked) Pill(stringResource(R.string.chat_net_now), onClick = session::goOn)
            } else {
                Pill(stringResource(R.string.chat_net_later), filled = offline, onClick = session::goOnLater)
                if (!offline) Pill(stringResource(R.string.chat_continue), filled = true, onClick = session::goOn)
            }
        }
    }
}
