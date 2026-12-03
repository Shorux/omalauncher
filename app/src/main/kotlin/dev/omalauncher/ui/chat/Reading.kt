package dev.omalauncher.ui.chat

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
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

    private var newest: Any? = null
    private var tapped: Any? = null
    private var tappedAt = 0L

    private fun atEnd() = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < NEAR_PX

    /** The row [key] is about to open or close: its top stays. */
    fun tap(key: Any) {
        println("DBG tap $key")
        tapped = key
        tappedAt = SystemClock.uptimeMillis()
    }

    fun opens(key: Any) = tapped == key && SystemClock.uptimeMillis() - tappedAt < OPENS_MS

    /** [by] rows come under the row [key], or go. */
    fun unfold(
        key: Any,
        by: Int,
    ) {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        list.requestScrollToItem((row.index + by).coerceAtLeast(0), -row.offset)
    }

    suspend fun look() {
        repeat(3) { withFrameNanos {} }
        follows = atEnd()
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
        const val OPENS_MS = 600
    }
}

internal val LocalReading = staticCompositionLocalOf<Reading?> { null }

/** The row's, for what opens in it. */
internal val LocalRow = staticCompositionLocalOf<Any> { "" }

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
    Box(Modifier.clipToBounds().steady(held, reading, key, newest, scope)) { content() }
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
    if (held.shown >= 0 && held.shown != drawn.height) println("DBG measure $key shown=${held.shown} next=${held.next} real=${drawn.height} waits=${held.waits} opens=${reading.opens(key)} newest=$newest follows=${reading.follows}")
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
            println("DBG $key real=${held.real} shown=${held.shown} row=${row?.index}/${row?.offset}/${row?.size} opens=${reading.opens(key)} follows=${reading.follows} first=${reading.list.firstVisibleItemIndex}/${reading.list.firstVisibleItemScrollOffset}")
            // Back at the end, the newest words are what's wanted.
            if (row != null && (reading.opens(key) || !reading.follows)) reading.list.requestScrollToItem(row.index, held.real - held.shown - row.offset)
            held.next = held.real
            held.waits = false
            held.again.intValue++
        }
    }
    layout(drawn.width, held.shown) { drawn.place(0, 0) }
}
