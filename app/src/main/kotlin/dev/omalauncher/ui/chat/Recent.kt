package dev.omalauncher.ui.chat

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.rememberAskPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fork: one of the phone's newest pictures. */
internal class RecentPhoto(
    val uri: Uri,
    val at: Long,
    val small: ImageBitmap,
)

private const val RECENT = 12

@RequiresApi(33)
private fun recentPhotos(context: Context): List<RecentPhoto> {
    val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val newest =
        Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Images.Media.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, RECENT)
        }
    val out = ArrayList<RecentPhoto>()
    context.contentResolver.query(images, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED), newest, null)?.use { c ->
        while (c.moveToNext() && out.size < RECENT) {
            val uri = ContentUris.withAppendedId(images, c.getLong(0))
            val small = runCatching { context.contentResolver.loadThumbnail(uri, Size(320, 320), null) }.getOrNull() ?: continue
            out += RecentPhoto(uri, c.getLong(1) * 1000, small.asImageBitmap())
        }
    }
    return out
}

/** The newest pictures, mostly screenshots, without leaving for the gallery; until they may be seen, what offers that. [others]: the other ways. */
@Composable
internal fun Recent(
    onAttach: (List<Uri>) -> Unit,
    others: @Composable () -> Unit,
) {
    if (Build.VERSION.SDK_INT < 33) return others()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberAskPermission(Manifest.permission.READ_MEDIA_IMAGES) { allowed = it }
    if (!allowed) {
        Action(stringResource(R.string.chat_recent), icon = ChatIcons.Clock, about = stringResource(R.string.chat_recent_about), onClick = ask)
        return others()
    }
    val photos by produceState<List<RecentPhoto>?>(null) { value = withContext(Dispatchers.IO) { runCatching { recentPhotos(context) }.getOrDefault(emptyList()) } }
    RecentRow(photos, onAttach, others)
}

/** Null while they're looked for, at the height they'll have. */
@Composable
internal fun RecentRow(
    photos: List<RecentPhoto>?,
    onAttach: (List<Uri>) -> Unit,
    others: @Composable () -> Unit,
) {
    if (photos?.isEmpty() == true) {
        BasicText(stringResource(R.string.chat_recent_none), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
        return others()
    }
    val chosen = remember { mutableStateListOf<Uri>() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (photos == null) repeat(4) { Box(Modifier.size(88.dp).clip(RoundedCornerShape(20.dp)).background(Container)) }
        for (photo in photos.orEmpty()) {
            val number = chosen.indexOf(photo.uri) + 1
            val about = stringResource(R.string.chat_recent_one, clock(photo.at))
            Box(
                Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Container)
                    .toggleable(number > 0) { if (it) chosen += photo.uri else chosen -= photo.uri }
                    .semantics { contentDescription = about },
            ) {
                Image(photo.small, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (number > 0) {
                    Box(Modifier.fillMaxSize().background(Palette.accent.copy(alpha = 0.3f)))
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) {
                        BasicText("$number", style = Sans.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = Palette.background))
                    }
                }
            }
        }
    }
    // In the others' place, or the next picture would move from under the finger.
    var height by remember { mutableIntStateOf(0) }
    if (chosen.isEmpty()) {
        Column(Modifier.onSizeChanged { height = it.height }) { others() }
    } else {
        Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { height.toDp() })) {
            Pill(stringResource(R.string.chat_recent_attach, chosen.size), Modifier.fillMaxWidth().padding(top = 4.dp), filled = true) { onAttach(chosen.toList()) }
        }
    }
}
