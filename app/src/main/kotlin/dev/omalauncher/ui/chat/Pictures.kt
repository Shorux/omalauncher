package dev.omalauncher.ui.chat

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.annotation.WorkerThread
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import dev.omalauncher.R
import dev.omalauncher.chat.ChatSeen
import dev.omalauncher.chat.ChatStep
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.graphics.decodeSampled
import dev.omalauncher.storage.mimeOf
import dev.omalauncher.ui.keepInView
import dev.omalauncher.ui.zoomAround
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fork: pictures in the chat, in a row, and whole on the screen. */
internal class ShownPictures(
    val paths: List<String>,
    val at: Int,
    val places: Map<String, Place> = emptyMap(),
)

/** Where a small picture is in the talk: the whole one grows out of it, and goes back into it. */
internal class Place(
    val corner: Dp,
) {
    var at: LayoutCoordinates? = null

    /** A small one isn't cut to fill its room. */
    var inside = false

    /** It's the one on the whole screen now, so it isn't here. */
    var away by mutableStateOf(false)
}

/** Those of the message a picture is in: from one it's a swipe to the next. */
internal class Beside(
    val paths: List<String>,
) {
    val places = HashMap<String, Place>()
}

internal val LocalPictures = compositionLocalOf<Beside?> { null }

internal val LocalShowPictures = staticCompositionLocalOf<(ShownPictures) -> Unit> { {} }

@Composable
internal fun Modifier.shows(
    path: String,
    corner: Dp,
    inside: Boolean = false,
    enabled: Boolean = true,
    label: String? = null,
    before: () -> Unit = {},
): Modifier {
    val show = LocalShowPictures.current
    val beside = LocalPictures.current?.takeIf { path in it.paths }
    val place = remember(path) { Place(corner) }
    place.inside = inside
    return onPlaced {
        place.at = it
        if (beside != null && beside.places[path]?.at?.isAttached != true) beside.places[path] = place
    }.graphicsLayer { alpha = if (place.away) 0f else 1f }
        .clip(RoundedCornerShape(corner))
        .background(Container)
        .clickable(enabled = enabled, onClickLabel = label) {
            before()
            beside?.places?.put(path, place)
            show(if (beside != null) ShownPictures(beside.paths, beside.paths.indexOf(path), beside.places) else ShownPictures(listOf(path), 0, mapOf(path to place)))
        }
}

/** The chat whose pictures are in sight, and what it looked at under a name; null where that can't be known. */
internal class SeenIn(
    val chat: String,
    val lastLook: (String) -> ChatStep?,
)

internal val LocalSeenIn = staticCompositionLocalOf<SeenIn?> { null }

/** The picture this step looked at, as it was then: null until it's known, the file's own name when there's nothing better. */
@Composable
internal fun asSeen(step: ChatStep): String? {
    val store = LocalStore.current
    val chat = LocalSeenIn.current?.chat
    val path = step.detail
    val known = remember(path, step.id, step.result != null) { store.seen.there(step.id, path) ?: path.takeIf { chat == null || step.result == null || same(store, step) } }
    val shown by produceState(known, path, step.id, step.result != null) {
        value = known
        if (known == null && chat != null) value = withContext(Dispatchers.IO) { store.transcript(chat)?.let { store.seen.take(it, step.id, path) } } ?: path
    }
    return shown
}

/** The file is there, and nobody has drawn it anew since. When a step of an older talk was isn't known, so its picture is the transcript's. */
private fun same(
    store: ChatStore,
    step: ChatStep,
) = store.file(step.detail)?.let { step.at > 0 && it.lastModified() <= step.at + 1000 } == true

/** One shown in an answer that's gone since: Claude had looked at it itself. */
@Composable
private fun goneButSeen(path: String): String? {
    val seen = LocalSeenIn.current ?: return null
    if (path.startsWith(ChatSeen.SEEN)) return null
    return remember(seen, path) { seen.lastLook(path) }?.let { asSeen(it) }?.takeIf { it != path }
}

/** A camera writes which side is up beside the picture, not in it. */
private fun turnOf(file: File): Matrix? {
    if (file.extension.lowercase() !in TURNED) return null
    val way = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
    if (way !in 2..8) return null
    return Matrix().apply {
        when (way) { 3, 4 -> postRotate(180f); 5, 6 -> postRotate(90f); 7, 8 -> postRotate(270f) }
        if (way == 2 || way == 4 || way == 5 || way == 7) postScale(-1f, 1f)
    }
}

