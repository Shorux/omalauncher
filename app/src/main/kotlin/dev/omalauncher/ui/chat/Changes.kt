package dev.omalauncher.ui.chat

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import dev.omalauncher.chat.ChatUndone
import dev.omalauncher.chat.ChatBack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatGit
import dev.omalauncher.chat.ChatItem
import dev.omalauncher.chat.ChatSession
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.chat.FileChange
import dev.omalauncher.ui.Palette

@Composable
private fun counts(
    added: Int,
    removed: Int,
) = buildAnnotatedString {
    if (added > 0) withStyle(SpanStyle(color = Palette.green)) { append("+$added") }
    if (added > 0 && removed > 0) append(" ")
    if (removed > 0) withStyle(SpanStyle(color = Palette.red)) { append("−$removed") }
}

/** Under an answer: the files that changed on the way to it. */
@Composable
internal fun Changed(
    changes: List<FileChange>,
    onClick: () -> Unit,
) {
    Row(
        Modifier.padding(top = 10.dp).clip(RoundedCornerShape(20.dp)).background(Container).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(pluralStringResource(R.plurals.chat_files_changed, changes.size, changes.size), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium))
        BasicText(counts(changes.sumOf { it.added }, changes.sumOf { it.removed }), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
    }
}

/** [git]: with what git says of the chat's folder. */
@Composable
internal fun Changes(
    store: ChatStore,
    session: ChatSession,
    changes: List<FileChange>,
    git: Boolean,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_changes), onDismiss) {
    var state by remember { mutableStateOf<ChatGit?>(null) }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(Unit) { if (git) store.git(session.cwd) { state = it } }
    state?.let { g ->
        SheetHeading("Git · ${g.branch}")
        BasicText(
            if (g.changed == 0 && g.ahead == 0) {
                stringResource(R.string.chat_git_clean)
            } else {
                listOfNotNull(
                    if (g.changed > 0) pluralStringResource(R.plurals.chat_git_changed, g.changed, g.changed) else null,
                    if (g.ahead > 0) pluralStringResource(R.plurals.chat_git_ahead, g.ahead, g.ahead) else null,
                ).joinToString("\n")
            },
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint),
        )
        if (g.changed > 0 && !session.busy) {
            val ask = stringResource(R.string.chat_git_commit_message)
            Pill(stringResource(R.string.chat_git_commit), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), filled = true) {
                onDismiss()
                session.sendWords(ask)
            }
        }
        if (changes.isNotEmpty()) SheetHeading(stringResource(R.string.chat_changes_here))
    }
    if (changes.isEmpty() && state == null) BasicText(stringResource(R.string.chat_changes_none), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(color = Faint))
    for (change in changes) {
        val shown = open[change.path] ?: (changes.size == 1)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open[change.path] = !shown }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(change.path.substringAfterLast('/'), style = Sans.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(folderName(change.path.substringBeforeLast('/')), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            }
            BasicText(counts(change.added, change.removed), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp))
            Glyph(if (shown) Mark.Up else Mark.Down, Faint, 14)
        }
        if (shown) Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (edit in change.edits) Change(edit) }
    }
}

/** A message of the user's, held. */
@Composable
internal fun MessageMenu(
    session: ChatSession,
    item: ChatItem.User,
    onFiles: () -> Unit,
    onPlan: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_your_message), onDismiss) {
    val context = LocalContext.current
    if (item.text.isNotEmpty()) {
        SelectionContainer(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) { BasicText(item.text, style = Sans.copy(color = Faint), maxLines = 8, overflow = TextOverflow.Ellipsis) }
        Action(stringResource(R.string.chat_copy), icon = ChatIcons.Copy) {
            copyText(context, item.text)
            onDismiss()
        }
        Action(stringResource(R.string.chat_plan_from), icon = ChatIcons.Clock, onClick = onPlan)
    }
    if (session.busy || item.uuid.isEmpty()) return@Sheet
    Action(stringResource(R.string.chat_edit_message), icon = ChatIcons.Edit) {
        onDismiss()
        session.edit(item)
    }
    Action(stringResource(R.string.chat_files_back_ask), icon = ChatIcons.Undo, onClick = onFiles)
}

