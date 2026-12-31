// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.ui.MascotFrames
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotTest {
    private val frames = File("src/main/res/raw/mascot.bin").inputStream().use(MascotFrames::read)

    @Test
    fun `both sides know every act the app asks for`() {
        for (name in listOf("idle", "work", "think", "done", "oops", "sleep", "nap", "fly", "flip", "wake", "call", "heard", "lost")) {
            val act = frames.act(name)
            if (name != "idle") assertTrue(name, act !== frames.act("idle"))
            assertEquals(name, act.good.size, act.evil.size)
            assertTrue(name, act.still < act.good.size)
            for (one in act.good + act.evil) {
                val count = one.size / 5
                assertTrue(name, count > 10)
                for (i in 0 until count) {
                    assertTrue(name, one[i] in 1..31)
                    assertTrue(name, one[count + i] + one[3 * count + i] <= 96 && one[2 * count + i] + one[4 * count + i] <= 64)
                }
            }
        }
    }
}
