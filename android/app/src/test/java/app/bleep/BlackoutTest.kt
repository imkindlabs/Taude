// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.ui.covered
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackoutTest {
    @Test
    fun `lines are covered from the top down, and all of them by the end`() {
        for (down in listOf(-0.2f, 0f, 0.5f, 1f, 1.4f)) {
            assertEquals(0f, covered(0f, down), 0f)
            assertEquals(1f, covered(1f, down), 0.001f)
        }
        val half = (0..10).map { covered(0.5f, it / 10f) }
        assertEquals(half.sortedDescending(), half)
        assertTrue(half.first() > 0.8f && half.last() < 0.2f)
    }
}
