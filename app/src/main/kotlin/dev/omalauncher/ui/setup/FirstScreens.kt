package dev.omalauncher.ui.setup

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.edit
import dev.omalauncher.Runtime
import dev.omalauncher.chat.ChatWho
import dev.omalauncher.linux.AGENTS
import dev.omalauncher.linux.LinuxState
import dev.omalauncher.linux.Proot
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.settings.rememberLinuxInstall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fork: the first screens with the launcher behind them. */
internal class LauncherFirstRun(
    private val context: Context,
    private val runtime: Runtime,
    again: Boolean,
) : FirstRun(
        again = again,
        there = if (again) ChatWho.entries.filter { who -> runtime.agents.installed.any { it.bin == who.bin } }.toSet() else emptySet(),
    ) {
    private val files = Look(context) { runtime.proot.hostFile("${Proot.GUEST_HOME}/$it") }
    override fun tint(look: Looks) {
        if (look == Looks.Ours) files.colors()?.let(Palette::apply) else runtime.themes.loadPalette()
    }

    override fun chosen() {
        val look = look
        val chats = picked.isNotEmpty()
        busy = true
        runtime.inBackground {
            try {
                if (again) runtime.homeBefore.reset(Look.THEME.takeIf { name -> look == Looks.Ours && runtime.themes.themes.any { it.name == name } })
                if (look == Looks.Ours) {
                    withContext(Dispatchers.IO) {
                        files.put(chats, found = { withContext(Dispatchers.Main) { runtime.themes.rescan() } }, pause = { delay(PLACED_MS) })
                    }
                }
            } finally {
                busy = false
            }
            // Its wallpaper; what has no connection now gets it later.
            if (look == Looks.Omarchy) runtime.themes.fetchPicked()
        }
    }

    override fun finish() {
        // It was asked here.
        LauncherData.prefs(context).edit { putBoolean("home_role_asked", true) }
        if (step != Step.Done) runtime.themes.loadPalette()
        runtime.finishWelcome()
        runtime.first = null
    }

    private companion object {
        /** As long as look/install.sh waits. */
        const val PLACED_MS = 4_000L
    }
}

@Composable
internal fun FirstScreens(runtime: Runtime) {
    val run = remember { runtime.first as LauncherFirstRun }
    val linux by runtime.bootstrap.state.collectAsState()
    val install = rememberLinuxInstall(runtime)
    FirstRunScreen(run, linux) { more ->
        val bins = more.map { it.bin }
        if (linux == LinuxState.Installed) runtime.addAgents(AGENTS.filter { it.bin in bins }) else install(bins)
    }
}
