package dev.omalauncher.ui.chat

import dev.omalauncher.chat.ChatWho
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.ui.Palette

/** Those that haven't begun anew since they were asked for. */
internal fun limitsNow(
    store: ChatStore,
    session: ChatSession,
) = store.limitsOf(session.who).filter { it.resetsAt == 0L || it.resetsAt > System.currentTimeMillis() }

/** Fork: how much of the plan's nearest limit is used, and a way to all of them. */
@Composable
internal fun LimitsButton(
    store: ChatStore,
    session: ChatSession,
    onClick: () -> Unit,
) {
    val used = limitsNow(store, session).maxOfOrNull { it.percent.coerceIn(0, 100) }
    val about = stringResource(R.string.chat_limits) + if (used != null) ", $used%" else ""
    val track = Palette.foreground.copy(alpha = 0.22f)
    val color = fullness(used ?: 0)
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) {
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
) = Sheet(if (session.who == ChatWho.Claude) stringResource(R.string.chat_limits) else stringResource(R.string.chat_limits_of, session.who.title), onDismiss) {
    LaunchedEffect(session) { if (session.who != ChatWho.Claude && !session.running) store.ask(session.who) else session.measure() }
    val limits = limitsNow(store, session)
    for (limit in limits) {
        val reset = if (limit.resetsAt > 0) DateUtils.getRelativeTimeSpanString(limit.resetsAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() } else ""
        Meter(stringResource(limit.label), stringResource(R.string.chat_limit_value, limit.percent, reset), limit.percent)
    }
    if (limits.isEmpty()) Meaning(wordsOf(session.who, R.string.chat_limits_later))
}

/** How full this chat is, and what to do about it. The plan's limits are all chats' and have their own sheet. */
@Composable
internal fun ContextSheet(
    session: ChatSession,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_context), onDismiss) {
    // Only a running one tells what it's filled with, and that asks nothing of the model.
    LaunchedEffect(session, session.running) { if (session.running) session.measure() else session.warm() }
    val full = session.context100
    if (full < 0) {
        Meaning(wordsOf(session.who, R.string.chat_context_later))
    } else {
        Meter(stringResource(R.string.chat_limits_here), contextValue(session), full)
        Meaning(wordsOf(session.who, R.string.chat_context_is) + " " + wordsOf(session.who, if (full >= FULL) R.string.chat_context_full else if (full >= FILLING) R.string.chat_context_filling else R.string.chat_context_free))
    }
    if (session.id == null) return@Sheet
    val compact = {
        onDismiss()
        session.compact()
    }
    when {
        session.busy || session.busyElsewhere -> Meaning(wordsOf(session.who, R.string.chat_compact_busy))
        // When it's time for it, it's the thing to do here.
        full >= FILLING -> Pill(stringResource(R.string.chat_compact), Modifier.fillMaxWidth().padding(top = 6.dp), filled = true, onClick = compact)
        else -> Action(stringResource(R.string.chat_compact), icon = ChatIcons.Compress, onClick = compact)
    }
    Filled(session.fill, onDismiss)
}

private const val FILLING = 60
private const val FULL = 85

private const val LONG = 150_000

/** Claude's server forgets a chat in an hour: the next words have it all read anew, at some twenty times the usual price. */
private const val COLD_MS = 3600_000L

/**
 * Written in a long chat after a pause it may well be another thing, and that's much cheaper in a new one. Once closed
 * it isn't told there again. What answers a message is of this chat.
 */
@Composable
internal fun Another(
    store: ChatStore,
    session: ChatSession,
    empty: Boolean,
) {
    val id = session.id
    val fits =
        !empty && id != null && id !in store.stayed && session.contextTokens >= LONG && session.quote == null && session.copying.isEmpty() && session.editing == null &&
            session.plan == null && session.held.isEmpty() && !session.busy && !session.busyElsewhere && !session.loading && !session.draft.text.startsWith("/")
    val cold = remember(session, session.items.size, fits) { fits && session.items.lastSaid().let { it > 0 && System.currentTimeMillis() - it > COLD_MS } }
    AnimatedVisibility(fits && cold, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(R.string.chat_another), Modifier.weight(1f).padding(vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
            Words(stringResource(R.string.chat_another_go)) { store.writeAnew(session) }
            RoundButton(Mark.Close, stringResource(R.string.chat_another_close), Faint, glyph = 14) { store.stay(session) }
        }
    }
}

private fun List<ChatItem>.lastSaid() =
    asReversed().firstNotNullOfOrNull { item ->
        when (item) {
            is ChatItem.User -> item.at
            is ChatItem.Reply -> item.at
            is ChatItem.Woke -> item.at
            else -> 0L
        }.takeIf { it > 0 }
    } ?: 0L

/** Said over the field only when it's time to do something about it. */
@Composable
internal fun NearlyFull(
    session: ChatSession,
    onContext: () -> Unit,
) {
    if (session.context100 < FULL || session.id == null || session.busy || session.busyElsewhere || session.loading || session.editing != null) return
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onContext).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spot(Tone.waiting)
        BasicText(stringResource(R.string.chat_context_nearly, session.context100), Modifier.weight(1f, fill = false), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
        BasicText(stringResource(R.string.chat_context_what), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))
    }
}
