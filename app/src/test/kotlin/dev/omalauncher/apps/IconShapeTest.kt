package dev.omalauncher.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class IconShapeTest {
    private val sizes = listOf(52, 104, 130, 156)

    /** A square with corners rounded by [round] of its side, in the middle of the picture with [margin] of it clear. */
    private fun rounded(
        size: Int,
        margin: Double,
        round: Double,
        shiftY: Double = 0.0,
    ) = IconShape.unround(size) { x, y ->
        val half = size * (0.5 - margin)
        val r = half * 2 * round
        val dx = max(0.0, abs(x + 0.5 - size / 2.0) - (half - r))
        val dy = max(0.0, abs(y + 0.5 - size / 2.0 - size * shiftY) - (half - r))
        if (hypot(dx, dy) <= max(r, 0.001)) 255 else 0
    }

    @Test
    fun squaresAreFoundWithAndWithoutMargins() {
        for (size in sizes) {
            for (margin in listOf(0.0, 0.06, 0.13)) {
                for (round in listOf(0.0, 0.05, 0.2, 0.3, 0.38)) assertEquals("$size $margin $round", false, rounded(size, margin, round)?.free)
            }
        }
    }

    @Test
    fun circlesAreLeftAlone() {
        for (size in sizes) for (margin in listOf(0.0, 0.04, 0.08, 0.13)) assertNull("$size $margin", rounded(size, margin, 0.5))
    }

    @Test
    fun theBoxIsTheShapesOwn() {
        val box = rounded(100, 0.1, 0.1, shiftY = 0.03)!!
        assertEquals(80, box.side)
        assertEquals(52.5f, box.centerY, 0.6f)
    }

    @Test
    fun freeShapesAreToldFromSquares() {
        assertNull(IconShape.unround(100) { _, _ -> 0 })
        // A wide logo, a tall card and a plus.
        assertEquals(true, IconShape.unround(100) { _, y -> if (y in 35..65) 255 else 0 }?.free)
        assertEquals(true, IconShape.unround(100) { x, _ -> if (x in 20..80) 255 else 0 }?.free)
        assertEquals(true, IconShape.unround(100) { x, y -> if (x in 40..60 || y in 40..60) 255 else 0 }?.free)
    }

    
    fun aRoundIconMayHaveANotch() {
        assertNull(IconShape.unround(100) { x, y -> if (hypot(x - 49.5, y - 49.5) <= 50 && !(x > 78 && y > 78)) 255 else 0 })
    }
}
