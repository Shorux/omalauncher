package dev.omalauncher.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.omalauncher.BuildConfig
import dev.omalauncher.LauncherUpdates
import dev.omalauncher.R
import dev.omalauncher.UpdateStep
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.Mono
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.TextSize

/** Fork: the launcher's version, and the newer one from GitHub, installed without leaving the settings. */
@Composable
internal fun LauncherUpdateRow(updates: LauncherUpdates) {
    LifecycleResumeEffect(updates) {
        updates.resumed()
        onPauseOrDispose {}
    }
    val current = BuildConfig.VERSION_NAME
    val newer = updates.version.orEmpty()
    val step = updates.step
    val text =
        when (step) {
            UpdateStep.Permission -> stringResource(R.string.fork_update_permission)
            is UpdateStep.Downloading -> stringResource(R.string.fork_update_downloading, newer, (step.progress * 100).toInt())
            UpdateStep.Waiting -> stringResource(if (updates.waitsForFree) R.string.fork_update_waiting_free else R.string.fork_update_waiting, newer)
            UpdateStep.Installing -> stringResource(R.string.fork_update_installing, newer)
            is UpdateStep.Confirm -> stringResource(R.string.fork_update_confirm, newer)
            is UpdateStep.Failed -> stringResource(R.string.fork_update_failed, step.why)
            null ->
                when {
                    updates.available -> "$current → $newer"
                    updates.checking -> stringResource(R.string.settings_checking)
                    updates.unreachable -> stringResource(R.string.fork_update_unreachable, current)
                    updates.checked -> stringResource(R.string.fork_update_latest, current)
                    else -> current
                }
        }
    val color =
        when {
            step is UpdateStep.Failed -> Palette.red
            step == null && updates.available -> Palette.accent
            else -> Palette.muted
        }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(text, style = Mono.copy(color = color, fontSize = TextSize.Small), maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (step is UpdateStep.Downloading) {
                val shown by animateFloatAsState(step.progress.coerceIn(0f, 1f), label = "download")
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Palette.accent.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth(shown).height(4.dp).clip(CircleShape).background(Palette.accent))
                }
            }
        }
        when (step) {
            UpdateStep.Permission -> Pill(stringResource(R.string.fork_update_allow), onClick = updates::askPermission)
            is UpdateStep.Downloading -> Pill(stringResource(R.string.fork_update_cancel), filled = false, onClick = updates::cancel)
            UpdateStep.Waiting -> Pill(stringResource(R.string.fork_update_now), filled = false, onClick = updates::now)
            UpdateStep.Installing -> {}
            is UpdateStep.Confirm -> Pill(stringResource(R.string.fork_update_open), onClick = updates::confirm)
            is UpdateStep.Failed -> Pill(stringResource(R.string.settings_retry), onClick = { updates.update() })
            null -> if (updates.available) Pill(stringResource(R.string.settings_update), onClick = { updates.update() })
        }
    }
    // Fork: whether it updates itself when the phone is free (LauncherUpdates.auto).
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(stringResource(if (updates.auto) R.string.fork_update_auto_on else R.string.fork_update_auto_off), Modifier.weight(1f), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        BracketAction(stringResource(if (updates.auto) R.string.linux_gpu_turn_off else R.string.linux_gpu_turn_on), if (updates.auto) Palette.muted else Palette.accent) { updates.auto(!updates.auto) }
    }
}

@Composable
private fun Pill(
    label: String,
    filled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .padding(start = 12.dp)
            .clip(CircleShape)
            .background(if (filled) Palette.accent else Palette.accent.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = Mono.copy(color = if (filled) Palette.background else Palette.accent, fontSize = TextSize.Body), maxLines = 1)
    }
}
