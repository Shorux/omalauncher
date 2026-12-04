package dev.omalauncher.ui.setup

import android.app.role.RoleManager
import android.content.Context
import android.net.ConnectivityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.linux.Stage
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.chat.ChatIcons
import dev.omalauncher.ui.chat.Container
import dev.omalauncher.ui.chat.Faint
import dev.omalauncher.ui.chat.Glyph
import dev.omalauncher.ui.chat.Mark
import dev.omalauncher.ui.chat.Pill
import dev.omalauncher.ui.chat.Sans
import dev.omalauncher.ui.chat.Spot
import dev.omalauncher.ui.chat.Tone
import dev.omalauncher.ui.chat.WhoMark
import androidx.compose.ui.graphics.ColorFilter

internal enum class Step { Hello, Look, Chat, Home, Done }

internal enum class Looks { Ours, Omarchy, Now }

/** What the first screens know and do. Kept by the launcher: becoming the home app may begin its screen anew. */
@Stable
internal open class FirstRun(
    at: Step = Step.Hello,
    /** Gone through once more, from the settings: nothing changes by itself. */
    val again: Boolean = false,
    /** Those installed already. */
    val there: Set<ChatWho> = emptySet(),
) {
    var step by mutableStateOf(at)
    var look by mutableStateOf(if (again) Looks.Now else Looks.Ours)

    /** With no account and nothing to pay it answers at once. */
    var picked by mutableStateOf(if (again) there else setOf(ChatWho.OpenCode))

    /** Whether it asks to be the home app: said once, as it may become that on the way. */
    var asksHome: Boolean? = null

    private var isPut = false

    /** At the last screen, from which there's no way back. */
    fun put() {
        if (isPut) return
        isPut = true
        chosen()
    }

    /** The one that's seen while it's looked at. */
    open fun tint(look: Looks) = Unit

    /** The look is put in place. */
    protected open fun chosen() = Unit

    open fun finish() = Unit

    val more get() = picked - there
}

private val ORDER = listOf(ChatWho.OpenCode, ChatWho.Claude, ChatWho.Codex)

/** Fork: the first screens, a question on each, as a phone's own. [install] asks to post notifications, too. */
@Composable
internal fun FirstRunScreen(
    run: FirstRun,
    linux: LinuxState,
    install: (Set<ChatWho>) -> Unit,
) {
    LaunchedEffect(run.look) { run.tint(run.look) }
    val context = LocalContext.current
    val home = remember { HomeRole(context) }
    val steps = remember(run) { (run.asksHome ?: !home.held.also { run.asksHome = !it }).let { asks -> Step.entries.filter { it != Step.Home || asks } } }
    val at = steps.indexOf(run.step).coerceAtLeast(0)
    val next = { run.step = steps[(at + 1).coerceAtMost(steps.lastIndex)] }
    // What was chosen is done by then.
    val canBack = at > 0 && run.step != Step.Done
    val back = { if (canBack) run.step = steps[at - 1] }
    LaunchedEffect(run.step) { if (run.step == Step.Done) run.put() }
    BackHandler { if (at == 0 && run.again) run.finish() else back() }
    Column(Modifier.fillMaxSize().background(Palette.background).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp)) {
                if (canBack) {
                    val name = stringResource(R.string.chat_back)
                    Box(Modifier.fillMaxSize().clip(CircleShape).clickable(role = Role.Button, onClick = back).semantics { contentDescription = name }, contentAlignment = Alignment.Center) { Glyph(Mark.Back, Palette.foreground, 22) }
                }
            }
            val where = stringResource(R.string.first_step, at + 1, steps.size)
            Row(Modifier.weight(1f).semantics { contentDescription = where }, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                for (i in steps.indices) Box(Modifier.size(if (i == at) 24.dp else 8.dp, 8.dp).clip(CircleShape).background(if (i == at) Palette.accent else Palette.foreground.copy(alpha = 0.24f)))
            }
            Spacer(Modifier.size(48.dp))
        }
        AnimatedContent(
            run.step,
            Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth(),
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally { way * it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -way * it / 4 } + fadeOut())
            },
            label = "step",
        ) { step ->
            when (step) {
                Step.Hello -> Hello(run, next)
                Step.Look -> LookStep(run, next)
                Step.Chat -> ChatStep(run, linux, install, next)
                Step.Home -> HomeStep(run.look, home, next)
                Step.Done -> Done(run, linux)
            }
        }
    }
}

