package dev.omalauncher.ui.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Fork: how solid the dock and the prompt bar are. They're layers over home, so an open folder's dimming, drawn on home,
 * doesn't reach them: they fade toward the dimmed home under them by as much as it dims. The drawer takes over as it opens.
 */
internal fun LauncherState.besideFolder(): Float = 1f - FOLDER_DIM * folderShown().coerceIn(0f, 1f) * (1f - drawer.value.coerceIn(0f, 1f))

/** Fork: while a folder is open, a touch on what's dimmed beside it only closes the folder, as one on home does. */
internal fun Modifier.closesFolder(state: LauncherState): Modifier =
    pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (state.folderShown() <= 0.01f || state.drawer.value > 0.01f) return@awaitEachGesture
            down.consume()
            state.closeFolder()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

/** FolderPanel's 0.6 of Palette.overlay, itself 0.9 solid. */
private const val FOLDER_DIM = 0.54f
