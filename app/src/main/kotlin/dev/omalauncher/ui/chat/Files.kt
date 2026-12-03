package dev.omalauncher.ui.chat

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import dev.omalauncher.R
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatUndone
import dev.omalauncher.chat.FileChange
import dev.omalauncher.ui.files.isText
import dev.omalauncher.ui.files.mimeOf
import dev.omalauncher.voice.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Fork: files of Linux's in the chat, and their way to the phone's apps. */
internal enum class FileKind { Gone, Folder, Text, Other }

/** On a thread of its own: it's read to tell. */
internal fun fileKind(
    file: File?,
    name: String,
): FileKind =
    when {
        file == null || !file.exists() -> FileKind.Gone
        file.isDirectory -> FileKind.Folder
        isText(name, file) -> FileKind.Text
        else -> FileKind.Other
    }

internal fun toast(
    context: Context,
    text: Int,
) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** To the app the phone opens such files with, or to one the user picks to [share] it with. */
internal fun handOver(
    context: Context,
    file: File?,
    share: Boolean,
) {
    if (file == null || !file.isFile) return toast(context, R.string.chat_file_gone)
    val uri = runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", file) }.getOrNull() ?: return toast(context, R.string.chat_file_stays)
    val mime = mimeOf(file.name) ?: "*/*"
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The app picked reads it through the clip, which the chooser passes on.
    send.clipData = ClipData.newUri(context.contentResolver, "", uri)
    try {
        context.startActivity(if (share) Intent.createChooser(send, null) else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        // Nothing here opens it, but something may take it.
        if (share) toast(context, R.string.chat_file_no_app) else handOver(context, file, share = true)
    }
}

/** What Claude made for the user rather than for the work: what it sent, and what it put among the phone's files. */
internal fun given(
    turn: List<ChatItem>,
): List<String> =
    turn
        .filterIsInstance<ChatItem.Tools>()
        .flatMap { it.steps }
        .filter { it.act?.what == SEND_FILE && !it.failed && it.result != null }
        .flatMap { step -> step.detail.lines().filter { it.startsWith("/") } }

internal fun createdFor(changes: List<FileChange>): List<String> = changes.filter { it.what == ChatUndone.What.Created && it.path.startsWith("/sdcard/") }.map { it.path }

internal const val SEND_FILE = "SendUserFile"
private const val MAX_CARDS = 6

@Composable
internal fun Given(
    paths: List<String>,
    /** With pictures of its own, that aren't shown again. */
    words: String,
) {
    val shown = paths.distinct().filterNot { isImage(it) && "]($it)" in words }.take(MAX_CARDS)
    if (shown.isEmpty()) return
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (path in shown) if (isImage(path)) Thumbnail(path) else FileCard(path, shares = true)
    }
}

@Composable
internal fun FileCard(
    path: String,
    shares: Boolean = false,
) {
    val context = LocalContext.current
    val store = LocalStore.current
    val openFile = LocalOpenFile.current
    // -1 is gone.
    val size by produceState(0L, path) { value = withContext(Dispatchers.IO) { store.file(path)?.length() ?: -1L } }
    Row(
        Modifier
            .then(if (shares) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .background(Container)
            // A page is to be seen, not its text.
            .clickable { if (shares && path.substringAfterLast('.').lowercase() in SEEN) handOver(context, store.file(path), share = false) else openFile(path) }
            .heightIn(min = 52.dp)
            .padding(start = 8.dp, end = if (shares) 2.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val tone = if (size < 0) Faint else toneOfFile(path)
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tone.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Image(ChatIcons.File, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(tone))
        }
        Column(Modifier.weight(1f, fill = shares).padding(vertical = 8.dp)) {
            BasicText(shownName(path), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (size != 0L) BasicText(if (size < 0) stringResource(R.string.chat_file_gone) else Formatter.formatShortFileSize(context, size), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint))
        }
        if (shares && size >= 0) ShareButton(Faint) { handOver(context, store.file(path), share = true) }
    }
}

private val SEEN = setOf("html", "htm", "svg")

@Composable
internal fun ShareButton(
    color: Color,
    background: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    val about = stringResource(R.string.chat_share)
    Box(Modifier.size(48.dp).clip(CircleShape).background(background).clickable(onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) {
        Image(ChatIcons.Share, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(color))
    }
}
