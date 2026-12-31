// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.text

import kotlin.math.sqrt

/**
 * Turns a recording into words while it still grows. Speech models hear a stretch better as a whole, so the
 * stretch since the last pause is heard again and again, and what lies before that pause is settled. That
 * way a long recording costs no more at its end than at its start.
 *
 * Sound is 16 bit, one channel, [rate] values a second. It always gets the whole recording so far.
 */
class LiveWords(private val rate: Int, private val hear: suspend (ByteArray) -> String) {
    private val second = rate * 2
    private var settled = ""
    private var latest = ""
    /** Where the stretch that is still open begins. */
    private var from = 0

    /** Up to where the recording has been heard. */
    @Volatile var heard = 0
        private set

    val words get() = join(settled, latest)

    suspend fun look(sound: ByteArray) {
        val open = sound.copyOfRange(from, sound.size)
        if (!loud(open)) {
            // Models make up words for silence, so it is never sent. A little stays, for the start of a word.
            if (open.size > second) from = even(sound.size - second / 2)
            heard = sound.size
            return
        }
        latest = hear(open).trim()
        heard = sound.size
        val paused = !loud(sound.copyOfRange(even((sound.size - second / 2).coerceAtLeast(from)), sound.size))
        if (open.size >= LONG * second && paused || open.size >= LONGEST * second) {
            settled = words
            latest = ""
            from = sound.size
        }
    }

    /** The words of the whole recording, now that it is over. */
    suspend fun finish(sound: ByteArray): String {
        if (loud(sound.copyOfRange(even(heard.coerceAtMost(sound.size)), sound.size))) look(sound)
        return words
    }

    /** Whether somebody speaks: some tenth of a second in it is louder than a quiet room. */
    fun loud(sound: ByteArray): Boolean {
        val step = second / 10
        var at = 0
        while (at + 2 <= sound.size) {
            val end = minOf(at + step, sound.size - sound.size % 2)
            var sum = 0.0
            for (i in at until end step 2) {
                val value = (sound[i + 1].toInt() shl 8 or (sound[i].toInt() and 0xff)).toDouble()
                sum += value * value
            }
            if (end > at && sqrt(sum / ((end - at) / 2)) > QUIET) return true
            at = end
        }
        return false
    }

    private fun even(at: Int) = at.coerceAtLeast(0).let { it - it % 2 }

    companion object {
        private const val QUIET = 300
        /** Seconds after which the next pause settles what was said. */
        private const val LONG = 8
        /** Seconds after which it is settled without a pause. */
        private const val LONGEST = 24

        fun join(first: String, then: String) = listOf(first.trim(), then.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
