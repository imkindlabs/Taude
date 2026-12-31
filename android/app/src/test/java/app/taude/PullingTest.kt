// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.ui.Pull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PullingTest {
    @Test fun aPageFollowsTheFingerMoreAndMoreSlowlyAndSaysOnceWhenItIsFarEnough() {
        val pull = Pull()
        var ticks = 0
        val steps = List(60) { val before = pull.by; assertEquals(10f, pull.drag(10f, 200f) { ticks++ }); pull.by - before }
        assertTrue(steps.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(1, ticks)
        assertEquals(1f, pull.built(200f))
        repeat(200) { pull.drag(50f, 200f) { ticks++ } }
        assertTrue(pull.by <= 320f)
        assertEquals(1, ticks)
    }

    @Test fun pushingItBackIsOneToOneAndLeavesTheRestToThePage() {
        val pull = Pull()
        pull.drag(100f, 200f) {}
        val down = pull.by
        assertEquals(-10f, pull.drag(-10f, 200f) {})
        assertEquals(down - 10f, pull.by)
        assertEquals(-(down - 10f), pull.drag(-500f, 200f) {})
        assertEquals(0f, pull.by)
        assertEquals(0f, pull.drag(-5f, 200f) {}, 0f)
    }

    @Test fun anAnswerShowsWhenACallHasReachedTheComputer() {
        assertEquals(1_000L, Pull.shownAt(30))
        assertEquals(1_000L, Pull.shownAt(1_000))
        assertEquals(2_250L, Pull.shownAt(1_001))
        for (took in 0L..9_000L step 7) assertTrue(Pull.shownAt(took) - took in 0..1_250)
    }
}
