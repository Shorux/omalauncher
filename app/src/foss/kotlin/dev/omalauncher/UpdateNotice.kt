package dev.omalauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.ui.settings.SettingsPage

/** Fork: the notification of a new build, which then follows the update its button started. */
class UpdateNotice(
    private val context: Context,
) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val prefs = LauncherData.prefs(context)
    private var shownProgress = 0

    /** The update was started from the notification, which shows how it goes; one started in the settings shows there. */
    var following = false

    /** The last build the user was told of, so a notification swiped away stays away. */
    var told: String?
        get() = prefs.getString(TOLD, null)
        set(value) = prefs.edit { putString(TOLD, value) }

    /** After the launcher's restart: what's still shown is of an update that's done, or that the restart ended. */
    fun restarted() {
        if (nm.activeNotifications.none { it.tag == CHANNEL }) return
        told = null
        cancel()
    }

    fun cancel() = nm.cancel(CHANNEL, ID)

    fun offer(version: String) {
        told = version
        following = false
        post(context.getString(R.string.fork_update_out, version), context.getString(R.string.fork_update_current, BuildConfig.VERSION_NAME), R.string.settings_update to send(UPDATE), alert = true)
    }

    fun follow(
        step: UpdateStep?,
        version: String,
    ) {
        if (!following) return
        val title = context.getString(R.string.fork_update_channel)
        when (step) {
            null -> {
                following = false
                cancel()
            }
            UpdateStep.Permission -> post(title, context.getString(R.string.fork_update_permission), R.string.fork_update_open to settings())
            is UpdateStep.Downloading -> {
                val percent = (step.progress * 100).toInt()
                // Android drops updates that come too fast, and the last one could be among them.
                if (percent in 1 until shownProgress + 10) return
                shownProgress = percent
                post(title, context.getString(R.string.fork_update_downloading, version, percent), R.string.fork_update_cancel to send(CANCEL), progress = percent)
            }
            UpdateStep.Waiting -> post(title, context.getString(R.string.fork_update_waiting, version), R.string.fork_update_now to send(NOW))
            UpdateStep.Installing -> post(title, context.getString(R.string.fork_update_installing, version), null, progress = -1)
            is UpdateStep.Confirm -> {
                val ask = PendingIntent.getActivity(context, 1, Intent(step.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                post(title, context.getString(R.string.fork_update_confirm, version), R.string.fork_update_open to ask, alert = true)
            }
            is UpdateStep.Failed -> post(title, context.getString(R.string.fork_update_failed, step.why), R.string.settings_retry to send(UPDATE))
        }
    }

    private fun post(
        title: String,
        text: String,
        action: Pair<Int, PendingIntent>?,
        progress: Int? = null,
        alert: Boolean = false,
    ) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.fork_update_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val n =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(settings())
                .setOnlyAlertOnce(!alert)
                .setOngoing(progress != null)
        if (progress != null) n.setProgress(100, progress.coerceAtLeast(0), progress < 0)
        if (action != null) {
            val button = Notification.Action.Builder(null, context.getString(action.first), action.second)
            if (Build.VERSION.SDK_INT >= 31) button.setAuthenticationRequired(true)
            n.addAction(button.build())
        }
        nm.notify(CHANNEL, ID, n.build())
    }

    private fun settings(): PendingIntent {
        val intent = SettingsActivity.intent(context, SettingsPage.Settings, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun send(action: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, UpdateNoticeReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val UPDATE = "dev.omalauncher.UPDATE"
        const val CANCEL = "dev.omalauncher.UPDATE_CANCEL"
        const val NOW = "dev.omalauncher.UPDATE_NOW"

        private const val CHANNEL = "launcher-updates"
        private const val ID = 1
        private const val TOLD = "update_told"
    }
}

/** In the manifest, so the button works also when Android has ended the launcher. */
class UpdateNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val updates = (context.applicationContext as? App)?.runtime?.launcherUpdates ?: return
        when (intent.action) {
            UpdateNotice.UPDATE -> updates.updateFromNotice()
            UpdateNotice.CANCEL -> updates.cancel()
            UpdateNotice.NOW -> updates.now()
        }
    }
}