private val TURNED = setOf("jpg", "jpeg", "webp")

/** The right way up, and smaller than asked for rather than not at all when there'd be more than [maxBytes] of it. */
@WorkerThread
internal fun pictureOf(
    file: File,
    side: Int,
    maxBytes: Long,
): ImageBitmap? {
    val drawn = listOf(side, side / 2, side / 4, side / 8).firstNotNullOfOrNull { runCatching { decodeSampled(file, it, maxBytes = maxBytes) }.getOrNull() } ?: return null
    val turn = turnOf(file) ?: return drawn.asImageBitmap()
    return runCatching { Bitmap.createBitmap(drawn, 0, 0, drawn.width, drawn.height, turn, true) }.getOrDefault(drawn).asImageBitmap()
}

/** Null for what isn't a picture, or is gone. */
internal fun pictureSize(file: File?): IntSize? {
    if (file == null) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.path, o) }
    if (o.outWidth <= 0 || o.outHeight <= 0) return null
    val turns = turnOf(file)?.let { m -> FloatArray(9).also(m::getValues)[Matrix.MSCALE_X].let { x -> abs(x) < 0.01f } } == true
    return if (turns) IntSize(o.outHeight, o.outWidth) else IntSize(o.outWidth, o.outHeight)
}

private val sizes = LruCache<String, IntSize>(200)

/** Those just seen: come to again, one is there at once. */
private val seenPictures = LruCache<String, ImageBitmap>(32)

@Composable
internal fun small(path: String): ImageBitmap? {
    val store = LocalStore.current
    val image by produceState(seenPictures[path], path) {
        value =
            withContext(Dispatchers.IO) {
                val f = store.file(path) ?: return@withContext null
                // It may have been drawn anew since.
                val drawn = "$path ${f.lastModified()} ${f.length()}"
                seenPictures[drawn] ?: pictureOf(f, 400, 16L * 1024 * 1024)?.also { seenPictures.put(drawn, it) }
            }?.also { seenPictures.put(path, it) }
    }
    return image
}

/** How much room it's given, so that a tall one isn't a thread and an icon can be touched; what's over is cut off. */
internal fun roomFor(
    size: IntSize,
    density: Float,
): Pair<Float, Float> {
    val w = size.width / density
    val h = size.height / density
    val by = minOf(1f, 220 / w, 260 / h)
    return (w * by).coerceAtLeast(96f) to (h * by).coerceAtLeast(64f)
}

@Composable
internal fun Thumbnail(path: String) {
    val store = LocalStore.current
    // Its first bytes are read here, not on another thread: so the room for it is there with the words around it.
    val size = remember(path) { sizes[path] ?: pictureSize(store.file(path))?.also { sizes.put(path, it) } }
    if (size == null) return goneButSeen(path)?.let { Thumbnail(it) } ?: FileCard(path)
    val image = small(path)
    val (w, h) = roomFor(size, LocalDensity.current.density)
    val icon = size.width <= w * 1.5f && size.height <= h * 1.5f
    Box(Modifier.size(w.dp, h.dp).shows(path, 16.dp, inside = icon), contentAlignment = Alignment.Center) {
        image?.let { Image(it, shownName(path), Modifier.fillMaxSize(), alignment = if (h > w) Alignment.TopCenter else Alignment.Center, contentScale = if (icon) ContentScale.Inside else ContentScale.Crop) }
    }
}

/** As high as a line, beside its words. Nothing where the file is gone. */
@Composable
internal fun Mini(path: String) {
    val store = LocalStore.current
    remember(path) { sizes[path] ?: pictureSize(store.file(path))?.also { sizes.put(path, it) } } ?: return
    val image = small(path)
    Box(Modifier.size(44.dp, 32.dp).shows(path, 8.dp)) {
        image?.let { Image(it, shownName(path), Modifier.fillMaxSize(), alignment = if (it.height > it.width) Alignment.TopCenter else Alignment.Center, contentScale = ContentScale.Crop) }
    }
}

