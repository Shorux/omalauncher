package dev.omalauncher.chat

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import dev.omalauncher.BuildConfig
import dev.omalauncher.system.registerNotExported
import java.util.concurrent.Executors

private const val TAG = "chat-name"

/**
 * Fork: the little app «Чат Claude» (the module claude/), which shows the chats' notifications: Android puts the name and
 * icon of the app that shows one on it. Its APK comes inside this one. Without it they're the launcher's, as before.
 */
@MainThread
internal class ChatName(
    private val context: Context,
    private val face: ChatFace,
) {
    /** [Silent]: there, and not allowed to show notifications. */
    enum class State { Absent, Silent, On }

    private val prefs = context.getSharedPreferences("chat-name", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    /** Calling it can take as long as Android takes to start an app. */
    private val calls = Executors.newSingleThreadExecutor { Thread(it, "chat-name").apply { isDaemon = true } }

    /** Null until it's known. */
    var state by mutableStateOf<State?>(null)
        private set

    /** Only the fork's own builds have it. */
    var bundled by mutableStateOf(runCatching { context.assets.open(APK).close() }.isSuccess)
        internal set

    var installing by mutableStateOf(false)
        private set

    var failed by mutableStateOf<String?>(null)
        private set

    private var refused by mutableStateOf(prefs.getBoolean(REFUSED, false))

    /** Whether it's still to be installed or allowed. */
    val unfinished get() = bundled && (state == State.Absent || state == State.Silent)

    /** Once the user said no, only where they look for it. */
    val offered get() = unfinished && !refused

    fun refuse(no: Boolean = true) {
        refused = no
        prefs.edit { putBoolean(REFUSED, no) }
    }

    /** Another app could take its name, but not its signature. */
    private fun installed() = context.packageManager.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH

    /** Anew: it's installed, allowed and removed outside the launcher too. */
    fun look() {
        calls.execute {
            val now = if (!installed()) State.Absent else if (call("state")) State.On else State.Silent
            // It has an entry of its own there, with Claude's name and icon.
            val shares = now == State.Absent || runCatching { context.packageManager.getPackageInfo(PACKAGE, 0).longVersionCode < SHARES }.getOrDefault(true)
            runCatching {
                val entry = ComponentName(context.packageName, "dev.omalauncher.ShareToChat")
                val wanted = if (shares) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                if (context.packageManager.getComponentEnabledSetting(entry) != wanted) context.packageManager.setComponentEnabledSetting(entry, wanted, PackageManager.DONT_KILL_APP)
            }
            val old = now != State.Absent && bundled && runCatching { context.packageManager.getPackageInfo(PACKAGE, 0).longVersionCode < BuildConfig.CLAUDE_APP }.getOrDefault(false)
            main.post {
                state = now
                if (old && !installing) install(quietly = true)
            }
        }
    }

    /** [instead] when it can't. [again]: in place of the one before, if that's still there. */
    fun post(
        code: Int,
        n: Notification,
        chat: String?,
        title: String,
        again: Boolean,
        instead: () -> Unit,
    ) {
        if (!installed()) return instead()
        // A new answer is heard, in place of one not read yet too.
        if (!again) cancel(code)
        prefs.edit { putStringSet(SHOWN, shown() + code.toString()) }
        val avatar = face.avatar(chat, title)
        calls.execute {
            val extras =
                Bundle().apply {
                    putInt("code", code)
                    putParcelable("notification", n)
                    putBoolean("again", again)
                    putString("chat", chat)
                    putString("title", title)
                    putParcelable("person", face.claude(avatar, chat))
                    putParcelable("icon", Icon.createWithAdaptiveBitmap(avatar))
                    putParcelable("summary", ChatNotice.summary(context, face))
                }
            if (!call("post", extras = extras)) main.post(instead)
        }
    }

    private var listed = emptyMap<String, String>()

    /** [chats], their names by id, are the ones Android's share sheet may offer. */
    fun list(chats: Map<String, String>) {
        if (chats == listed || !installed()) return
        val fresh = chats.filter { (id, title) -> listed[id] != title }
        listed = chats
        for ((id, title) in fresh) {
            val avatar = face.avatar(id, title)
            calls.execute {
                call(
                    "chat",
                    id,
                    Bundle().apply {
                        putString("title", title)
                        putParcelable("person", face.claude(avatar, id))
                        putParcelable("icon", Icon.createWithAdaptiveBitmap(avatar))
                    },
                )
            }
        }
    }

    private fun shown() = prefs.getStringSet(SHOWN, null).orEmpty()

    fun cancel(code: Int) {
        // Not to start it each time a chat is opened.
        if (code.toString() !in shown()) return
        prefs.edit { putStringSet(SHOWN, shown() - code.toString()) }
        if (installed()) calls.execute { call("cancel", extras = Bundle().apply { putInt("code", code) }) }
    }

    fun forget(chat: String) {
        if (installed()) calls.execute { call("forget", chat) }
    }

    @WorkerThread
    private fun call(
        method: String,
        arg: String? = null,
        extras: Bundle? = null,
    ) = runCatching { context.contentResolver.call(Uri.parse("content://$PACKAGE"), method, arg, extras)?.getBoolean("on") }
        .onFailure { Log.w(TAG, "$method failed", it) }
        .getOrNull() ?: false

    private val answers by lazy {
        context.registerNotExported(IntentFilter(INSTALL)) { intent ->
            val quietly = intent.getBooleanExtra(QUIETLY, false)
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (quietly || question == null) {
                        runCatching { context.packageManager.packageInstaller.abandonSession(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) }
                        installing = false
                    } else {
                        open(question)
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    installing = false
                    look()
                    if (!quietly) ask()
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> installing = false
                else -> {
                    installing = false
                    if (!quietly) failed = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                }
            }
        }
    }

    /** What's left to do of it. */
    fun goOn() {
        // How it goes is said where it's offered.
        refuse(false)
        if (state == State.Silent) ask() else install()
    }

    private fun ask() = open(Intent().setClassName(PACKAGE, "dev.omalauncher.claude.Door").putExtra("ask", true))

    private fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            Log.w(TAG, "can't open $intent", it)
            installing = false
            failed = it.message ?: it.javaClass.simpleName
        }
    }

    private fun install(quietly: Boolean = false) {
        failed = null
        if (!context.packageManager.canRequestPackageInstalls()) {
            if (!quietly) open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return
        }
        installing = true
        answers
        calls.execute {
            runCatching {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(PACKAGE)
                params.setInstallReason(PackageManager.INSTALL_REASON_USER)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, -1).use { to ->
                        context.assets.open(APK).use { it.copyTo(to) }
                        session.fsync(to)
                    }
                    // Android writes the result into the intent.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    session.commit(PendingIntent.getBroadcast(context, id, Intent(INSTALL).setPackage(context.packageName).putExtra(QUIETLY, quietly), flags).intentSender)
                }
            }.onFailure {
                Log.w(TAG, "can't install it", it)
                main.post {
                    installing = false
                    if (!quietly) failed = it.message ?: it.javaClass.simpleName
                }
            }
        }
    }

    companion object {
        /** Its provider's name too. */
        const val PACKAGE = "dev.omalauncher.my.claude"
        private const val APK = "claude.apk"

        /** The first version that takes what's shared. */
        private const val SHARES = 2
        private const val INSTALL = "dev.omalauncher.CHAT_NAME_INSTALL"
        private const val QUIETLY = "quietly"
        private const val REFUSED = "refused"
        private const val SHOWN = "shown"
    }
}
