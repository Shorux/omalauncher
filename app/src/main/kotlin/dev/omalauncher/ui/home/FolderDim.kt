package dev.omalauncher.ui.home

import android.os.Build
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Fork: how solid the dock and the prompt bar are. They're layers over home, so an open folder's dimming, drawn on home,
 * doesn't reach them: they fade toward the dimmed home under them by as much as it dims. The drawer takes over as it opens.
 */
internal fun LauncherState.besideFolder(): Float = 1f - FOLDER_DIM * folderShown().coerceIn(0f, 1f) * (1f - drawer.value.coerceIn(0f, 1f))

/** Fork: while a folder or a tile's menu is open, a touch on the dock or the bar only closes it, as one on home does. */
internal fun Modifier.closesFolder(state: LauncherState): Modifier =
    pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val menu = state.hold != null
            if (!menu && state.folderShown() <= 0.01f || state.drawer.value > 0.01f) return@awaitEachGesture
            down.consume()
            if (menu) state.editing = null else state.closeFolder()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

/** Fork: home, the dock and the bar blur under an open folder, as they do under the drawer, so a light scrim is enough. */
internal fun GraphicsLayerScope.blurBy(radius: Dp) {
    val r = radius.toPx()
    renderEffect = if (r > 0.5f && Build.VERSION.SDK_INT >= 31) BlurEffect(r, r, TileMode.Decal) else null
}

/** How much of Palette.overlay an open folder lays over home; more where Android can't blur. */
internal val FOLDER_SCRIM = if (Build.VERSION.SDK_INT >= 31) 0.42f else 0.6f

/** Lighter than the drawer's 28: home should still be recognizable around the folder (the owner found 18 too much). */
internal val FOLDER_BLUR = 8.dp

/** Palette.overlay is 0.9 solid itself. */
private val FOLDER_DIM = FOLDER_SCRIM * 0.9f