/** What would go back, each with a say of its own; what may be another's only if the user says so. */
@Composable
internal fun FilesBack(
    session: ChatSession,
    item: ChatItem.User,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_files_back_title), onDismiss) {
    var back by remember { mutableStateOf<ChatBack?>(null) }
    var known by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(Unit) {
        session.filesSince(item) {
            back = it
            chosen = it?.usual.orEmpty()
            known = true
        }
    }
    val rows = back?.files.orEmpty().map { it.first }
    val edited = back?.edited.orEmpty()
    BasicText(
        stringResource(if (!known) R.string.chat_files_back_looking else if (rows.isEmpty() && edited.isEmpty()) R.string.chat_files_back_none else R.string.chat_files_back_about),
        Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp, color = Faint),
    )
    for (row in rows.take(MAX_ROWS)) UndoneRow(row, row.path in chosen) { chosen = if (row.path in chosen) chosen - row.path else chosen + row.path }
    if (rows.size > MAX_ROWS) BasicText(stringResource(R.string.chat_files_back_more, rows.size - MAX_ROWS), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = Sans.copy(fontSize = 14.sp, color = Faint))
    for (path in edited.take(MAX_ROWS)) UndoneRow(ChatUndone(path, ChatUndone.What.Changed), true, null)
    Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(R.string.chat_cancel), Modifier.weight(1f), onClick = onDismiss)
        val count = chosen.size + edited.size
        if (rows.isNotEmpty() || edited.isNotEmpty()) {
            Pill(stringResource(R.string.chat_files_back_do) + if (count > 0) " · $count" else "", Modifier.weight(1f), filled = true, enabled = count > 0) {
                onDismiss()
                back?.let { session.bringBack(item, it, chosen) { done, token -> session.noteFilesBack(done, token) } }
            }
        }
    }
}

private const val MAX_ROWS = 60

@Composable
private fun UndoneRow(
    row: ChatUndone,
    on: Boolean,
    onChange: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = onChange != null && !row.lost) { onChange?.invoke() }.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Check(on && !row.lost)
        Column(Modifier.weight(1f)) {
            val commits = row.what == ChatUndone.What.Commits
            BasicText(if (commits) stringResource(R.string.chat_back_commits, row.path.substringAfterLast('/')) else row.path.substringAfterLast('/'), style = Sans.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(folderName(if (commits) row.path else row.path.substringBeforeLast('/')), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            val but = if (row.lost) R.string.chat_back_lost else if (row.later) R.string.chat_back_later else if (row.shared) R.string.chat_back_shared else null
            if (but != null) BasicText(stringResource(but), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Palette.accent))
        }
        val will =
            when (row.what) {
                ChatUndone.What.Created -> R.string.chat_back_created
                ChatUndone.What.Deleted -> R.string.chat_back_deleted
                else -> null
            }
        if (will != null && !row.lost) BasicText(stringResource(will), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (row.what == ChatUndone.What.Created) Palette.red else Palette.green))
    }
}

@Composable
private fun Check(on: Boolean) {
    val mark = Palette.background
    Box(
        Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (on) Palette.accent else Palette.foreground.copy(alpha = 0.16f))
            .drawBehind {
                if (!on) return@drawBehind
                val s = size.width
                val bend = Offset(s * 0.43f, s * 0.69f)
                drawLine(mark, Offset(s * 0.26f, s * 0.52f), bend, s * 0.1f, StrokeCap.Round)
                drawLine(mark, bend, Offset(s * 0.75f, s * 0.33f), s * 0.1f, StrokeCap.Round)
            },
    )
}
