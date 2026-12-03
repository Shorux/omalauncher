package dev.omalauncher.claude

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process

/**
 * Fork: shows the notifications the launcher makes, so Android puts this app's name and icon on them. Answers with "on":
 * whether the user lets it. The launcher's side is ChatName.kt.
 */
class Post : ContentProvider() {
    override fun onCreate() = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle {
        val context = context!!
        val from = Binder.getCallingUid()
        if (from != Process.myUid() && context.packageManager.checkSignatures(from, Process.myUid()) != PackageManager.SIGNATURE_MATCH) throw SecurityException("not for you")
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel), NotificationManager.IMPORTANCE_HIGH))
        val on = nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
        when (method) {
            "post" -> if (on) post(context, nm, extras!!)
            "chat" -> shortcut(context, arg!!, extras!!)
            "cancel" -> {
                val code = extras!!.getInt("code")
                nm.cancel(code)
                // Not as long as there's one under it: Android takes away those with it.
                if ((chats(nm) - code).isEmpty()) nm.cancel(ALL)
            }
            "forget" -> if (Build.VERSION.SDK_INT >= 30) context.getSystemService(ShortcutManager::class.java).removeLongLivedShortcuts(listOf(arg!!))
        }
        return Bundle().apply { putBoolean("on", on) }
    }

    @Suppress("DEPRECATION")
    private fun post(
        context: Context,
        nm: NotificationManager,
        extras: Bundle,
    ) {
        val code = extras.getInt("code")
        // Only in place of the one before, which the user may have put away.
        if (extras.getBoolean("again") && nm.activeNotifications.none { it.id == code }) return
        val chat = extras.getString("chat")
        // Without its shortcut it's shown all the same, only not as a conversation.
        if (chat != null) shortcut(context, chat, extras)
        nm.notify(code, extras.getParcelable<Notification>("notification"))
        val all = extras.getParcelable<Notification>("summary")
        if (all != null && (chats(nm) + code).size > 1) nm.notify(ALL, all)
    }

    /** Those told of now. */
    private fun chats(nm: NotificationManager) = nm.activeNotifications.mapTo(HashSet()) { it.id } - ALL

    /** To the chat: of its notification, and in the share sheet. */
    @Suppress("DEPRECATION")
    private fun shortcut(
        context: Context,
        chat: String,
        extras: Bundle,
    ) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            context.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(
                ShortcutInfo
                    .Builder(context, chat)
                    .setShortLabel(extras.getString("title")!!)
                    .setLongLived(true)
                    .setCategories(setOf(SHARE))
                    .setPerson(extras.getParcelable("person")!!)
                    .setIcon(extras.getParcelable<Icon>("icon"))
                    .setIntent(Intent(context, Door::class.java).setAction(Intent.ACTION_VIEW).putExtra("id", chat))
                    .build(),
            )
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ) = null

    override fun getType(uri: Uri) = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ) = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    private companion object {
        /** The launcher makes its notifications for this one. */
        const val CHANNEL = "chat"

        /** What several chats are under, as the launcher calls it too. */
        const val ALL = 1

        /** As in res/xml/shortcuts.xml. */
        const val SHARE = "dev.omalauncher.claude.CHAT"
    }
}
