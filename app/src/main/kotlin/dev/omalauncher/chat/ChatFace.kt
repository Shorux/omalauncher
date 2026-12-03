package dev.omalauncher.chat

import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import dev.omalauncher.ChatActivity
import dev.omalauncher.R

private const val TAG = "chat-face"

/**
 * Fork: what chats look like in Android's notifications: conversations with Claude, as a messenger's, with the chat's
 * name on top. Android puts the launcher's name on any other kind, and no app can change that.
 */
internal class ChatFace(
    private val context: Context,
) {
    private val picture by lazy { context.assets.open("icons/agent-claude.png").use(BitmapFactory::decodeStream) }

    /** Its color to the edges: Android cuts it to its own shape, and shows the middle two thirds. */
    val avatar: Bitmap by lazy {
        Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawColor(picture.getPixel(picture.width / 2, picture.height / 20))
            val edge = SIZE / 6
            canvas.drawBitmap(picture, null, Rect(edge, edge, SIZE - edge, SIZE - edge), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    /** Its star alone: of a small icon Android takes only where it's drawn. */
    val mark: Bitmap by lazy {
        val w = picture.width
        val h = picture.height
        val dots = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        val ground = Color.blue(picture.getPixel(w / 2, h / 20))
        for (i in dots.indices) dots[i] = Color.argb(if (Color.alpha(dots[i]) < 255) 0 else ((Color.blue(dots[i]) - ground) * 255 / (255 - ground)).coerceIn(0, 255), 255, 255, 255)
        val star = Bitmap.createBitmap(dots, w, h, Bitmap.Config.ARGB_8888)
        // It takes up the middle of the picture.
        val edge = w / 6
        Bitmap.createScaledBitmap(Bitmap.createBitmap(star, edge, edge, w - 2 * edge, h - 2 * edge), MARK, MARK, true)
    }

    val claude: Person by lazy { Person.Builder().setName("Claude").setKey("claude").setIcon(Icon.createWithAdaptiveBitmap(avatar)).build() }

    val user: Person by lazy { Person.Builder().setName(context.getString(R.string.chat_you)).setKey("user").build() }

    private val published = HashMap<String, String>()

    /** Android takes a notification for a conversation's only when there's a shortcut to that. */
    fun publish(
        id: String,
        title: String,
    ) {
        if (Build.VERSION.SDK_INT < 30 || published[id] == title) return
        runCatching {
            context.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(
                ShortcutInfo
                    .Builder(context, id)
                    .setShortLabel(title)
                    .setLongLived(true)
                    .setPerson(claude)
                    .setIcon(Icon.createWithAdaptiveBitmap(avatar))
                    .setIntent(ChatActivity.intent(context, id).setAction(Intent.ACTION_VIEW))
                    .build(),
            )
            published[id] = title
        }.onFailure { Log.w(TAG, "can't make a shortcut to the chat", it) }
    }

    fun forget(id: String) {
        published -= id
        if (Build.VERSION.SDK_INT >= 30) runCatching { context.getSystemService(ShortcutManager::class.java).removeLongLivedShortcuts(listOf(id)) }
    }

    private companion object {
        const val SIZE = 324
        const val MARK = 96
    }
}
