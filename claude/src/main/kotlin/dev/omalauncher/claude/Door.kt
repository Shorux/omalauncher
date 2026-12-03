package dev.omalauncher.claude

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings

/** Fork: opens the launcher's chats, hands them what's shared; sent by the launcher with "ask", asks the user for notifications. */
class Door : Activity() {
    private var askedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Made anew behind Android's question, it still gets the answer.
        if (savedInstanceState != null) return
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            // With what's shared, and the right to read it. A chat picked in the sheet itself comes as its shortcut's id.
            runCatching {
                val on = Intent(intent).setClassName(LAUNCHER, "dev.omalauncher.ClaudeApp").setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(on.putExtra("id", intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)))
            }
            finish()
        } else if (!intent.getBooleanExtra("ask", false)) {
            val chats = Intent().setClassName(LAUNCHER, "dev.omalauncher.ClaudeApp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(chats.putExtra("id", intent.getStringExtra("id"))) }
            finish()
        } else if (Build.VERSION.SDK_INT >= 33) {
            askedAt = SystemClock.elapsedRealtime()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        } else {
            settings()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        // Android doesn't ask a third time, and turned off for the channel it's only turned on there.
        if (SystemClock.elapsedRealtime() - askedAt < AT_ONCE_MS && grantResults.isNotEmpty()) settings() else finish()
    }

    private fun settings() {
        runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        finish()
    }

    private companion object {
        const val LAUNCHER = "dev.omalauncher.my"

        /** No one reads the question and answers it so fast. */
        const val AT_ONCE_MS = 400L
    }
}
