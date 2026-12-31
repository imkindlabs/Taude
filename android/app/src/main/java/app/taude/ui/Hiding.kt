// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What "Pixels" and "Blur" are made of. Nothing of what is covered goes in but two average colours, mixed by
 * chance: unlike a real mosaic or blur there is no text in it to work back to. The desktop app does the same.
 */
object Hiding {
    class Cells(val columns: Int, val rows: Int, val colors: IntArray)

    private fun part(color: Int, at: Int) = color shr (16 - 8 * at) and 0xFF
    private fun color(part: (Int) -> Int) = (0..2).fold(0xFF) { all, at -> all shl 8 or part(at).coerceIn(0, 255) }
    private fun light(color: Int) = part(color, 0) * 0.299f + part(color, 1) * 0.587f + part(color, 2) * 0.114f

    /** The average just around the box and the one inside it, far enough apart that the cover shows on a plain page. */
    fun tones(left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int, pixel: (Int, Int) -> Int): Pair<Int, Int> {
        val sums = Array(2) { LongArray(4) }
        // Many thousand points are as good as millions, and the finger is still moving.
        val step = max(1, sqrt((right - left).toFloat() * (bottom - top) / 40_000f).toInt())
        for (y in max(0, top - 2) until min(height, bottom + 2) step step) {
            for (x in max(0, left - 2) until min(width, right + 2) step step) {
                val sum = sums[if (x in left until right && y in top until bottom) 1 else 0]
                val seen = pixel(x, y)
                for (at in 0..2) sum[at] += part(seen, at).toLong()
                sum[3]++
            }
        }
        fun mean(sum: LongArray) = color { (sum[it].toDouble() / max(1, sum[3])).roundToInt() }
        val inside = mean(sums[1])
        val base = if (sums[0][3] > 0) mean(sums[0]) else inside
        if (abs(light(base) - light(inside)) >= 60) return base to inside
        val shift = if (light(base) > 127) -80 else 80
        return base to color { part(base, it) + shift }
    }

    /** One colour per cell, by chance. */
    fun cells(width: Int, height: Int, tones: Pair<Int, Int>, seed: Long): Cells {
        val size = maxOf(4f, min(width, height) / 4f, max(width, height) / 80f)
        val columns = max(1, (width / size).roundToInt())
        val rows = max(1, (height / size).roundToInt())
        val chance = Random(seed)
        val (a, b) = tones
        return Cells(columns, rows, IntArray(columns * rows) {
            val mix = chance.nextFloat()
            color { at -> (part(a, at) + (part(b, at) - part(a, at)) * mix).roundToInt() }
        })
    }
}
