package dev.omalauncher

import android.widget.Magnifier
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Fork: there's no screen here to enlarge a part of, and the real one fails at that while words are chosen. */
@Implements(Magnifier::class)
class NoMagnifier {
    @Implementation
    fun show(
        x: Float,
        y: Float,
    ) = Unit

    @Implementation
    fun show(
        x: Float,
        y: Float,
        atX: Float,
        atY: Float,
    ) = Unit

    @Implementation
    fun update() = Unit

    @Implementation
    fun dismiss() = Unit
}
