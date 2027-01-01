package dev.omalauncher

import dev.omalauncher.chat.ChatTopic
import dev.omalauncher.chat.ChatWho
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.omalauncher.chat.ChatStore
import dev.omalauncher.ui.chat.ChatScreen

/** Fork: chats with Claude Code (chat/, ui/chat/). */
class ChatActivity : LauncherActivity() {
    override fun create(savedInstanceState: Bundle?) {
        if (!runtime.bootstrap.wanted) {
            // Called from another app: it's told what's missing rather than nothing.
            if (intent.action in OUTSIDE) runtime.openSettings(SettingsPage.Linux)
            finishAndRemoveTask()
            return
        }
        if (runtime.linux.stopped) {
            runtime.openSettings(SettingsPage.Linux)
            finishAndRemoveTask()
            return
        }
        // Android can bring this back in a new process before home, which starts the rest.
        runtime.start()
        // Android brings it back from Recents with the intent it was first opened with.
        val again = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!again) open(intent)
        setInstantContent {
            val linux by runtime.bootstrap.state.collectAsState()
            ChatScreen(runtime.chats, onEdit = { runtime.edit(it) }, onFolder = { runtime.openFiles(it) }, onLogin = { runtime.terminal(it.login, it.title) }, onExit = ::backInstantly, onInstall = { runtime.openSettings(if (runtime.bootstrap.isInstalled) SettingsPage.Agents else SettingsPage.Linux) }, linux = linux)
        }
    }

    /**
     * Fork: Compose sorts the texts a selection may go through by where they are, and with some tens of them (a long answer with
     * tables) that can throw as the finger goes over them. It took the launcher with it, and Claude's work in all chats
     * (21.12.2026): only the selecting ends now.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        try {
            super.dispatchTouchEvent(ev)
        } catch (e: IllegalArgumentException) {
            if (e.message?.startsWith("Comparison method") != true) throw e
            Log.w("chat", "the texts couldn't be sorted for a selection", e)
            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
            runCatching { super.dispatchTouchEvent(cancel) }
            cancel.recycle()
            true
        }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        // The phone's assistant, where the user chose the launcher for it.
        if (intent.action == Intent.ACTION_ASSIST) return runtime.chats.beginOn(ChatTopic(), runtime.chatWho(runtime.agents.default) ?: ChatWho.Claude)
        if (intent.action == Intent.ACTION_PROCESS_TEXT) return runtime.chats.receive(emptyList(), intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty(), null, keep = this)
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            // Another app's extras fail to read when it put a class of its own in them.
            val uris = runCatching { ShareInActivity.sharedUris(intent) }.getOrDefault(emptyList())
            val text = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT) }.getOrNull()
            val chat = runCatching { intent.getStringExtra(EXTRA_ID) }.getOrNull()
            runtime.chats.receive(uris, text?.toString().orEmpty(), chat, keep = this)
            return
        }
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        if (id == NEW) runtime.chats.openNew() else runtime.chats.openId(id, intent.getBooleanExtra(EXTRA_GO_ON, false))
        intent.getStringExtra(EXTRA_FILE)?.let { runtime.chats.wanted = ChatStore.Wanted(it, intent.getBooleanExtra(EXTRA_SHARE, false)) }
    }

    override fun onStart() {
        super.onStart()
        if (!isFinishing) runtime.chats.shown = true
    }

    override fun onStop() {
        if (application is App) runtime.chats.shown = false
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (application is App && level >= TRIM_MEMORY_BACKGROUND) runtime.chats.forget()
    }

    companion object {
        private val OUTSIDE = setOf(Intent.ACTION_ASSIST, Intent.ACTION_PROCESS_TEXT, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)

        private const val EXTRA_ID = "id"
        private const val EXTRA_GO_ON = "goOn"
        private const val EXTRA_FILE = "file"
        private const val EXTRA_SHARE = "share"

        const val NEW = "new"

        /** [id]: a session's, [NEW], or none for where it was left. [file]: opened or shared over it. */
        fun intent(
            context: Context,
            id: String? = null,
            goOn: Boolean = false,
            file: String? = null,
            share: Boolean = false,
        ): Intent =
            Intent(context, ChatActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Android tells pending intents apart by this, not by extras.
                .setAction(if (goOn) "goOn" else if (file != null) (if (share) "share" else "file") else null)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_GO_ON, goOn)
                .putExtra(EXTRA_FILE, file)
                .putExtra(EXTRA_SHARE, share)
    }
}
