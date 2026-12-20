package dev.omalauncher.linux

import android.content.Context
import dev.omalauncher.upgrade.Managed
import dev.omalauncher.upgrade.Policy
import java.io.File

/**
 * Fork: `ekran`, an agent's eyes and hands on this phone's screen over adb from inside the phone (assets/ekran.py,
 * told of in the agents' guide, FORK.md). Banks, codes, SMS and passwords are closed to it.
 */
internal object ScreenTool {
    const val COMMAND = "ekran"

    fun managed(
        context: Context,
        proot: Proot,
    ) = listOf(Managed.asset(context, "$COMMAND.py", File(proot.rootfs, "usr/local/bin/$COMMAND"), Policy.Owned, executable = true))
}
