package dev.omalauncher.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.omalauncher.R
import dev.omalauncher.chat.ChatDevice
import dev.omalauncher.chat.ChatListView
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.theme.Palette

/** Fork: a project of the list by projects (ChatListView), as Orca's history heads a group: what it is, how many, a new one there. */
@Composable
internal fun ProjectHeader(
    name: String,
    device: ChatDevice?,
    count: Int,
    folded: Boolean,
    first: Boolean,
    last: Boolean,
    onFold: () -> Unit,
    onMenu: () -> Unit,
    onNew: () -> Unit,
    onMove: (Int) -> Unit,
) {
    val said = stringResource(R.string.chat_project_count, name, count) + device?.let { ", " + stringResource(R.string.chat_on_device, it.name) }.orEmpty()
    val state = stringResource(if (folded) R.string.chat_unfold else R.string.chat_fold)
    val up = stringResource(R.string.chat_move_up)
    val down = stringResource(R.string.chat_move_down)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(onClickLabel = state, onLongClickLabel = stringResource(R.string.chat_more), onLongClick = onMenu, onClick = onFold)
                .semantics {
                    heading()
                    contentDescription = said
                    // Moved without a long press or a drag, as TalkBack offers.
                    customActions = listOfNotNull(CustomAccessibilityAction(up) { onMove(-1).let { true } }.takeIf { !first }, CustomAccessibilityAction(down) { onMove(1).let { true } }.takeIf { !last })
                }.heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.weight(1f, fill = false).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (device != null) DeviceMark(device)
                BasicText(name, Modifier.weight(1f, fill = false), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(count.toString(), style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint), maxLines = 1)
            }
            Box(Modifier.clearAndSetSemantics {}) { Glyph(if (folded) Mark.Right else Mark.Down, Faint, 14) }
        }
        val begin = stringResource(R.string.chat_project_new, name)
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onNew).semantics { contentDescription = begin }, contentAlignment = Alignment.Center) { Glyph(Mark.Plus, Faint, 16) }
    }
}

/** Under a project: the rest of its chats, or fewer again. */
@Composable
internal fun MoreOf(
    more: Int,
    onClick: () -> Unit,
) = BasicText(
    if (more > 0) stringResource(R.string.chat_project_more, more) else stringResource(R.string.chat_project_less),
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 12.dp),
    style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Palette.accent),
)

/** How the list is laid out: all of it holds for all chats, so it's reached from the list alone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ViewSheet(
    view: ChatListView,
    /** Those who have chats; of one alone there's nothing to pick. */
    whos: List<ChatWho>,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_view), onDismiss) {
    SheetHeading(stringResource(R.string.chat_view_order))
    Choice(stringResource(R.string.chat_by_time), stringResource(R.string.chat_by_time_about), !view.byProjects, one = true) { view.byProjects(false) }
    Choice(stringResource(R.string.chat_by_projects), stringResource(R.string.chat_by_projects_about), view.byProjects, one = true) { view.byProjects(true) }
    Switch(stringResource(R.string.chat_unread_only), view.unreadOnly) { view.unreadOnly(it) }
    if (whos.size > 1) {
        SheetHeading(stringResource(R.string.chat_view_who))
        FlowRow(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.chat_all), view.who == null) { view.who(null) }
            for (who in whos) Chip(who.title, view.who == who) { view.who(who) }
        }
    }
}

