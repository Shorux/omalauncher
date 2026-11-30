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

    /** A tap older than this didn't open the app (a voice command, a script): open it the system's default way. */
    private const val FRESH_MS = 2_000L

    fun record(root: View, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_UP) return
        view = WeakReference(root)
        x = event.rawX.toInt()
        y = event.rawY.toInt()
        at = SystemClock.uptimeMillis()
    }

    private fun fresh(): View? = view?.get()?.takeIf { SystemClock.uptimeMillis() - at < FRESH_MS && it.isAttachedToWindow }

    /** About an icon's size around the tap, in pixels. */
    private fun half(v: View) = (28 * v.resources.displayMetrics.density).toInt()

    /** The tapped icon's rectangle on screen, roughly; null without a recent tap. */
    fun bounds(): Rect? {
        val v = fresh() ?: return null
        val h = half(v)
        return Rect(x - h, y - h, x + h, y + h)
    }

    /** The app's window scales up from the tapped icon; null without a recent tap, for the system's own animation. */
    fun options(): Bundle? {
        val v = fresh() ?: return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val h = half(v)
        return ActivityOptions.makeScaleUpAnimation(v, x - loc[0] - h, y - loc[1] - h, 2 * h, 2 * h).toBundle()
    }
}