/** The user's own, in their message: they know what's on them, so it's enough to tell them apart. What's gone is said as of any file. */
@Composable
internal fun OwnPictures(paths: List<String>) {
    val store = LocalStore.current
    val (there, gone) = remember(paths) { paths.partition { path -> (sizes[path] ?: pictureSize(store.file(path))?.also { sizes.put(path, it) }) != null } }
    if (there.isNotEmpty()) {
        CompositionLocalProvider(LocalPictures provides remember(there) { Beside(there) }) {
            BoxWithConstraints {
                val side = ownSide(there.size, maxWidth.value).dp
                LazyRow(Modifier.clip(RoundedCornerShape(16.dp)), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(there) { _, path -> Tile(path, side, side) } }
            }
        }
    }
    for (path in gone) FileCard(path)
}

/** When not all of them fit, half of the last one is in sight, so it's plain there are more. */
internal fun ownSide(
    count: Int,
    room: Float,
): Float = if (count * (OWN + 8) - 8 <= room) OWN else generateSequence(1) { it + 1 }.map { (room - it * 8) / (it + 0.5f) }.first { it <= OWN }

private const val OWN = 80f

/** Beside each other, all as big, whatever their shapes are; the last one in sight is cut, so it's plain there are more. */
@Composable
internal fun PictureRow(paths: List<String>) {
    if (paths.size == 1) return Thumbnail(paths[0])
    BoxWithConstraints {
        val width = if (paths.size == 2) minOf(160.dp, (maxWidth - 8.dp) / 2) else ((maxWidth - 16.dp) / 2.4f).coerceIn(88.dp, 160.dp)
        LazyRow(Modifier.clip(RoundedCornerShape(16.dp)), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(paths) { _, path -> Tile(path, width) } }
    }
}