/** What's done with one project; with all of them, the order sheet. */
@Composable
internal fun ProjectSheet(
    name: String,
    at: Int,
    of: Int,
    allFolded: Boolean,
    onMove: (Int) -> Unit,
    onTop: () -> Unit,
    onOrder: () -> Unit,
    onFoldAll: () -> Unit,
    onRename: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(name, onDismiss) {
    Action(stringResource(R.string.chat_rename), icon = ChatIcons.Edit, onClick = onRename)
    if (at > 0) Action(stringResource(R.string.chat_move_up), icon = ChatIcons.Up) { onMove(-1) }
    if (at < of - 1) Action(stringResource(R.string.chat_move_down), icon = ChatIcons.Down) { onMove(1) }
    if (at > 1) Action(stringResource(R.string.chat_move_top), icon = ChatIcons.Top, onClick = onTop)
    if (of > 1) Action(stringResource(R.string.chat_project_order) + "…", icon = ChatIcons.Handle, onClick = onOrder)
    Action(stringResource(if (allFolded) R.string.chat_unfold_all else R.string.chat_fold_all), icon = if (allFolded) ChatIcons.UnfoldAll else ChatIcons.FoldAll, onClick = onFoldAll)
}

/**
 * All the projects, to put in order: dragged by the handle, or moved with the arrows beside it, as dragging can't be
 * all there is (WCAG 2.2, 2.5.7). Each move is kept at once.
 */
@Composable
internal fun OrderSheet(
    projects: List<String>,
    nameOf: (String) -> String,
    deviceOf: (String) -> ChatDevice?,
    byHand: Boolean,
    allFolded: Boolean,
    onKeep: (List<String>) -> Unit,
    onByActivity: () -> Unit,
    /** Null where they aren't folded. */
    onFoldAll: (() -> Unit)?,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_project_order), onDismiss) {
    Meaning(stringResource(R.string.chat_project_order_about))
    val list = remember(projects) { mutableStateListOf(*projects.toTypedArray()) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var by by remember { mutableFloatStateOf(0f) }
    val row = with(LocalDensity.current) { ROW.dp.toPx() }

    fun move(
        project: String,
        to: Int,
    ) {
        val at = list.indexOf(project)
        if (at < 0 || to !in list.indices || to == at) return
        list.add(to, list.removeAt(at))
    }
    for ((i, project) in list.withIndex()) {
        key(project) {
            val name = nameOf(project)
            val held = dragged == project
            Row(
                Modifier
                    .zIndex(if (held) 1f else 0f)
                    .graphicsLayer { translationY = if (held) by else 0f }
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (held) Palette.accent.copy(alpha = 0.22f) else Palette.background.copy(alpha = 0f))
                    .heightIn(min = ROW.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val drag = stringResource(R.string.chat_drag, name)
                Box(
                    Modifier
                        .size(48.dp)
                        .pointerInput(project) {
                            detectDragGestures(
                                onDragStart = {
                                    dragged = project
                                    by = 0f
                                },
                                onDragEnd = {
                                    dragged = null
                                    by = 0f
                                    onKeep(list.toList())
                                },
                                onDragCancel = {
                                    dragged = null
                                    by = 0f
                                },
                            ) { change, amount ->
                                change.consume()
                                by += amount.y
                                val at = list.indexOf(project)
                                if (by > row / 2 && at < list.size - 1) {
                                    move(project, at + 1)
                                    by -= row
                                } else if (by < -row / 2 && at > 0) {
                                    move(project, at - 1)
                                    by += row
                                }
                            }
                        }.semantics { contentDescription = drag },
                    contentAlignment = Alignment.Center,
                ) { Image(ChatIcons.Handle, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(Faint)) }
                deviceOf(project)?.let { Box(Modifier.padding(end = 8.dp)) { DeviceMark(it) } }
                BasicText(name, Modifier.weight(1f), style = Sans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // As M3 has one that does nothing now: faint, not gone, so the rows don't move.
                RoundButton(Mark.Up, stringResource(R.string.chat_move_up) + " · " + name, if (i > 0) Faint else Palette.foreground.copy(alpha = 0.3f), enabled = i > 0) {
                    move(project, i - 1)
                    onKeep(list.toList())
                }
                RoundButton(Mark.Down, stringResource(R.string.chat_move_down) + " · " + name, if (i < list.size - 1) Faint else Palette.foreground.copy(alpha = 0.3f), enabled = i < list.size - 1) {
                    move(project, i + 1)
                    onKeep(list.toList())
                }
            }
        }
    }
    if (byHand) Action(stringResource(R.string.chat_order_by_activity), icon = ChatIcons.Clock, onClick = onByActivity)
    if (onFoldAll != null) Action(stringResource(if (allFolded) R.string.chat_unfold_all else R.string.chat_fold_all), icon = if (allFolded) ChatIcons.UnfoldAll else ChatIcons.FoldAll, onClick = onFoldAll)
}

/** A folder's name in the list, kept here alone: the folder itself stays as it is. */
@Composable
internal fun RenameFolder(
    view: ChatListView,
    folder: String,
    /** By its path, as it's called without one. */
    pathName: String,
    onDismiss: () -> Unit,
) = Sheet(stringResource(R.string.chat_folder_rename), onDismiss) {
    val name = rememberTextFieldState(view.names[folder] ?: pathName)
    Field(name, pathName, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Container).padding(16.dp), lines = 1)
    Meaning(stringResource(R.string.chat_folder_name_about, pathName))
    Pills(Modifier.padding(top = 6.dp)) {
        Pill(stringResource(R.string.chat_cancel), onClick = onDismiss)
        Pill(stringResource(R.string.chat_save), filled = true) {
            val words = name.text.toString().trim()
            view.rename(folder, if (words == pathName) "" else words)
            onDismiss()
        }
    }
}

private const val ROW = 56
