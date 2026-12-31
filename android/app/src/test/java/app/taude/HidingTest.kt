// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.ui.Hiding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pixels and blur promise that what is under them can't be brought back. */
class HidingTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun tonesOf(ink: (Int, Int) -> Boolean) =
        Hiding.tones(20, 20, 180, 44, 200, 60) { x, y -> if (x in 20 until 180 && y in 20 until 44 && ink(x, y)) black else white }

    @Test
    fun `two texts with as much ink give the same cover, cell for cell`() {
        val one = tonesOf { x, _ -> x % 2 == 0 }
        val two = tonesOf { x, y -> (x + y) % 2 == 0 }
        assertEquals(one, two)
        assertArrayEquals(Hiding.cells(160, 24, one, 7).colors, Hiding.cells(160, 24, two, 7).colors)
    }

    @Test
    fun `another stroke mixes them another way`() {
        val tones = tonesOf { x, _ -> x % 2 == 0 }
        assertFalse(Hiding.cells(160, 24, tones, 7).colors.contentEquals(Hiding.cells(160, 24, tones, 8).colors))
    }

    @Test
    fun `a plain page still shows that something is hidden`() {
        val (base, other) = tonesOf { _, _ -> false }
        assertEquals(white, base)
        assertTrue((base and 0xFF) - (other and 0xFF) >= 60)
    }

    @Test
    fun `nothing is see-through, and small and large boxes work`() {
        for ((wide, tall) in listOf(3 to 3, 160 to 24, 2048 to 1500)) {
            val cells = Hiding.cells(wide, tall, white to black, 1)
            assertEquals(cells.columns * cells.rows, cells.colors.size)
            assertTrue(cells.colors.all { it ushr 24 == 0xFF })
        }
        assertEquals(white, Hiding.tones(0, 0, 2000, 1500, 2000, 1500) { _, _ -> white }.first)
    }
}
