package dev.omalauncher.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import dev.omalauncher.chat.SavedChat
import dev.omalauncher.R
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.voice.isImage

private const val SHOWN = 12

/** Fork: which chat something another app shared goes to. */
@Composable
internal fun ShareTo(
    store: ChatStore,
    shared: ChatStore.Shared,
) = Sheet(stringResource(R.string.chat_share_to), store::drop) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (file in shared.files) {
            if (isImage(file)) {
                SmallPicture(file)
            } else {
                BasicText(
                    shownName(file),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Container).padding(12.dp).widthIn(max = 220.dp),
                    style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
        if (shared.loading && shared.files.isEmpty()) Pulse()
    }
    if (shared.text.isNotEmpty()) BasicText(shared.text, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint), maxLines = 3, overflow = TextOverflow.Ellipsis)
    Pill(stringResource(R.string.chat_new), Modifier.fillMaxWidth().padding(top = 12.dp), filled = true) { store.shareTo(null) }
    val search = rememberTextFieldState()
    val word = search.text.toString().trim()
    // Where the user was comes first.
    val all = (store.saved.filter { it.id == store.current?.id } + store.saved.filter { it.id in store.pins } + store.saved.filter { it.id !in store.schedule.past }).distinctBy { it.id }
    if (all.isEmpty()) return@Sheet
    SheetHeading(stringResource(R.string.chat_share_in))
    if (all.size > SHOWN || store.hasOlder) {
        // Any of them can be looked for, not only those listed so far.
        if (word.isNotEmpty()) LaunchedEffect(Unit) { store.older(all = true) }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(18.dp)).background(Container).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(search, stringResource(R.string.chat_search), Modifier.weight(1f).padding(vertical = 14.dp), lines = 1)
            Box(Modifier.size(48.dp)) { if (search.text.isNotEmpty()) RoundButton(Mark.Close, stringResource(R.string.chat_search_clear), Faint) { search.clearText() } }
        }
    }
    val found = all.filter { word.isEmpty() || it.title.contains(word, ignoreCase = true) || it.last.contains(word, ignoreCase = true) }.take(SHOWN)
    // As high as it was with all of them: the sheet stands on the screen's bottom, and the field would go down from under the finger.
    var height by remember { mutableIntStateOf(0) }
    Column(Modifier.heightIn(min = with(LocalDensity.current) { height.toDp() }).onSizeChanged { height = maxOf(height, it.height) }) {
        if (found.isEmpty()) EmptyNote(stringResource(R.string.chat_not_found), null)
        for (chat in found) Target(chat, word) { store.shareTo(chat) }
    }
}

@Composable
private fun Target(
    chat: SavedChat,
    word: String,
    onClick: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
    verticalArrangement = Arrangement.Center,
) {
    BasicText(lit(chat.title, word), style = Sans.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    BasicText(AnnotatedString(clock(chat.at) + " · ") + lit(chat.last, word), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
}
