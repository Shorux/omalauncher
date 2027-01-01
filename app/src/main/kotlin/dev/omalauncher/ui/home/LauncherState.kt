package dev.omalauncher.ui.home

import dev.omalauncher.widgets.AgentCommand
import androidx.compose.runtime.getValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import dev.omalauncher.Runtime
import dev.omalauncher.SettingsPage

class LauncherState {
    val drawer = Animatable(0f)

    var onSettings: (SettingsPage, Int) -> Unit = { _, _ -> }

    fun show(page: SettingsPage = SettingsPage.Settings) = onSettings(page, currentPage)

    var uninstalling by mutableStateOf<Pair<dev.omalauncher.linux.LinuxApp, dev.omalauncher.linux.AppRemoval>?>(null)

    var sharing by mutableStateOf<dev.omalauncher.widgets.WidgetSpec?>(null)

    var shared by mutableStateOf<String?>(null)

    var namingFolder by mutableStateOf(false)

    var homeMenuOpen by mutableStateOf(false)

    val homeCovered: Boolean
        get() = drawer.value > 0.99f || shared != null || sharing != null

    fun closeScreens() {
        homeMenuOpen = false
        shared = null
        sharing = null
    }

    var editing by mutableStateOf<String?>(null)

    val homeEntry = FocusRequester()

    val stripEntry = FocusRequester()

    fun focusHome() = drawer.value == 0f && pulled == null && !homeMenuOpen && homeEntry.requestFocus()

    var wallpaperOffset by mutableFloatStateOf(0.5f)

    var barHeight by mutableIntStateOf(0)

    var faceShowing by mutableStateOf(false)

    var barShift by mutableStateOf<() -> Float>({ 0f })

    var homeMoving by mutableStateOf<() -> Boolean>({ false })

    var statusBarAway by mutableStateOf(false)

    val fullScreen: Boolean
        get() = statusBarAway && drawer.value < 0.01f && !homeMenuOpen && shared == null && sharing == null

    var currentPage by mutableIntStateOf(1)

    var query by mutableStateOf("")

    var promptRequest by mutableStateOf<PromptRequest?>(null)

    var requestedPage by mutableStateOf<Int?>(null)

    var onHomeAgain: () -> Unit = {}
    var onRemovalUndone: (page: Int) -> Unit = {}

    /** Fork: how far a folder on home is open, 0 to 1; what's drawn over home dims with it. */
    var folderShown: () -> Float by mutableStateOf({ 0f })

    var closeFolder: () -> Unit = {}

    /** Fork: opens a folder with its name being typed. */
    var nameFolder: (String) -> Unit = {}

    /** Fork: the tile whose long-press menu shows, and where it is (HoldMenu). */
    internal var hold by mutableStateOf<Hold?>(null)

    /** Fork: where home was last pressed, in the window; its own menu opens there. */
    var pressedAt = androidx.compose.ui.geometry.Offset.Zero

    /** Compose animations need a composition's frame clock. */
    private var composeScope: CoroutineScope? = null
    private val scope get() = composeScope ?: CoroutineScope(Dispatchers.Main)

    @Composable
    fun bindScope() {
        val s = rememberCoroutineScope()
        SideEffect { composeScope = s }
    }

    private fun animate(
        target: Float,
        stiffness: Float,
    ) = composeScope?.launch {
        // Fork: a timed Material 3 curve instead of a spring. A critically damped spring crawls through its last few
        // percent, so the prompt bar (riding on this value) seemed to stop short and then creep into place.
        val opening = target > drawer.value
        val left = kotlin.math.abs(target - drawer.value)
        val full = if (opening) 420 else 300
        val easing =
            if (opening) {
                androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
            } else {
                // Off at once from under the finger, and down without a long crawl at the end.
                androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.2f, 0.2f, 1f)
            }
        drawer.animateTo(target, androidx.compose.animation.core.tween((full * left).toInt().coerceAtLeast(120), easing = easing))
    } ?: scope.launch { drawer.snapTo(target) }

    fun open() = animate(1f, Spring.StiffnessMediumLow)

    // Fork: the keyboard leaves together with the drawer, not after it. The bar keeps its focus until the drawer is gone
    // (PromptBar drops it then): without a field, Gboard changed to its other layout while it slid away.
    fun close() = run {
        if (drawer.value > 0f) dev.omalauncher.apps.LaunchOrigin.hideKeyboard()
        animate(0f, Spring.StiffnessMedium)
    }

    /** Compose animations pause while the launcher is in the background, and could leave an invisible drawer catching touches. */
    fun closeNow() =
        scope.launch {
            drawer.snapTo(0f)
            if (pulled != null && pull.targetValue > 0.5f) {
                pull.snapTo(1f)
            } else {
                pull.snapTo(0f)
                pulled = null
            }
        }

    fun toggle() = if (drawer.targetValue > 0.5f) close() else open()

    private var lastDragUp = false

    fun dragBy(fraction: Float) = scope.launch {
        if (fraction != 0f) lastDragUp = fraction > 0
        // Fork: pulling an open drawer down sends the keyboard away at once, so both slide together.
        if (fraction < 0f && drawer.value >= 0.99f) dev.omalauncher.apps.LaunchOrigin.hideKeyboard()
        drawer.snapTo((drawer.value + fraction).coerceIn(0f, 1f)) }

    val pull = Animatable(0f)

    var pulled by mutableStateOf<String?>(null)

    /** A finger lifting can turn a slow drag's last step the other way. */
    private var pullFromOpen = false

    fun startPull() {
        pullFromOpen = pull.targetValue > 0.5f
    }

    fun pullBy(fraction: Float) = scope.launch { pull.snapTo((pull.value + fraction).coerceIn(0f, 1f)) }

    fun settlePull(velocity: Float) {
        val open =
            when {
                velocity > 800f -> true
                velocity < -800f -> false
                pullFromOpen -> pull.value > 0.8f
                else -> pull.value > 0.2f
            }
        if (open) composeScope?.launch { pull.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) } else closePull()
    }

    fun openPull(name: String) {
        val compose = composeScope ?: return
        close()
        pulled = name
        compose.launch { pull.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }

    fun closePull() {
        // Read once: composition can start between launching and running, and animating outside it has no frame clock.
        val compose = composeScope
        (compose ?: CoroutineScope(Dispatchers.Main)).launch {
            if (compose != null) pull.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) else pull.snapTo(0f)
            pulled = null
        }
    }

    fun settle(velocity: Float) {
        when {
            velocity < -800f -> open()
            velocity > 800f -> close()
            // Compose sometimes reports 0 velocity for the first gesture after resuming.
            velocity == 0f && drawer.value > 0.05f -> if (lastDragUp) open() else close()
            drawer.value > 0.2f -> open()
            else -> close()
        }
    }
}

fun LauncherState.withAgent(
    runtime: Runtime,
    title: String,
    command: (bin: String) -> AgentCommand,
) {
    val agent = runtime.agents.default ?: return show(SettingsPage.Agents)
    runtime.ask(agent, title, command(agent.bin))
}