@Composable
private fun Tile(
    path: String,
    width: Dp,
    height: Dp = width * 4 / 3,
) {
    val store = LocalStore.current
    val size = remember(path) { sizes[path] ?: pictureSize(store.file(path))?.also { sizes.put(path, it) } }
    val image = small(path)
    if (size == null) goneButSeen(path)?.let { return Tile(it, width, height) }
    Box(Modifier.size(width, height).shows(path, 16.dp, enabled = size != null), contentAlignment = Alignment.Center) {
        if (image != null) {
            // Of a page the top says what it is.
            Image(image, shownName(path), Modifier.fillMaxSize(), alignment = if (image.height > image.width) Alignment.TopCenter else Alignment.Center, contentScale = ContentScale.Crop)
        } else if (size == null) {
            BasicText(shownName(path) + "\n" + stringResource(R.string.chat_file_gone), Modifier.padding(10.dp), style = Sans.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Faint, textAlign = TextAlign.Center), maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** How one of them is looked at on the whole screen. */
private class Look {
    var image by mutableStateOf<ImageBitmap?>(null)
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
}

/** A small picture's room, what of it is in sight, and how round it is. */
private class Start(
    val room: Rect,
    val seen: Rect,
    val corner: Dp,
)

private fun startOf(
    place: Place?,
    image: ImageBitmap,
    here: LayoutCoordinates?,
): Start? {
    val at = place?.at?.takeIf { it.isAttached } ?: return null
    if (here?.isAttached != true) return null
    val seen = here.localBoundingBoxOf(at)
    if (seen.width < 1f || seen.height < 1f) return null
    val room = here.localBoundingBoxOf(at, clipBounds = false)
    if (!place.inside) return Start(room, seen, place.corner)
    val by = minOf(1f, room.width / image.width, room.height / image.height)
    return Rect(room.center - Offset(image.width * by / 2, image.height * by / 2), Size(image.width * by, image.height * by)).let { Start(it, it, 0.dp) }
}

/** All of the screen, over everything: it grows out of the small one and goes back into it. Pulled down, it goes away. */
@Composable
internal fun PictureScreen(
    shown: ShownPictures,
    onDismiss: () -> Unit,
) {
    val store = LocalStore.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(shown.at) { shown.paths.size }
    var bars by remember { mutableStateOf(true) }
    var pulled by remember { mutableStateOf(Offset.Zero) }
    var leaves by remember { mutableStateOf(false) }
    // From the small one's place to the whole screen.
    val grown = remember { Animatable(0f) }
    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val looks = remember { HashMap<Int, Look>() }
    val enough = with(LocalDensity.current) { 110.dp.toPx() }
    val path = shown.paths[pager.currentPage.coerceIn(shown.paths.indices)]
    val place = shown.places[path]

    fun away() = (pulled.y / (enough * 3)).coerceIn(0f, 1f)

    fun shrunk() = 1f - 0.3f * away()

    fun image() = looks[pager.currentPage]?.image ?: seenPictures[path]

    fun start() = image()?.let { startOf(place, it, here) }

    fun close() {
        if (leaves) return
        leaves = true
        scope.launch {
            grown.animateTo(0f, tween(240, easing = Goes))
            // The small one is there again before this one isn't.
            place?.away = false
            withFrameNanos {}
            onDismiss()
        }
    }
    BackHandler { close() }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(320, easing = Comes)) }
    DisposableEffect(place) {
        place?.away = true
        onDispose { place?.away = false }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPlaced { here = it }
            .drawBehind { drawRect(Color.Black, alpha = grown.value * (1f - 0.6f * away())) }
            .clickable(interactionSource = null, indication = null) {},
    ) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize().graphicsLayer {
                val by = grown.value
                // Until it's all there, it's drawn on its way; from nowhere, it only comes nearer.
                alpha = if (by >= 1f) 1f else if (start() != null) 0f else by
                scaleX = shrunk() * (0.9f + 0.1f * by)
                scaleY = scaleX
                translationX = pulled.x
                translationY = pulled.y
            },
            pageSpacing = 16.dp,
        ) { n ->
            val look = remember { Look() }
            SideEffect { looks[n] = look }
            OnePicture(shown.paths[n], look, onTap = { bars = !bars }, onPull = { pulled = Offset(pulled.x + it.x, (pulled.y + it.y).coerceAtLeast(0f)) }) {
                if (pulled.y > enough) {
                    close()
                } else {
                    val from = pulled
                    scope.launch { animate(1f, 0f, animationSpec = tween(180)) { value, _ -> pulled = from * value } }
                }
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                val by = grown.value
                if (by >= 1f) return@drawBehind
                val image = image() ?: return@drawBehind
                val start = start() ?: return@drawBehind
                val look = looks[pager.currentPage]
                val fits = minOf(size.width / image.width, size.height / image.height) * (look?.scale ?: 1f) * shrunk()
                val whole = Size(image.width * fits, image.height * fits)
                val end = Rect(center + (look?.pan ?: Offset.Zero) * shrunk() + pulled - whole.center, whole)
                val room = lerp(start.room, end, by)
                val seen = lerp(start.seen, end, by)
                val round = Path().apply { addRoundRect(RoundRect(room, CornerRadius(start.corner.toPx() * (1f - by)))) }
                val fills = maxOf(room.width / image.width, room.height / image.height)
                clipRect(seen.left, seen.top, seen.right, seen.bottom) {
                    clipPath(round) {
                        withTransform({
                            translate(room.center.x - image.width * fills / 2, if (image.height > image.width) room.top else room.center.y - image.height * fills / 2)
                            scale(fills, fills, Offset.Zero)
                        }) { drawImage(image, dstSize = IntSize(image.width, image.height), filterQuality = FilterQuality.Medium) }
                    }
                }
            },
        )
        val over by animateFloatAsState(if (bars && pulled == Offset.Zero && !leaves) 1f else 0f, tween(150))
        val there by remember { derivedStateOf { over > 0f } }
        if (!there) return@Box
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = over * grown.value }.windowInsetsPadding(WindowInsets.statusBars).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundButton(Mark.Back, stringResource(R.string.chat_back), Color.White, background = OVER, onClick = ::close)
            if (shown.paths.size > 1) BasicText(stringResource(R.string.chat_one_of, pager.currentPage + 1, shown.paths.size), Modifier.clip(RoundedCornerShape(18.dp)).background(OVER).padding(horizontal = 14.dp, vertical = 8.dp), style = OnPicture)
        }
        FlowRow(Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = over * grown.value }.windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Over(ChatIcons.Share, stringResource(R.string.chat_share)) { handOver(context, store.file(path), share = true) }
            // What's in the phone's own storage is in its gallery already.
            if (!path.startsWith("/sdcard/")) {
                Over(ChatIcons.Save, stringResource(R.string.chat_picture_save)) {
                    scope.launch { toast(context, if (withContext(Dispatchers.IO) { keep(context, store, path) }) R.string.chat_picture_saved else R.string.chat_picture_not_saved) }
                }
            }
        }
    }
}

/** Material's emphasized ways: quick at first when it comes, and even when it goes. */
private val Comes = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val Goes = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Dark enough for white words over a white picture. */
private val OVER = Color.Black.copy(alpha = 0.6f)

