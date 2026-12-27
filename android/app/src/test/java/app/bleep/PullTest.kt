// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Pull
import app.bleep.line.Line
import app.bleep.ui.Icons
import app.bleep.ui.pullFix
import app.bleep.ui.pullSign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PullTest {
    private fun pull(said: String) = Line.json.decodeFromString<Pull>("""{"number":7,"repository":"ada/shop","base":"main",$said}""")

    @Test
    fun `each way it can stand has its own sign`() {
        assertSame(Icons.PullRequest, pullSign(pull(""""state":"open","checks":"failed"""")))
        assertSame(Icons.PullDraft, pullSign(pull(""""state":"draft"""")))
        assertSame(Icons.PullClosed, pullSign(pull(""""state":"closed"""")))
        assertSame(Icons.Merge, pullSign(pull(""""state":"merged"""")))
        assertSame(Icons.Conflict, pullSign(pull(""""state":"open","conflicts":true""")))
    }

    @Test
    fun `only one that is open and in trouble is given to the model`() {
        assertTrue(pullFix(pull(""""state":"open","checks":"failed""""))!!.startsWith("The checks of pull request #7 in ada/shop failed."))
        assertTrue("Bring main into this branch" in pullFix(pull(""""state":"draft","checks":"failed","conflicts":true"""))!!)
        for (said in listOf(""""state":"open"""", """"state":"open","checks":"running"""", """"state":"merged","checks":"failed"""")) assertNull(said, pullFix(pull(said)))
        assertEquals(false, pull(""""state":"open"""").conflicts)
    }
}
