package dev.omalauncher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.ActionMode
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.io.Closeable
import java.time.Duration

/** Fork: a screen that stays while things happen in it, and is asked where its words are. See [ChatShots]. */
internal class LiveScreen(
    private val context: Context,
    private val out: File,
) : Closeable {
    private lateinit var screen: ActivityController<ComponentActivity>
    private val view: View get() = screen.get().window.decorView

    fun show(
        /** In dp, as much as it takes of the screen's bottom. */
        keyboard: Int = 0,
        content: @Composable () -> Unit,
    ) {
        shadowOf(context.packageManager).addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        screen = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        WindowCompat.setDecorFitsSystemWindows(screen.get().window, false)
        screen.get().setContent { content() }
        val density = context.resources.displayMetrics.density
        val bars =
            WindowInsetsCompat
                .Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (60 * density).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * density).toInt()))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboard * density).toInt()))
                .build()
        repeat(3) {
            pass(5)
            view.dispatchApplyWindowInsets(bars.toWindowInsets()!!)
        }
        pass()
    }

    fun pass(times: Int = 25) {
        repeat(times) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            Thread.sleep(3)
            // Where things are is only told when they're drawn.
            view.draw(Canvas(frame()))
        }
    }

    private var drawn: Bitmap? = null

    /** The same for each frame: pictures aren't in Java's memory, so it lets them pile up till the server has none left. */
    private fun frame(): Bitmap {
        val w = view.width.coerceAtLeast(1)
        val h = view.height.coerceAtLeast(1)
        return drawn?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            drawn?.recycle()
            drawn = it
        }
    }

    private fun draw() = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun root(of: View = view): RootForTest? = of as? RootForTest ?: (of as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { root(g.getChildAt(it)) } }

    private fun nodes(): List<SemanticsNode> = root()!!.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)

    private fun find(words: String) =
        nodes().filter { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { words in it.text } || node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { words in it } ||
                node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().contains(words)
        }

    /** Where the place with these words begins, from the window's top. */
    fun y(words: String): Float = find(words).firstOrNull()?.positionInWindow?.y ?: throw AssertionError("no \"$words\"")

    /** The same from its left. */
    fun x(words: String): Float = find(words).firstOrNull()?.positionInWindow?.x ?: throw AssertionError("no \"$words\"")

    /** Written there, not only said to TalkBack. */
    fun says(words: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == words } }

    /** What TalkBack finds there: what's hidden from it is still among [nodes]. */
    fun tells(words: String) =
        root()!!.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { words in it.text } || n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { words in it } }

    /** On the screen or past its edge. */
    fun has(words: String) = find(words).isNotEmpty()

    /** The end of it is on the screen, over what's typed in. */
    fun sees(words: String) = find(words).any { it.boundsInWindow.height > 0 }

    /** With a picture of how it is when it's not so. */
    fun shows(words: String) {
        if (sees(words)) return
        picture("129-lost")
        throw AssertionError("\"$words\" isn't in sight: " + find(words).map { "${it.positionInWindow} ${it.size} ${it.boundsInWindow}" })
    }

    fun press(
        words: String,
        last: Boolean = false,
        /** Few, to see what comes of it on its way. */
        frames: Int = 25,
    ) {
        val named = find(words).let { if (last) it.reversed() else it }.ifEmpty { throw AssertionError("no \"$words\"") }
        // A sheet's title may say the same as its button.
        val node = named.firstNotNullOfOrNull { one -> generateSequence(one) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null } }
        assertTrue("\"$words\" isn't pressed", node?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
        pass(frames)
    }

    /** The menu over chosen words. */
    private var menu: ActionMode? = null

    /** Keeps a finger on the first word there, as one does to choose it; what the menu then offers. */
    fun choose(words: String): List<String> {
        val text = find(words).first { it.boundsInWindow.height > 0 }.boundsInWindow
        val window = screen.get().window
        val usual = window.callback
        window.callback =
            object : Window.Callback by usual {
                override fun onActionModeStarted(mode: ActionMode?) {
                    menu = mode
                    usual.onActionModeStarted(mode)
                }
            }
        val density = context.resources.displayMetrics.density
        val down = SystemClock.uptimeMillis()

        fun send(action: Int) =
            MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, text.left + 14 * density, text.top + 10 * density, 0).let {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        send(MotionEvent.ACTION_DOWN)
        // Chosen, the word is on another color; how long that takes isn't the same each time.
        val (atX, atY) = (text.left + 4 * density).toInt() to (text.top + 3 * density).toInt()
        pass(1)
        val before = frame().getPixel(atX, atY)
        for (n in 1..200) if (frame().getPixel(atX, atY) == before) pass(1)
        send(MotionEvent.ACTION_UP)
        pass()
        window.callback = usual
        val shown = menu?.menu ?: return emptyList()
        return (0 until shown.size()).map { shown.getItem(it).title.toString() }
    }

    fun pick(title: String) {
        val shown = menu!!.menu
        val one = (0 until shown.size()).map(shown::getItem).first { it.title.toString() == title }
        assertTrue("\"$title\" does nothing", shown.performIdentifierAction(one.itemId, 0))
        menu = null
        pass()
    }

    /** Pulls what has these words to the left, by so much of the screen. */
    fun pull(
        words: String,
        by: Float,
        /** While the finger is still there. */
        during: () -> Unit = {},
    ) {
        val place = find(words).first { it.boundsInWindow.height > 0 }.boundsInWindow
        drag(place.center.x / view.width, (place.top + 12) / view.height, byX = -by, during = during)
        pass()
    }

    /** By a finger on its middle: what lies over it would get it instead. */
    fun touch(words: String) {
        val at = find(words).first().boundsInWindow.center
        val began = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
            pass(4)
        }
        pass()
    }

    /** Keeps a finger on it. */
    fun hold(words: String) {
        val one = find(words).flatMap { generateSequence(it) { n -> n.parent } }.firstOrNull { SemanticsActions.OnLongClick in it.config } ?: throw AssertionError("can't hold \"$words\"")
        one.config[SemanticsActions.OnLongClick].action!!.invoke()
        pass()
    }

    /** By a finger, in parts of the screen; nowhere is a touch. */
    fun drag(
        x: Float,
        y: Float,
        byX: Float = 0f,
        byY: Float = 0f,
        during: () -> Unit = {},
    ) {
        val down = SystemClock.uptimeMillis()

        fun send(
            action: Int,
            part: Float,
        ) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, view.width * (x + byX * part), view.height * (y + byY * part), 0).let {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0f)
        if (byX != 0f || byY != 0f) {
            for (i in 1..12) {
                pass(1)
                send(MotionEvent.ACTION_MOVE, i / 12f)
            }
        }
        pass(1)
        during()
        send(MotionEvent.ACTION_UP, 1f)
        pass(2)
    }

    /** As a keyboard does: at once, where the cursor is. */
    fun type(words: String) {
        val field = nodes().lastOrNull { it.config.getOrNull(SemanticsActions.InsertTextAtCursor) != null } ?: throw AssertionError("no field")
        assertTrue(field.config.getOrNull(SemanticsActions.InsertTextAtCursor)!!.action!!.invoke(AnnotatedString(words)))
        pass()
    }

    /** The last field holds these words alone, as after selecting all and typing; "" empties it. */
    fun replace(words: String) {
        val field = nodes().lastOrNull { it.config.getOrNull(SemanticsActions.SetText) != null } ?: throw AssertionError("no field")
        assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(words)))
        pass()
    }

    /** All that can be pressed has a name. */
    fun nameless() =
        root()!!.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).filter { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null && node.config.getOrNull(SemanticsActions.SetText) == null && node.boundsInWindow.height > 0 &&
                // A link in a text is that text's to TalkBack.
                node.config.none { it.key.name == "LinkTestMarker" } &&
                node.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() && node.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty()
        }.map { "${it.boundsInWindow} ${it.config}" }

    /** Back to what was before, by so many pixels. */
    fun scroll(
        by: Float,
        /** What lies over the rest, rather than the highest. */
        over: Boolean = false,
    ) {
        val list = nodes().filter { it.config.getOrNull(SemanticsActions.ScrollBy) != null && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }.let { all -> if (over) all.last() else all.maxBy { it.size.height } }
        val back = list.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)!!.reverseScrolling
        list.config.getOrNull(SemanticsActions.ScrollBy)!!.action!!.invoke(0f, if (back) by else -by)
        pass(40)
    }

    /** As by the phone's own gesture. */
    fun back() {
        screen.get().onBackPressedDispatcher.onBackPressed()
        pass()
    }

    /** The phone's back gesture from the left edge, held at [far] of its way; [goes]: let go there, or taken back. */
    fun backHeld(
        far: Float,
        goes: Boolean,
        during: () -> Unit,
    ) {
        val by = screen.get().onBackPressedDispatcher

        fun at(part: Float) = BackEventCompat(view.width * 0.4f * part, view.height * (0.4f + 0.2f * part), part, BackEventCompat.EDGE_LEFT)
        by.dispatchOnBackStarted(at(0f))
        for (i in 1..8) {
            by.dispatchOnBackProgressed(at(far * i / 8))
            pass(1)
        }
        during()
        if (goes) by.onBackPressed() else by.dispatchOnBackCancelled()
        pass(1)
    }

    /** How something moves: so many moments of it side by side, [each] frames of 32 ms apart. */
    fun film(
        name: String,
        count: Int = 8,
        each: Int = 1,
    ) {
        val wide = view.width * 0.42f
        val whole = Bitmap.createBitmap(((wide + 8) * count).toInt(), (view.height * 0.42f).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(whole)
        for (i in 0 until count) {
            val one = draw()
            canvas.drawBitmap(one, null, android.graphics.RectF((wide + 8) * i, 0f, (wide + 8) * i + wide, whole.height.toFloat()), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            one.recycle()
            pass(each)
        }
        File(out, "$name.png").outputStream().use { whole.compress(Bitmap.CompressFormat.PNG, 100, it) }
        whole.recycle()
        println("shot $name")
    }

    fun picture(name: String) {
        val picture = draw()
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        picture.recycle()
        println("shot $name")
    }

    override fun close() {
        runCatching { last = Last(draw(), nodes().filter { it.boundsInWindow.height > 0 }.flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }) }
        screen.pause().stop().destroy()
        drawn?.recycle()
        drawn = null
    }

    /** What was on a screen as it went: when a check fails, that's mostly enough to see why. */
    class Last(
        private val picture: Bitmap,
        private val words: List<String>,
    ) {
        fun keep(
            out: File,
            name: String,
        ): String {
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return "\n  in sight ($name.png): " + words.joinToString(" | ") { it.take(60).replace('\n', ' ') }
        }
    }

    companion object {
        var last: Last? = null
    }
}