/** Words that scroll over what's pressed, which stays. */
@Composable
private fun Page(
    title: String,
    about: String?,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(title, Modifier.semantics { heading() }, style = Sans.copy(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold))
        if (about != null) BasicText(about, Modifier.padding(bottom = 8.dp), style = Sans.copy(color = Faint))
        content()
    }
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
}

@Composable
private fun Hello(
    run: FirstRun,
    next: () -> Unit,
) = Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        // The icon just pressed, only larger.
        Box(Modifier.size(112.dp).clip(RoundedCornerShape(32.dp))) {
            for (layer in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) Image(painterResource(layer), null, Modifier.requiredSize(160.dp))
        }
        val middle = Sans.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        BasicText(stringResource(R.string.first_hello), Modifier.padding(top = 8.dp).semantics { heading() }, style = middle.copy(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold))
        BasicText(stringResource(R.string.first_hello_about), style = middle.copy(color = Faint))
    }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(R.string.first_begin), Modifier.fillMaxWidth(), filled = true, onClick = next)
        if (run.again) Pill(stringResource(R.string.first_leave), Modifier.fillMaxWidth(), onClick = run::finish)
    }
}

@Composable
private fun LookStep(
    run: FirstRun,
    next: () -> Unit,
) = Page(
    stringResource(R.string.first_look),
    stringResource(R.string.first_look_about),
    { Pill(stringResource(R.string.chat_next), Modifier.fillMaxWidth(), filled = true, onClick = next) },
) {
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LookCard(R.string.first_look_ours, R.string.first_look_ours_about, run.look == Looks.Ours, Modifier.weight(1f).fillMaxHeight(), { ours() }) { run.look = Looks.Ours }
        if (run.again) {
            LookCard(R.string.first_look_now, R.string.first_look_now_about, run.look == Looks.Now, Modifier.weight(1f).fillMaxHeight(), { now() }) { run.look = Looks.Now }
        } else {
            LookCard(R.string.first_look_omarchy, R.string.first_look_omarchy_about, run.look == Looks.Omarchy, Modifier.weight(1f).fillMaxHeight(), { omarchy() }) { run.look = Looks.Omarchy }
        }
    }
    if (run.again && run.look == Looks.Ours) BasicText(stringResource(R.string.first_look_kept), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
}

private fun DrawScope.home(look: Looks) =
    when (look) {
        Looks.Ours -> ours()
        Looks.Omarchy -> omarchy()
        Looks.Now -> now()
    }

/** Whatever is there: a home with what the user put on it. */
private fun DrawScope.now() {
    val ink = Palette.foreground
    drawRect(Palette.background)
    for (row in 0..3) for (column in 0..3) tile(0.09f + column * 0.215f, 0.1f + row * 0.15f, 0.17f, 0.095f, if ((row + column) % 3 == 0) Palette.accent else ink.copy(alpha = 0.25f), 0.06f)
    tile(0.07f, 0.87f, 0.86f, 0.09f, ink.copy(alpha = 0.15f), 0.12f)
}

