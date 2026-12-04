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
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import android.util.LruCache
import dev.omalauncher.ChatActivity
import dev.omalauncher.R

private const val TAG = "chat-face"

/**
 * Fork: what chats look like in Android's notifications: conversations with Claude, as a messenger's, with the chat's
 * name on top. Android puts the launcher's name on any other kind, and no app can change that.
 */
internal class ChatFace(
    private val context: Context,
    private val whoOf: (String?) -> ChatWho,
) {
    private val picture by lazy { context.assets.open("icons/agent-claude.png").use(BitmapFactory::decodeStream) }

    /** Claude's, for a chat without a letter. Its color to the edges: Android cuts it to its own shape, and shows the middle two thirds. */
    private val star: Bitmap by lazy {
        Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawColor(picture.getPixel(picture.width / 2, picture.height / 20))
            val edge = SIZE / 6
            canvas.drawBitmap(picture, null, Rect(edge, edge, SIZE - edge, SIZE - edge), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private val avatars = LruCache<String, Bitmap>(8)

    /** The first letter of the chat's name on a color of its own, as people without a picture have in a messenger; the app's badge on it is Claude's star. */
    fun avatar(
        id: String?,
        title: String,
    ): Bitmap {
        val at = title.indices.firstOrNull { Character.isLetterOrDigit(title.codePointAt(it)) }
        if (id == null || at == null) return star
        val letter = String(Character.toChars(title.codePointAt(at))).uppercase()
        val color = COLORS[Math.floorMod(id.hashCode(), COLORS.size)]
        return avatars["$letter$color"] ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawColor(color)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.WHITE
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.textSize = SIZE * 0.36f
            // By what's drawn of it, not by its line: a letter sits in the very middle.
            val drawn = Rect().also { r -> paint.getTextBounds(letter, 0, letter.length, r) }
            canvas.drawText(letter, SIZE / 2f - drawn.exactCenterX(), SIZE / 2f - drawn.exactCenterY(), paint)
            avatars.put("$letter$color", it)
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

    /** Who says it in the chat with [avatar]. */
    fun claude(
        avatar: Bitmap,
        id: String?,
    ): Person = whoOf(id).let { Person.Builder().setName(it.title).setKey(it.name.lowercase()) }.setIcon(Icon.createWithAdaptiveBitmap(avatar)).build()

    val user: Person by lazy { Person.Builder().setName(context.getString(R.string.chat_you)).setKey("user").build() }

    private val published = HashMap<String, String>()

    /** Android takes a notification for a conversation's only when there's a shortcut to that. */
    fun publish(
        id: String,
        title: String,
    ) {
        if (Build.VERSION.SDK_INT < 30 || published[id] == title) return
        val avatar = avatar(id, title)
        runCatching {
            context.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(
                ShortcutInfo
                    .Builder(context, id)
                    .setShortLabel(title)
                    .setLongLived(true)
                    .setPerson(claude(avatar, id))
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

        /** White is at least 6:1 on each. */
        val COLORS = intArrayOf(0xFF9C4146.toInt(), 0xFF8B5000.toInt(), 0xFF5D6300.toInt(), 0xFF386A20.toInt(), 0xFF006A6A.toInt(), 0xFF00639B.toInt(), 0xFF5456A9.toInt(), 0xFF7D4E9C.toInt(), 0xFF9A4070.toInt())
    }
}
