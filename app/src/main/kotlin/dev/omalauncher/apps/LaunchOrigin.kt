package dev.omalauncher.apps

import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.lang.ref.WeakReference

/**
 * Where the last tap on home was, so an app opens growing out of the icon that was tapped, as a stock launcher's do.
 * MainActivity records every touch; [options] and [bounds] turn the latest one, if it was recent, into the launch
 * animation and the source bounds Android passes on to the app (its splash screen grows from there too).
 */
object LaunchOrigin {
    private var view: WeakReference<View>? = null
    private var x = 0
    private var y = 0
    private var at = 0L

    // The tapped icon's own rectangle, when the tile knows it; else a square around the touch.
    private var icon: Rect? = null
    private var iconAt = 0L

    /** A tap older than this didn't open the app (a voice command, a script): open it the system's default way. */
    private const val FRESH_MS = 2_000L

    fun record(root: View, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_UP) return
        view = WeakReference(root)
        x = event.rawX.toInt()
        y = event.rawY.toInt()
        at = SystemClock.uptimeMillis()
    }

    /** The tile [left], [top], [right], [bottom] (window pixels) is about to open an app: it grows from the icon in it. */
    fun mark(left: Float, top: Float, right: Float, bottom: Float) {
        val side = minOf(right - left, bottom - top) * 0.72f
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2
        icon = Rect((cx - side / 2).toInt(), (cy - side / 2).toInt(), (cx + side / 2).toInt(), (cy + side / 2).toInt())
        iconAt = SystemClock.uptimeMillis()
    }

    /** The icon's rectangle if a tile marked it after the last touch, else a square around the touch. */
    private fun origin(v: View): Rect {
        val mine = icon
        if (mine != null && iconAt >= at) return mine
        val h = half(v)
        return Rect(x - h, y - h, x + h, y + h)
    }

    /** Sends the soft keyboard away at once, straight through Android: the drawer closing doesn't wait for the prompt bar to let go. */
    fun hideKeyboard() {
        val v = view?.get() ?: return
        if (android.os.Build.VERSION.SDK_INT >= 30) v.windowInsetsController?.hide(android.view.WindowInsets.Type.ime())
        v.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun fresh(): View? = view?.get()?.takeIf { SystemClock.uptimeMillis() - at < FRESH_MS && it.isAttachedToWindow }

    /** About an icon's size around the tap, in pixels. */
    private fun half(v: View) = (28 * v.resources.displayMetrics.density).toInt()

    /** The tapped icon's rectangle on screen, roughly; null without a recent tap. */
    fun bounds(): Rect? {
        val v = fresh() ?: return null
        return origin(v)
    }

    /** The app's window scales up from the tapped icon; null without a recent tap, for the system's own animation. */
    fun options(): Bundle? {
        val v = fresh() ?: return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val r = origin(v)
        return ActivityOptions.makeScaleUpAnimation(v, r.left - loc[0], r.top - loc[1], r.width(), r.height()).toBundle()
    }
}
