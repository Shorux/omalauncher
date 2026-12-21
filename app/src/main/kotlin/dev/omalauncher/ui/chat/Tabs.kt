package dev.omalauncher.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.omalauncher.R
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.theme.Palette
import kotlinx.coroutines.delay

/**
 * Fork: the chat's main screens and the bar between them, after the Claude app: icons alone, the open one filled, in a
 * pill. Material 3 wants a word under each; the owner chose the app's look (FORK.md), so each says its name to TalkBack and
 * when held.
 */
internal enum class Tab(
    val title: Int,
) {
    Chats(R.string.chat_title),
    Projects(R.string.chat_tab_projects),
    Tasks(R.string.chat_tasks_title),
    Created(R.string.chat_tab_created),
    ;

    val icon: ImageVector
        get() =
            when (this) {
                Chats -> ChatIcons.TabChats
                Projects -> ChatIcons.TabProjects
                Tasks -> ChatIcons.TabTasks
                Created -> ChatIcons.TabCreated
            }

    val iconOn: ImageVector
        get() =
            when (this) {
                Chats -> ChatIcons.TabChatsOn
                Projects -> ChatIcons.TabProjectsOn
                Tasks -> ChatIcons.TabTasksOn
                Created -> ChatIcons.TabCreatedOn
            }
}

/** As much of a main screen's bottom as the bar takes, over the phone's own. */
internal val TAB_BAR = 64.dp

/** What the main screens lie on, a step from the page behind their titles. */
internal val Panel: Color
    @Composable get() = Palette.foreground.copy(alpha = 0.045f).compositeOver(Palette.background)

/**
 * How one main screen goes to another, as in Claude Duet: the pages go sideways together, the way the pill does, and over
 * them only the title changes.
 */
private class Slide(
    val scope: AnimatedVisibilityScope,
    /** 1 to the right, -1 to the left. */
    val way: () -> Int,
) {
    fun page(modifier: Modifier) = with(scope) { modifier.animateEnterExit(slideInHorizontally(GOES) { way() * it }, slideOutHorizontally(GOES) { -way() * it }) }

    fun title(modifier: Modifier) = with(scope) { modifier.animateEnterExit(fadeIn(tween(200, delayMillis = 60)), fadeOut(tween(120))) }

    /** The same on each of them, it's as if it stayed. */
    fun menu(modifier: Modifier) = with(scope) { modifier.animateEnterExit(fadeIn(snap()), fadeOut(snap())) }

    private companion object {
        val GOES = spring(1f, 420f, IntOffset.VisibilityThreshold)
    }
}

private val LocalSlide = staticCompositionLocalOf<Slide?> { null }

/** Sheets of the main screens, to be drawn over the bar and not under it. */
private val LocalOverBar = staticCompositionLocalOf<SnapshotStateList<@Composable () -> Unit>?> { null }

/** Call it only while there's something in it: until it's gone the drawer isn't pulled out. */
@Composable
internal fun OverBar(content: @Composable () -> Unit) {
    val host = LocalOverBar.current ?: return content()
    val now by rememberUpdatedState(content)
    DisposableEffect(host) {
        val one: @Composable () -> Unit = { now() }
        host += one
        onDispose { host -= one }
    }
}

/** What's over the main screens now: made once, where the drawer can ask it. */
@Composable
internal fun rememberOverBar(): SnapshotStateList<@Composable () -> Unit> = remember { mutableStateListOf() }

@Composable
internal fun MainScreens(
    tab: Tab,
    /** How many tasks wait for the user. */
    waits: Int,
    over: SnapshotStateList<@Composable () -> Unit>,
    onTab: (Tab) -> Unit,
    screen: @Composable (Tab) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val was = remember { intArrayOf(tab.ordinal) }
    var way by remember { mutableIntStateOf(1) }
    if (was[0] != tab.ordinal) {
        way = if ((tab.ordinal > was[0]) == (LocalLayoutDirection.current == LayoutDirection.Ltr)) 1 else -1
        was[0] = tab.ordinal
    }
    CompositionLocalProvider(LocalOverBar provides over) {
        AnimatedContent(tab, transitionSpec = { EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished }, label = "tab") {
            val slide = remember { Slide(this) { way } }
            CompositionLocalProvider(LocalSlide provides slide) { screen(it) }
        }
    }
    TabBar(tab, waits, onTab)
    for (one in over) key(one) { one() }
}

@Composable
private fun BoxScope.TabBar(
    tab: Tab,
    waits: Int,
    onTab: (Tab) -> Unit,
) {
    val at by animateFloatAsState(tab.ordinal.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f), label = "pill")
    var told by remember { mutableStateOf<Tab?>(null) }
    LaunchedEffect(told) {
        if (told == null) return@LaunchedEffect
        delay(1800)
        told = null
    }
    val panel = Panel
    val pill = Palette.foreground.copy(alpha = 0.12f)
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        // The list goes away into it; the tasks' own field does that for theirs.
        if (tab != Tab.Tasks) Box(Modifier.fillMaxWidth().height(20.dp).background(Brush.verticalGradient(listOf(panel.copy(alpha = 0f), panel))))
        Box(Modifier.fillMaxWidth().background(panel).pointerInput(Unit) { detectTapGestures {} }.windowInsetsPadding(WindowInsets.navigationBars), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(TAB_BAR)
                    .selectableGroup()
                    .drawBehind {
                        val each = size.width / Tab.entries.size
                        val place = if (layoutDirection == LayoutDirection.Rtl) Tab.entries.size - 1 - at else at
                        val room = Size(PILL_WIDTH.dp.toPx(), PILL_HEIGHT.dp.toPx())
                        drawRoundRect(pill, Offset(each * (place + 0.5f) - room.width / 2, (size.height - room.height) / 2), room, CornerRadius(room.height / 2))
                    },
            ) {
                for (one in Tab.entries) {
                    TabButton(one, one == tab, one == told, if (one == Tab.Tasks) waits else 0, { told = one }) {
                        told = null
                        onTab(one)
                    }
                }
            }
        }
    }
}

