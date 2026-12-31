// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FallenTest {
    private val store = Memory()
    private fun start(ago: Long = 1_000) = Fallen(store, System.currentTimeMillis() - ago)

    @Test
    fun `two falls right after the start ask before the third`() {
        assertNull(start().last)
        start().note(IllegalStateException("one"), "0.1", "Android 16")
        assertFalse(start().again)
        start().note(IllegalStateException("two"), "0.1", "Android 16")
        assertTrue(start().again)
        start().forget()
        assertFalse(start().again)
    }

    @Test
    fun `an app that ran for a while before is only told about`() {
        repeat(2) { start(ago = 60_000).note(IllegalStateException(), "0.1", "Android 16") }
        assertFalse(start().again)
        assertTrue(start().last != null)
    }

    @Test
    fun `falls of yesterday do not count`() {
        repeat(2) { start().note(IllegalStateException(), "0.1", "Android 16") }
        assertFalse(Fallen(store, System.currentTimeMillis() + 24 * 3_600_000L).again)
    }

    @Test
    fun `the report says where, never what`() {
        start().note(IllegalStateException("my secret words", RuntimeException("more of them")), "0.1", "Android 16, Pixel")
        val report = Fallen.report(start().last!!)
        assertFalse("secret" in report || "more of them" in report)
        assertTrue("IllegalStateException" in report && "FallenTest" in report && "caused by" in report && "Pixel" in report)
        assertEquals(1, store.all.size)
    }
}