@Composable
private fun LookCard(
    title: Int,
    about: Int,
    on: Boolean,
    modifier: Modifier,
    draw: DrawScope.() -> Unit,
    onPick: () -> Unit,
) = Column(
    modifier
        .clip(RoundedCornerShape(24.dp))
        .background(if (on) Palette.accent.copy(alpha = 0.22f) else Container)
        .then(if (on) Modifier.border(2.dp, Palette.accent, RoundedCornerShape(24.dp)) else Modifier)
        .selectable(on, role = Role.RadioButton, onClick = onPick)
        .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Box {
        Canvas(Modifier.fillMaxWidth().aspectRatio(0.56f).clip(RoundedCornerShape(16.dp))) { draw() }
        if (on) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Palette.accent), contentAlignment = Alignment.Center) { Glyph(Mark.Check, Palette.background, 18) }
    }
    // A name isn't broken in two, however big the phone's text is.
    BasicText(stringResource(title), Modifier.padding(top = 4.dp), style = Sans.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = Sans.fontSize, stepSize = 0.5.sp))
    BasicText(stringResource(about), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (on) Palette.foreground.copy(alpha = 0.9f) else Faint))
}

private fun DrawScope.tile(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    color: Color,
    round: Float,
    line: Boolean = false,
) = drawRoundRect(color, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(round * size.width), if (line) Stroke(size.width * 0.012f) else androidx.compose.ui.graphics.drawscope.Fill)

/** The look's home in small: the header, the day's figures, the round folder, the dock. In its own colors, whatever is shown now. */
private fun DrawScope.ours() {
    val light = Palette.isLight
    val paper = if (light) Color(0xFFDFC8B6) else Color(0xFF1B1615)
    val card = if (light) Color(0xFFF4E9E0) else Color(0xFF3A302F)
    val ink = if (light) Color(0xFF3A2A24) else Color(0xFFE6D9DB)
    val accent = if (light) Color(0xFFA93F20) else Color(0xFFF38D70)
    drawRect(paper)
    tile(0.07f, 0.08f, 0.86f, 0.25f, card, 0.08f)
    tile(0.14f, 0.12f, 0.36f, 0.07f, accent, 0.03f)
    tile(0.14f, 0.215f, 0.5f, 0.02f, ink.copy(alpha = 0.7f), 0.02f)
    tile(0.14f, 0.26f, 0.34f, 0.02f, ink.copy(alpha = 0.4f), 0.02f)
    tile(0.07f, 0.36f, 0.86f, 0.08f, card, 0.08f)
    for (i in 0..2) tile(0.14f + i * 0.27f, 0.39f, 0.16f, 0.02f, ink.copy(alpha = 0.6f), 0.02f)
    val middle = Offset(size.width / 2, size.height * 0.64f)
    drawCircle(card, size.width * 0.26f, middle)
    for (i in 0 until 6) {
        val turn = Math.PI * 2 * i / 6
        drawCircle(if (i % 2 == 0) accent else ink.copy(alpha = 0.55f), size.width * 0.05f, middle + Offset((Math.cos(turn) * size.width * 0.17).toFloat(), (Math.sin(turn) * size.width * 0.17).toFloat()))
    }
    tile(0.07f, 0.87f, 0.86f, 0.09f, card, 0.12f)
    for (i in 0..3) drawCircle(if (i == 1) accent else ink.copy(alpha = 0.55f), size.width * 0.055f, Offset(size.width * (0.2f + i * 0.2f), size.height * 0.915f))
}

