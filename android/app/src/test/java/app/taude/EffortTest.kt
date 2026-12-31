// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
package app.taude

import app.taude.data.standsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EffortTest {
    private val own = listOf("off", "low", "high", "xhigh")
    private val three = listOf("off", "low", "medium", "high")

    @Test
    fun `nothing chosen is where the model stands by itself, never its highest`() {
        assertEquals("high", standsAt(null, own, "high"))
        assertEquals("high", standsAt(null, own, null))
        assertEquals("medium", standsAt(null, three, null))
        assertEquals("low", standsAt(null, listOf("low"), null))
        assertNull(standsAt("high", emptyList(), "high"))
    }

    @Test
    fun `a level the model lacks is fitted as the computer does it`() {
        assertEquals("high", standsAt("medium", own, "high"))
        assertEquals("low", standsAt("medium", own, null))
        assertEquals("low", standsAt("low", own, "high"))
        assertEquals("high", standsAt("max", three, null))
        assertEquals("max", standsAt("xhigh", listOf("high", "max"), null))
        assertEquals("high", standsAt("low", listOf("off", "high"), null))
        assertEquals("low", standsAt("off", listOf("low", "high"), "high"))
    }
}
