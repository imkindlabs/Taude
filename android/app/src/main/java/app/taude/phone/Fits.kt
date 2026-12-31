// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import kotlin.math.roundToLong

/** How a model gets along with this phone's memory. */
enum class Fit { WELL, TIGHT, TOO_BIG }

/**
 * Whether a model fits. Android and the other apps need their part too: up to half of the memory goes well,
 * a little more means that other apps are closed, and beyond that the phone would stop the model.
 */
class Fits(val memory: Long) {
    fun need(size: Long, params: Long?, perToken: Long?, context: Int): Long =
        size + (perToken ?: guess(params ?: (size * 5 / 3))) * context + ROOM

    fun of(need: Long): Fit = when {
        need <= memory * WELL_UP_TO -> Fit.WELL
        need <= memory * TIGHT_UP_TO -> Fit.TIGHT
        else -> Fit.TOO_BIG
    }

    fun of(size: Long, params: Long?, perToken: Long? = null, context: Int = SHORT): Fit = of(need(size, params, perToken, context))

    /** The longest chat that is still comfortable, and never less than a short one. */
    fun context(size: Long, params: Long?, perToken: Long?, most: Long?): Int {
        val able = STEPS.filter { most == null || it <= most }
        return able.lastOrNull { of(size, params, perToken, it) == Fit.WELL } ?: able.firstOrNull { it >= SHORT } ?: able.firstOrNull() ?: (most ?: SHORT.toLong()).toInt()
    }

    /** The largest model, in parameters, that runs well here in the usual size of about 0.62 bytes for each. */
    val largest: Long get() = ((memory * WELL_UP_TO - ROOM) / (0.62 + 0.000_038 * SHORT)).toLong().coerceAtLeast(300_000_000)

    /**
     * The size to take when nobody wants to think about it. A model loses little until about four bits for each
     * number. A very small one does lose, and is fast in any size, so it gets eight.
     */
    fun best(sizes: List<Size>, params: Long?): Size? {
        val good = sizes.filter { it.whole && of(it.bytes, params) == Fit.WELL }.ifEmpty { sizes.filter { it.whole && of(it.bytes, params) == Fit.TIGHT }.sortedBy { it.bytes }.take(1) }
        val order = if ((params ?: Long.MAX_VALUE) < 1_300_000_000) SMALL + USUAL else USUAL
        return order.firstNotNullOfOrNull { want -> good.firstOrNull { it.label.equals(want, true) } }
            ?: good.filter { bits(it.label).let { b -> b == null || b >= 4 } }.minByOrNull { it.bytes }
            ?: good.maxByOrNull { it.bytes }
    }

    companion object {
        const val WELL_UP_TO = 0.5
        const val TIGHT_UP_TO = 0.7
        const val SHORT = 4096
        private const val ROOM = 260L * 1024 * 1024
        val STEPS = listOf(2048, 4096, 8192, 16384, 32768, 65536, 131072)
        private val USUAL = listOf("Q4_K_M", "UD-Q4_K_XL", "UD-Q4_K_M", "Q4_K_S", "Q4_0", "IQ4_XS", "Q5_K_M")
        private val SMALL = listOf("Q8_0", "UD-Q8_K_XL", "Q6_K")

        /** What a chat takes for each token when only the size of the model is known. Measured on common models from 1 to 8 billion. */
        private fun guess(params: Long): Long = (params / 1e9 * 38_000).roundToLong().coerceIn(8_000, 150_000)

        fun bits(label: String): Int? = Regex("""(?:^|-)(?:I?Q|TQ|F|BF|FP)(\d+)""", RegexOption.IGNORE_CASE).find(label)?.groupValues?.get(1)?.toIntOrNull()

        /** Tokens a second to expect, from how fast another model of [known] bytes was here. Mixtures only read a part of themselves and are faster. */
        fun speed(bytes: Long, known: Long, tps: Double): Double = tps * known / bytes.coerceAtLeast(1)
    }
}