private fun DrawScope.omarchy() {
    val blue = Color(0xFF7AA2F7)
    val ink = Color(0xFFA9B1D6)
    drawRect(Color(0xFF1A1B26))
    tile(0.07f, 0.08f, 0.86f, 0.2f, blue, 0.01f, line = true)
    tile(0.13f, 0.12f, 0.4f, 0.05f, ink, 0f)
    tile(0.13f, 0.2f, 0.6f, 0.02f, ink.copy(alpha = 0.5f), 0f)
    tile(0.07f, 0.31f, 0.41f, 0.22f, ink.copy(alpha = 0.4f), 0.01f, line = true)
    tile(0.52f, 0.31f, 0.41f, 0.22f, ink.copy(alpha = 0.4f), 0.01f, line = true)
    for (i in 0..3) tile(0.12f, 0.345f + i * 0.04f, 0.28f - i * 0.04f, 0.015f, listOf(Color(0xFF9ECE6A), ink, Color(0xFFBB9AF7), Color(0xFFE0AF68))[i], 0f)
    for (i in 0..3) tile(0.57f + i * 0.08f, 0.48f - i * 0.03f, 0.05f, 0.02f + i * 0.03f, blue, 0f)
    tile(0.07f, 0.56f, 0.86f, 0.28f, ink.copy(alpha = 0.4f), 0.01f, line = true)
    for (i in 0..4) tile(0.13f, 0.6f + i * 0.04f, 0.62f - (i % 3) * 0.14f, 0.015f, ink.copy(alpha = 0.7f), 0f)
    tile(0.07f, 0.88f, 0.86f, 0.07f, ink.copy(alpha = 0.4f), 0.01f, line = true)
    tile(0.12f, 0.905f, 0.03f, 0.02f, blue, 0f)
}

@Composable
private fun ChatStep(
    run: FirstRun,
    linux: LinuxState,
    install: (Set<ChatWho>) -> Unit,
    next: () -> Unit,
) {
    val context = LocalContext.current
    val begun = linux is LinuxState.Installing
    Page(
        stringResource(R.string.first_chat),
        stringResource(R.string.first_chat_about),
        {
            val needed = run.more.isNotEmpty() && !begun
            Pill(stringResource(if (needed) R.string.chat_install else R.string.chat_next), Modifier.fillMaxWidth(), filled = true, enabled = run.picked.isNotEmpty() || run.again || begun) {
                if (needed) install(run.more)
                next()
            }
            if (run.there.isEmpty() && !begun) {
                Pill(stringResource(R.string.first_chat_none), Modifier.fillMaxWidth()) {
                    run.picked = emptySet()
                    next()
                }
            }
        },
    ) {
        for (who in ORDER) {
            val on = who in run.picked
            val fixed = who in run.there || begun
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (on) Palette.accent.copy(alpha = 0.22f) else Container)
                    .toggleable(on, enabled = !fixed, role = Role.Checkbox) { run.picked = if (on) run.picked - who else run.picked + who }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WhoMark(who, 32, null)
                Column(Modifier.weight(1f)) {
                    BasicText(who.title, style = Sans.copy(fontWeight = FontWeight.SemiBold))
                    val about =
                        when {
                            who in run.there -> R.string.first_who_there
                            who == ChatWho.OpenCode -> R.string.first_who_opencode
                            who == ChatWho.Claude -> R.string.first_who_claude
                            else -> R.string.first_who_codex
                        }
                    BasicText(stringResource(about), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (on) Palette.foreground.copy(alpha = 0.9f) else Faint))
                }
                val box = RoundedCornerShape(6.dp)
                Box(Modifier.size(22.dp).clip(box).then(if (on) Modifier.background(Palette.accent) else Modifier.border(2.dp, Faint, box)), contentAlignment = Alignment.Center) { if (on) Glyph(Mark.Check, Palette.background, 14) }
            }
        }
        if (linux == LinuxState.Installed) return@Page
        if (begun) {
            Coming(linux)
            return@Page
        }
        val metered = remember { runCatching { context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }.getOrDefault(false) }
        if (metered) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tone.waiting.copy(alpha = 0.14f)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spot(Tone.waiting, 10)
                BasicText(stringResource(R.string.first_metered), style = Sans.copy(fontSize = 15.sp, lineHeight = 21.sp))
            }
        }
        BasicText(stringResource(R.string.first_chat_room), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
    }
}

private class HomeRole(
    context: Context,
) {
    private val roles = context.getSystemService(RoleManager::class.java)
    val held get() = roles == null || !roles.isRoleAvailable(RoleManager.ROLE_HOME) || roles.isRoleHeld(RoleManager.ROLE_HOME)

    fun ask() = roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
}