private const val PILL_WIDTH = 64
private const val PILL_HEIGHT = 44

@Composable
private fun RowScope.TabButton(
    tab: Tab,
    on: Boolean,
    told: Boolean,
    waits: Int,
    onTell: () -> Unit,
    onClick: () -> Unit,
) {
    val name = stringResource(tab.title)
    val said = if (waits > 0) stringResource(R.string.chat_tab_waits, name, waits) else name
    val source = remember { MutableInteractionSource() }
    val filled by animateFloatAsState(if (on) 1f else 0f, tween(180), label = "filled")
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .zIndex(if (told) 1f else 0f)
            .combinedClickable(interactionSource = source, indication = null, role = Role.Tab, onLongClick = onTell, onClick = onClick)
            .semantics {
                contentDescription = said
                selected = on
            },
        contentAlignment = Alignment.Center,
    ) {
        // The whole of its part of the bar is pressed, and the pill's shape answers.
        Box(Modifier.size(PILL_WIDTH.dp, PILL_HEIGHT.dp).clip(CircleShape).indication(source, LocalIndication.current), contentAlignment = Alignment.Center) {
            Image(tab.icon, null, Modifier.size(24.dp).alpha(1f - filled), colorFilter = ColorFilter.tint(Faint))
            Image(tab.iconOn, null, Modifier.size(24.dp).alpha(filled), colorFilter = ColorFilter.tint(Palette.foreground))
            // By the icon's corner, as Material 3 puts a badge.
            if (waits > 0) {
                Box(Modifier.offset(x = 16.dp, y = (-10).dp).defaultMinSize(minWidth = 17.dp).height(17.dp).clip(CircleShape).background(Tone.waiting).padding(horizontal = 4.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    BasicText(if (waits > 99) "99+" else waits.toString(), style = Sans.copy(fontSize = held(11, 1.1f), lineHeight = held(15, 1.1f), fontWeight = FontWeight.Bold, color = Palette.background), maxLines = 1, softWrap = false)
                }
            }
        }
        Box(Modifier.align(Alignment.TopCenter).offset(y = (-36).dp).wrapContentSize(unbounded = true)) {
            androidx.compose.animation.AnimatedVisibility(told, enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
                BasicText(name, Modifier.clip(RoundedCornerShape(10.dp)).background(Palette.foreground).padding(horizontal = 10.dp, vertical = 7.dp), style = Sans.copy(fontSize = held(14, 1.2f), lineHeight = held(18, 1.2f), fontWeight = FontWeight.Medium, color = Palette.background), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Over a main screen, as over a talk: the menu or the way back, its buttons, and its name; [instead] takes the place of all of it. */
@Composable
internal fun MainPage(
    title: String,
    onMenu: () -> Unit,
    onBack: (() -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit = {},
    instead: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
    val slide = LocalSlide.current
    val fades = slide?.title(Modifier) ?: Modifier
    if (instead != null) {
        Box(fades.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) { instead() }
    } else {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(slide?.menu(Modifier) ?: Modifier) {
                if (onBack != null) {
                    RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, background = Container, glyph = 18, onClick = onBack)
                } else {
                    IconButton(ChatIcons.Menu, stringResource(R.string.chat_drawer), CircleShape, onClick = onMenu)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(fades, horizontalArrangement = Arrangement.spacedBy(2.dp)) { buttons() }
        }
        BasicText(title, fades.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp).semantics { heading() }, style = Sans.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Box((slide?.page(Modifier) ?: Modifier).weight(1f).fillMaxWidth().clip(shape).background(Panel), content = content)
}

@Composable
internal fun IconButton(
    icon: ImageVector,
    about: String,
    shape: RoundedCornerShape,
    /** A dot on it, as something is chosen there. */
    dot: Boolean = false,
    color: Color = Palette.foreground,
    background: Color = Container,
    onClick: () -> Unit,
) = Box(Modifier.size(48.dp).clip(shape).background(background).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = about }, contentAlignment = Alignment.Center) {
    Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(color))
    if (dot) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).clip(CircleShape).background(Palette.accent).border(1.dp, Palette.background, CircleShape))
}

/** What's to be done over all chats ([TasksScreen]), between this screen's title and its tabs. */
@Composable
internal fun TasksTab(
    store: ChatStore,
    onMenu: () -> Unit,
) {
    var plan by remember { mutableStateOf<String?>(null) }
    MainPage(stringResource(R.string.chat_tasks_title), onMenu) {
        TasksScreen(store, covered = WindowInsets.navigationBars.add(WindowInsets(bottom = TAB_BAR)), ground = Panel, onPlan = { plan = it.name })
    }
    // As the schedule itself shows one.
    val shown = plan?.let { name -> store.schedule.plans.firstOrNull { it.name == name } } ?: return
    var edited by remember(plan) { mutableStateOf(false) }
    OverBar { if (edited) PlanSheet(store, shown) { edited = false } else PlanView(store, shown, { edited = true }) { plan = null } }
}
