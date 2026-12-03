package dev.omalauncher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
            draw()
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

    fun press(words: String) {
        var node: SemanticsNode? = find(words).firstOrNull() ?: throw AssertionError("no \"$words\"")
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        assertTrue("\"$words\" isn't pressed", node?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
        pass()
    }

    /** As a keyboard does: at once, where the cursor is. */
    fun type(words: String) {
        val field = nodes().lastOrNull { it.config.getOrNull(SemanticsActions.InsertTextAtCursor) != null } ?: throw AssertionError("no field")
        assertTrue(field.config.getOrNull(SemanticsActions.InsertTextAtCursor)!!.action!!.invoke(AnnotatedString(words)))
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
    fun scroll(by: Float) {
        val list = nodes().filter { it.config.getOrNull(SemanticsActions.ScrollBy) != null && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }.maxBy { it.size.height }
        val back = list.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)!!.reverseScrolling
        list.config.getOrNull(SemanticsActions.ScrollBy)!!.action!!.invoke(0f, if (back) by else -by)
        pass(40)
    }

    fun picture(name: String) {
        val picture = draw()
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("shot $name")
    }

    override fun close() {
        runCatching { last = Last(draw(), nodes().filter { it.boundsInWindow.height > 0 }.flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }) }
        screen.pause().stop().destroy()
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