@Composable
private fun HomeStep(
    look: Looks,
    home: HomeRole,
    next: () -> Unit,
) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (home.held) next() }
    // It may have become that and begun this screen anew.
    LaunchedEffect(Unit) { if (home.held) next() }
    Page(
        stringResource(R.string.first_home),
        stringResource(R.string.first_home_about),
        {
            Pill(stringResource(R.string.first_home_yes), Modifier.fillMaxWidth(), filled = true) { if (home.held) next() else runCatching { ask.launch(home.ask()) }.onFailure { next() } }
            Pill(stringResource(R.string.first_home_later), Modifier.fillMaxWidth(), onClick = next)
        },
    ) {
        // What will be seen there, and the bar at the bottom one swipes up for it.
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally).width(188.dp).clip(shape).background(Container).border(2.dp, Palette.foreground.copy(alpha = 0.24f), shape).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(0.56f).clip(RoundedCornerShape(18.dp))) { home(look) }
            Box(Modifier.size(64.dp, 5.dp).clip(CircleShape).background(Palette.accent))
        }
    }
}

@Composable
private fun Done(
    run: FirstRun,
    linux: LinuxState,
) = Page(
    stringResource(R.string.first_done),
    stringResource(R.string.first_done_about),
    { Pill(stringResource(R.string.first_done_go), Modifier.fillMaxWidth(), filled = true, onClick = run::finish) },
) {
    Tip({ Glyph(Mark.Up, Palette.accent, 22) }, stringResource(R.string.first_tip_apps), stringResource(R.string.first_tip_apps_about))
    Tip({ Glyph(Mark.Plus, Palette.accent, 22) }, stringResource(R.string.first_tip_hold), stringResource(R.string.first_tip_hold_about))
    if (run.picked.isNotEmpty()) {
        Tip({ Image(ChatIcons.Chat, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.accent)) }, stringResource(R.string.first_tip_chat), stringResource(R.string.first_tip_chat_about))
        Coming(linux)
    }
}

@Composable
private fun Tip(
    icon: @Composable () -> Unit,
    title: String,
    about: String,
) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Container).semantics(mergeDescendants = true) {}.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
    Column(Modifier.weight(1f)) {
        BasicText(title, style = Sans.copy(fontWeight = FontWeight.SemiBold))
        BasicText(about, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
    }
}

/** How far Linux is, which the chat waits for; nothing once it's there. */
@Composable
internal fun Coming(
    linux: LinuxState,
    onOpen: (() -> Unit)? = null,
) {
    val at = linux as? LinuxState.Installing
    val failed = linux as? LinuxState.Failed
    if (at == null && failed == null) return
    val tone = if (failed != null) Tone.bad else Tone.working
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.copy(alpha = 0.14f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Spot(tone, 10)
            BasicText(stringResource(if (failed != null) R.string.first_linux_failed else R.string.first_linux), style = Sans.copy(fontWeight = FontWeight.Medium))
        }
        val stages = Stage.entries
        val stage = at?.stage ?: failed!!.stage
        val done = if (failed != null) failed.message else stringResource(R.string.first_linux_at, stage.ordinal + 1, stages.size, stringResource(stage.words))
        BasicText(done, style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = Faint))
        if (at != null) {
            val part = (stage.ordinal + (at.progress ?: 0f).coerceIn(0f, 1f)) / stages.size
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.foreground.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxWidth(part.coerceAtLeast(0.02f)).fillMaxHeight().clip(CircleShape).background(tone))
            }
        }
        if (onOpen != null) Pill(stringResource(if (failed != null) R.string.first_linux_again else R.string.first_linux_show), onClick = onOpen)
    }
}

/** Said to someone who never saw a terminal. */
private val Stage.words get() =
    when (this) {
        Stage.Download -> R.string.first_stage_download
        Stage.Extract -> R.string.first_stage_extract
        Stage.Configure -> R.string.first_stage_configure
        Stage.Packages -> R.string.first_stage_packages
        Stage.Agents -> R.string.first_stage_agents
    }
