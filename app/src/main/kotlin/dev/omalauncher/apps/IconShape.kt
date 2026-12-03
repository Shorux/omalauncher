package dev.omalauncher.apps

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fork: finds icons that aren't round, so they can sit on a disc. It looks at the shape itself, wherever it lies in the
 * picture: many square icons have clear margins around them, and the picture's own corners say nothing.
 */
internal object IconShape {
    /** The drawn part of a picture: its middle and longer side, and whether it's a [free] shape (a glyph, a logo) rather than a square. */
    class Box(
        val centerX: Float,
        val centerY: Float,
        val side: Int,
        val free: Boolean,
    )

    /**
     * The box of an icon that isn't round, null for a round one and an empty picture. A circle reaches half its side from
     * its middle; a square, or one rounded by up to two fifths of its side, goes further toward its corners; a free shape
     * leaves much of the circle around it clear.
     */
    fun unround(
        size: Int,
        alpha: (x: Int, y: Int) -> Int,
    ): Box? {
        var left = size
        var top = size
        var right = -1
        var bottom = -1
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (alpha(x, y) <= SOLID) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        val width = right - left + 1
        val height = bottom - top + 1
        val side = maxOf(width, height)
        if (right < 0 || side < size / 8) return null
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        // Along the diagonals, a little past where a circle of this size ends.
        val reach = side * 0.535f * 0.7071f
        val corners =
            listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1).count { (dx, dy) ->
                val x = (cx + dx * reach).roundToInt()
                val y = (cy + dy * reach).roundToInt()
                x in 0 until size && y in 0 until size && alpha(x, y) > SOLID
            }
        if (corners >= 3 && abs(width - height) <= side * 0.08f) return Box(cx, cy, side, free = false)
        // Just inside the circle around it, all the way round; round icons may have a notch or a badge there.
        val filled =
            (0 until RING).count { i ->
                val turn = 2 * PI * i / RING
                val x = (cx + cos(turn) * side * 0.45).roundToInt()
                val y = (cy + sin(turn) * side * 0.45).roundToInt()
                x in 0 until size && y in 0 until size && alpha(x, y) > SOLID
            }
        return if (filled < RING * 0.8f) Box(cx, cy, side, free = true) else null
    }

    private const val SOLID = 128
    private const val RING = 48
}
