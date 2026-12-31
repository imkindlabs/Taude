// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Tabs
import app.taude.ui.SIGNS
import app.taude.ui.springBack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MovingSignsTest {
    @Test
    fun `every tab has a sign that can fill`() {
        for (tab in Tabs.ALL + Tabs.ALONE) assertTrue(tab, SIGNS.getValue(tab).run { line.isNotEmpty() && solid.isNotEmpty() && cut.isNotEmpty() })
    }

    @Test
    fun `a part that is let go comes to rest, a little beyond it on the way`() {
        assertEquals(1f, springBack(-0.1f), 0f)
        assertEquals(1f, springBack(0f), 0f)
        val way = (0..75).map { springBack(it / 100f) }
        assertTrue(way.min() in -0.2f..-0.05f)
        assertEquals(0f, way.last(), 0.002f)
    }
}
