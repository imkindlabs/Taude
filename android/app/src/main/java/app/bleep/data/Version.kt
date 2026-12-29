// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.data

/** What the Bleep on the computer is to this app. The computer compares the same way (`studio/backend/utils/bleep_version.py`). */
enum class Age { OLDER, SAME, NEWER }

private val number = Regex("""\d{1,9}(\.\d{1,9}){0,3}""")

/** The first ones did not say which they are, so nothing is older than any number. */
private fun parts(version: String): List<Int> = number.matchAt(version, 0)?.value.orEmpty().split('.').mapNotNull { it.toIntOrNull() }.dropLastWhile { it == 0 }

fun ageOf(there: String, here: String): Age {
    val (theirs, ours) = parts(there) to parts(here)
    for (at in 0 until maxOf(theirs.size, ours.size)) {
        val step = theirs.getOrElse(at) { -1 }.compareTo(ours.getOrElse(at) { -1 })
        if (step != 0) return if (step < 0) Age.OLDER else Age.NEWER
    }
    return Age.SAME
}
