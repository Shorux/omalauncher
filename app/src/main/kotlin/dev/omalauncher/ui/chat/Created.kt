package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.R
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.Created
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fork: what Claude made in the chats, the newest first, each as it looks: after the Claude app's artifacts. */
@Composable
internal fun CreatedScreen(
    store: ChatStore,
    grid: LazyGridState,
    /** Null is everything. */
    pictures: MutableState<Boolean?>,
    onMenu: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(store) {
        val look = scope.launch { store.created.look() }
        onPauseOrDispose { look.cancel() }
    }
    var held by remember { mutableStateOf<Created?>(null) }
    val all = store.created.all
    val kind = pictures.value
    val some = remember(all, kind) { all?.filter { kind == null || it.picture == kind } }
    val beside = remember(some) { Beside(some.orEmpty().filter { it.picture }.map { it.path }) }
    MainPage(stringResource(R.string.chat_tab_created), onMenu) {
        CompositionLocalProvider(LocalPictures provides beside) {
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                Modifier.fillMaxSize(),
                state = grid,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 40.dp + TAB_BAR),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val whole: (String, @Composable () -> Unit) -> Unit = { key, what -> item(key = key, span = { GridItemSpan(maxLineSpan) }) { what() } }
                if (!all.isNullOrEmpty()) {
                    whole("kinds") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip(stringResource(R.string.chat_all), kind == null) { pictures.value = null }
                            Chip(stringResource(R.string.chat_created_pictures), kind == true) { pictures.value = true }
                            Chip(stringResource(R.string.chat_created_files), kind == false) { pictures.value = false }
                        }
                    }
                }
                when {
                    all == null -> whole("looking") { Later { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pulse(size = 10)
                        BasicText(stringResource(R.string.chat_created_looking), style = Sans.copy(color = Faint))
                    } } }
                    all.isEmpty() -> whole("none") { EmptyNote(stringResource(R.string.chat_created_none), stringResource(R.string.chat_created_none_about)) }
                    some.isNullOrEmpty() -> whole("none of these") { EmptyNote(stringResource(R.string.chat_created_none_kind), null) }
                }
                items(some.orEmpty(), key = { it.path }) { one -> CreatedTile(store, one) { held = one } }
            }
        }
    }
    held?.let { one ->
        val context = LocalContext.current
        val openFile = LocalOpenFile.current
        val chat = store.saved.firstOrNull { it.id == one.chat }
        OverBar {
            Sheet(shownName(one.path), { held = null }) {
                Action(stringResource(R.string.chat_created_open), icon = ChatIcons.File, about = one.path) {
                    held = null
                    openFile(one.path)
                }
                if (chat != null) {
                    Action(stringResource(R.string.chat_created_open_chat), icon = ChatIcons.Chat, about = chat.title) {
                        held = null
                        store.openSaved(chat)
                    }
                }
                Action(stringResource(R.string.chat_share), icon = ChatIcons.Share) {
                    held = null
                    handOver(context, store.place(one.path), share = true)
                }
            }
        }
    }
}

@Composable
private fun CreatedTile(
    store: ChatStore,
    one: Created,
    onMore: () -> Unit,
) = Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Container)) {
    val name = shownName(one.path)
    val room = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp).fillMaxWidth().aspectRatio(1.15f)
    if (one.picture) {
        val image = small(one.path)
        Box(room.shows(one.path, 14.dp, label = stringResource(R.string.chat_created_open)).semantics { contentDescription = name }) {
            // Of a page the top says what it is.
            image?.let { Image(it, null, Modifier.fillMaxSize(), alignment = if (it.height > it.width) Alignment.TopCenter else Alignment.Center, contentScale = ContentScale.Crop) }
        }
    } else {
        val openFile = LocalOpenFile.current
        val start by produceState<String?>(null, one) { value = withContext(Dispatchers.IO) { startOf(store, one.path) } }
        Box(room.clip(RoundedCornerShape(14.dp)).background(Container).clickable(role = Role.Button, onClickLabel = stringResource(R.string.chat_created_open)) { openFile(one.path) }.semantics { contentDescription = name }) {
            val words = start
            if (words.isNullOrBlank()) {
                val tone = toneOfFile(one.path)
                Image(ChatIcons.File, null, Modifier.align(Alignment.Center).size(36.dp), colorFilter = ColorFilter.tint(tone))
            } else {
                // How it looks, not to be read: its name is under it.
                BasicText(words, Modifier.padding(10.dp).clearAndSetSemantics {}, style = CodeStyle.copy(fontSize = 8.sp, lineHeight = 11.sp, color = Faint), softWrap = true, overflow = TextOverflow.Clip)
            }
        }
    }
    val more = stringResource(R.string.chat_created_more, name)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onMore).semantics { contentDescription = more }.heightIn(min = 56.dp).padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(name, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            BasicText(DateUtils.getRelativeTimeSpanString(one.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint), maxLines = 1)
        }
        Glyph(Mark.More, Faint, 16)
    }
}

/** Its first lines, when it's of words. */
private fun startOf(
    store: ChatStore,
    path: String,
): String? {
    val file = store.place(path)?.takeIf { it.isFile } ?: return null
    if (fileKind(file, path.substringAfterLast('/')) != FileKind.Text) return null
    return runCatching {
        val start = CharArray(700)
        val n = file.reader().use { it.read(start) }
        if (n > 0) String(start, 0, n).lineSequence().filter { it.isNotBlank() }.take(14).joinToString("\n") { it.take(80) } else null
    }.getOrNull()
}
