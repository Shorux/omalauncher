package dev.omalauncher.ui.chat

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Fork: keeps what's read where it is. The list is laid from the bottom and holds on to that: by itself it would push up
 * what's being read each time the answer grows a line, and a card's heading from under the finger that opens it. And a row
 * that comes under the last one would stay below the screen.
 */
internal class Reading(
    val list: LazyListState,
) {
    /** The user is at the newest words and goes on with them. */
    var follows = true

    /** Where the list is. */
    var window: LayoutCoordinates? = null

    private var newest: Any? = null
    private var tapped: Any? = null
    private var taps = 0

    private fun atEnd() = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < NEAR_PX

    /** The row [key] is about to open or close: its top stays. */
    fun tap(key: Any) {
        tapped = key
        taps++
    }

    fun opens(key: Any) = tapped == key

    /** [by] rows come under the row [key], or go. */
    fun unfold(
        key: Any,
        by: Int,
    ) {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        // At the very bottom there'd be nothing of them to see.
        val from = if (by > 0) maxOf(row.offset, list.layoutInfo.seen / 8) else row.offset
        list.requestScrollToItem((row.index + by).coerceAtLeast(0), -from)
    }

    /** Once it's open, with the pictures in it. */
    suspend fun look() {
        val tap = taps
        repeat(3) { withFrameNanos {} }
        follows = atEnd()
        repeat(OPENS_FRAMES) { withFrameNanos {} }
        if (tap == taps) tapped = null
    }

    /** What opened below the screen comes up, as far as it takes to see what it is. */
    suspend fun show(opened: LayoutCoordinates) {
        val box = window?.takeIf { it.isAttached } ?: return
        if (!opened.isAttached) return
        val seen = box.positionInWindow().y + box.size.height - list.layoutInfo.beforeContentPadding - opened.positionInWindow().y
        val wanted = minOf(opened.size.height.toFloat(), list.layoutInfo.seen * 0.4f)
        if (seen < wanted) list.animateScrollBy(seen - wanted)
    }

    /** After the rows are known and before they're laid. */
    fun rows(first: Any?) {
        if (newest == first) return
        newest = first
        if (follows && !list.isScrollInProgress) list.requestScrollToItem(0)
    }

    suspend fun watch() =
        snapshotFlow { Triple(list.isScrollInProgress, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) }.collect { (moves) ->
            if (moves || moved) follows = atEnd()
            moved = moves
        }

    private var moved = false

    private companion object {
        const val NEAR_PX = 40
        const val OPENS_FRAMES = 30
    }
}

/** As high as what isn't under the heading and the field. */
internal val LazyListLayoutInfo.seen get() = (viewportSize.height - beforeContentPadding - afterContentPadding).coerceAtLeast(0)

internal val LocalReading = staticCompositionLocalOf<Reading?> { null }

/** The row's, for what opens in it. */
internal val LocalRow = staticCompositionLocalOf<Any> { "" }

/** What a tap opened in a row. */
@Composable
internal fun Opened(content: @Composable () -> Unit) {
    val reading = LocalReading.current
    val row = LocalRow.current
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(Unit) {
        // Or it was open already, and is only come to again.
        if (reading?.opens(row) != true) return@LaunchedEffect
        repeat(4) { withFrameNanos {} }
        place[0]?.let { reading.show(it) }
    }
    Box(Modifier.onGloballyPositioned { place[0] = it }) { content() }
}

/** To be called by what's about to make its row higher or lower by a tap. */
@Composable
internal fun rememberTap(): () -> Unit {
    val reading = LocalReading.current
    val row = LocalRow.current
    val scope = rememberCoroutineScope()
    return {
        reading?.tap(row)
        if (reading != null) scope.launch { reading.look() }
    }
}

@Composable
internal fun rememberReading(
    list: LazyListState,
    /** The key of the lowest row. */
    first: Any?,
): Reading {
    val reading = remember(list) { Reading(list) }
    SideEffect { reading.rows(first) }
    LaunchedEffect(reading) { reading.watch() }
    return reading
}

/** The height a row is shown with, which is the one it had until the list is told to move by as much as it changes. */
private class Held {
    var shown = -1
    var real = 0

    /** What it'll be shown with next; -1 is as high as it is. */
    var next = -1
    var waits = false
    val again = mutableIntStateOf(0)
}

/** The row [key] of the list; the [newest] is the one that's being written. */
@Composable
internal fun Steady(
    reading: Reading,
    key: Any,
    newest: Boolean,
    content: @Composable () -> Unit,
) {
    val held = remember { Held() }
    val scope = rememberCoroutineScope()
    // Not at its sides: pulled to be answered, it goes as far as the screen does.
    Box(Modifier.drawWithContent { clipRect(-size.width, -AROUND.toPx(), size.width * 2, size.height + AROUND.toPx()) { this@drawWithContent.drawContent() } }.steady(held, reading, key, newest, scope)) { content() }
}

private fun Modifier.steady(
    held: Held,
    reading: Reading,
    key: Any,
    newest: Boolean,
    scope: CoroutineScope,
) = layout { measurable, limits ->
    held.again.intValue
    val drawn = measurable.measure(limits)
    held.real = drawn.height
    if (held.next >= 0) held.shown = held.next
    held.next = -1
    val keeps = held.shown >= 0 && held.shown != drawn.height && (reading.opens(key) || newest && !reading.follows)
    if (!held.waits && !keeps) held.shown = drawn.height
    if (!held.waits && keeps) {
        held.waits = true
        scope.launch {
            // Moving it now would stop the finger.
            snapshotFlow { reading.list.isScrollInProgress }.first { !it }
            val row = reading.list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
            // Back at the end, the newest words are what's wanted.
            if (row != null && (reading.opens(key) || !reading.follows)) reading.list.requestScrollToItem(row.index, held.real - held.shown - row.offset)
            held.next = held.real
            held.waits = false
            held.again.intValue++
        }
    }
    layout(drawn.width, held.shown) { drawn.place(0, 0) }
}
