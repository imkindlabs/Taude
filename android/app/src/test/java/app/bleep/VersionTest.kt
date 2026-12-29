// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.Age
import app.bleep.data.ageOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test fun whichOfTwoIsOlder() {
        // The same pairs as on the computer (studio/backend/tests/test_computers_ssh.py).
        assertEquals(Age.SAME, ageOf("0.1.0", "0.1.0"))
        assertEquals(Age.SAME, ageOf("0.1", "0.1.0"))
        assertEquals(Age.OLDER, ageOf("0.1.0", "0.2.0"))
        assertEquals(Age.NEWER, ageOf("0.10.0", "0.9.9"))
        assertEquals(Age.SAME, ageOf("1.0.0-beta", "1.0.0"))
        assertEquals(Age.OLDER, ageOf("", "0.1.0"))
        assertEquals(Age.NEWER, ageOf("0.1.0", ""))
        assertEquals(Age.OLDER, ageOf("1", "1.0.1"))
        assertEquals(Age.SAME, ageOf("", ""))
    }

    @Test fun theAppIsBuiltWithTheNumberOfTheComputerSide() {
        assertTrue(BuildConfig.VERSION_NAME, Regex("""\d+\.\d+\.\d+""").matches(BuildConfig.VERSION_NAME))
        val (major, minor, patch) = BuildConfig.VERSION_NAME.split('.').map { it.toInt() }
        assertEquals(major * 10_000 + minor * 100 + patch, BuildConfig.VERSION_CODE)
    }
}