private val OnPicture @Composable get() = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Color.White)

@Composable
private fun Over(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
) = Row(
    Modifier.clip(RoundedCornerShape(24.dp)).background(OVER).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Image(icon, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Color.White))
    BasicText(text, style = OnPicture)
}

/** Into an album of its own, where the launcher doesn't look for what Claude made. */
@WorkerThread
internal fun keep(
    context: Context,
    store: ChatStore,
    path: String,
): Boolean =
    runCatching {
        val file = store.file(path)!!
        val about =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, shownName(path))
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(path) ?: "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Claude")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val to = context.contentResolver
        val uri = to.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, about)!!
        runCatching { to.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } } }.onFailure { to.delete(uri, null, null) }.getOrThrow()
        to.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }.isSuccess

private const val MAX_ZOOM = 8f
private const val TAP_ZOOM = 2.5f

/** A finger moves it when it's bigger than the screen, and else turns to the next one, or pulls it down. */
@Composable
private fun OnePicture(
    path: String,
    look: Look,
    onTap: () -> Unit,
    onPull: (Offset) -> Unit,
    onLet: () -> Unit,
) {
    val store = LocalStore.current
    var read by remember { mutableStateOf(false) }
    // The small one is there until then.
    val image by produceState(seenPictures[path], path) {
        withContext(Dispatchers.IO) { store.file(path)?.let { pictureOf(it, 1400, 90L * 1024 * 1024) } }?.let { value = it }
        read = true
    }
    val bitmap = image
    SideEffect { look.image = bitmap }
    if (bitmap == null) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { if (read) BasicText(stringResource(R.string.chat_picture_unseen), style = OnPicture.copy(textAlign = TextAlign.Center)) }
        return
    }
    var box by remember { mutableStateOf(Size.Zero) }
    val scope = rememberCoroutineScope()
    val picture = Size(bitmap.width.toFloat(), bitmap.height.toFloat())
    // One drawn narrower than the screen, as a long page is, is as wide as it at a tap.
    fun wide() = if (box == Size.Zero) 1f else box.width / (picture.width * minOf(box.width / picture.width, box.height / picture.height))

    fun zoom(
        to: Float,
        at: Offset,
    ) {
        val next = to.coerceIn(1f, maxOf(MAX_ZOOM, wide() * 3))
        look.pan = keepInView(zoomAround(look.pan, at - box.center, look.scale, next), next, picture, box)
        look.scale = next
    }
    Image(
        bitmap,
        shownName(path),
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { box = it.toSize() }
            .semantics {
                onClick {
                    onTap()
                    true
                }
            }
            // Before the graphicsLayer, so the fingers are where they are on screen, not on the zoomed picture.
            .pointerInput(picture) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { at -> scope.launch { animate(look.scale, if (look.scale > 1f) 1f else maxOf(TAP_ZOOM, wide()), animationSpec = tween(220)) { value, _ -> zoom(value, at) } } },
                )
            }.pointerInput(picture) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    var moves = false
                    var pulls = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val move = event.calculatePan()
                        if (!moves && !pulls) {
                            // The next one is coming already.
                            if (event.changes.any { it.isConsumed && it.positionChangedIgnoreConsumed() }) break
                            moved += move
                            if (event.changes.count { it.pressed } > 1) {
                                moves = true
                            } else if (moved.getDistance() > viewConfiguration.touchSlop) {
                                val sideways = abs(moved.x) > abs(moved.y)
                                when {
                                    look.scale <= 1f && !sideways && moved.y > 0 -> pulls = true
                                    look.scale <= 1f -> break
                                    // At its side it's on to the next one.
                                    sideways && keepInView(look.pan + Offset(moved.x, 0f), look.scale, picture, box).x == look.pan.x -> break
                                    else -> moves = true
                                }
                            }
                        }
                        if (moves) {
                            val by = event.calculateZoom()
                            if (by != 1f) zoom(look.scale * by, event.calculateCentroid())
                            look.pan = keepInView(look.pan + move, look.scale, picture, box)
                        }
                        if (pulls) onPull(move)
                        if (moves || pulls) event.changes.forEach { if (it.positionChanged()) it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                    if (pulls) onLet()
                }
            }.graphicsLayer {
                scaleX = look.scale
                scaleY = look.scale
                translationX = look.pan.x
                translationY = look.pan.y
            },
        contentScale = ContentScale.Fit,
    )
}
