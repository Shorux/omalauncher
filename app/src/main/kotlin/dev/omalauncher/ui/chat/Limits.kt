package dev.omalauncher.ui.chat

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.ui.Palette

/** Those that haven't begun anew since they were asked for. */
private fun current(store: ChatStore) = store.limits.filter { it.resetsAt == 0L || it.resetsAt > System.currentTimeMillis() }

/** Fork: how much of the plan's nearest limit is used, and a way to all of them. */
@Composable
internal fun LimitsButton(
    store: ChatStore,
    onClick: () -> Unit,
) {
    val used = current(store).maxOfOrNull { it.percent.coerceIn(0, 100) }
    val about = stringResource(R.string.chat_limits) + if (used != null) ", $used%" else ""
    val track = Palette.foreground.copy(alpha = 0.22f)
    val color = if ((used ?: 0) >= 85) Palette.red else Palette.accent
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(30.dp).drawBehind {
                val w = 2.5.dp.toPx()
                val at = Offset(w / 2, w / 2)
                val arc = Size(size.width - w, size.height - w)
                drawArc(track, 0f, 360f, false, at, arc, style = Stroke(w))
                if (used != null && used > 0) drawArc(color, -90f, 3.6f * used, false, at, arc, style = Stroke(w, cap = StrokeCap.Round))
            },
            contentAlignment = Alignment.Center,
        ) {
            // As big as the ring lets it be, whatever the text's size: in words it's in the sheet.
            val size = with(LocalDensity.current) { 11.dp.toSp() }
            BasicText(used?.toString() ?: "%", Modifier.clearAndSetSemantics {}, style = Sans.copy(fontSize = size, lineHeight = size, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
internal fun Limits(
    store: ChatStore,
    session: ChatSession,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_limits), onDismiss) {
    LaunchedEffect(session) { session.measure() }
    val limits = current(store)
    for (limit in limits) {
        val reset = if (limit.resetsAt > 0) DateUtils.getRelativeTimeSpanString(limit.resetsAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() } else ""
        Meter(stringResource(limit.label), stringResource(R.string.chat_limit_value, limit.percent, reset), limit.percent)
    }
    if (session.context100 >= 0) {
        SheetHeading(stringResource(R.string.chat_limits_here))
        Meter(stringResource(R.string.chat_context), stringResource(R.string.chat_context_value, session.contextTokens / 1000, session.context100), session.context100)
    }
    if (limits.isEmpty() || session.context100 < 0) BasicText(stringResource(if (limits.isEmpty()) R.string.chat_context_later else R.string.chat_context_only_later), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
    if (session.id != null && !session.busy) {
        Action(stringResource(R.string.chat_compact), icon = ChatIcons.Compress) {
            onDismiss()
            session.compact()
        }
    }
}
