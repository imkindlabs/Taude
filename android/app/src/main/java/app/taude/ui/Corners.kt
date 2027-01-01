// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How round the app is: Settings, Appearance, Corners. A screen says what a thing is, and the answer is here; no
 * screen asks which of the three it is.
 *
 * - Boxy: boxes, never pills.
 * - Mixed: a circle or a pill is what you press to make something happen, a switch or a small tag. Soft is what
 *   you write in or read. Lists, menus, files and code stay as straight as in Boxy.
 * - Round: what is pressed is a pill or a circle; what holds something has wide, soft corners.
 */
class Corners private constructor(private val at: Int) {
    private fun of(boxy: Double, mixed: Double, round: Double): Dp = (if (at == 0) boxy else if (at == 1) mixed else round).dp
    private fun of(boxy: Int, mixed: Int, round: Int) = of(boxy.toDouble(), mixed.toDouble(), round.toDouble())

    /** A row, a file, a piece of code. */
    val small = RoundedCornerShape(of(12, 12, 16))
    /** What holds rows, and a card. */
    val box = RoundedCornerShape(of(16, 16, 24))
    /** The first and the last of things that stand under each other. */
    val rows = of(14, 14, 24)
    /** Buttons side by side: the outer ends, and where they meet. */
    val outer = of(14, FULL, FULL)
    val inner = of(5, 7, 7)
    /** A button with words. Round at both ends on one line, and no bulging sides on two. */
    val pill = RoundedCornerShape(of(12, 24, 24))
    /** The words in a pill need this much more room at its ends. */
    val ends = of(0, 4, 4)
    /** What is pressed or written in but stays a box in Mixed: the model's name, a field. */
    val chip = RoundedCornerShape(of(12, 12, 24))
    val chipEnds = of(0, 0, 4)
    /** One of a few. Its words may take two lines. */
    val option = RoundedCornerShape(of(12, 22, 22))
    val picture = RoundedCornerShape(of(16, 12, 20))
    val bubble = RoundedCornerShape(of(18, 18, 22))
    /** The light behind a message that was searched for. */
    val found = of(12, 12, 20)
    /** The message box and where its words begin. A question over the page has the same corner. */
    val message = of(20, 24, 28)
    val words = of(16, 17, 19)
    /** A small window over the page, a sheet from below, the page itself and the menu at its side. */
    val window = RoundedCornerShape(of(18, 20, 24))
    val sheet = of(24, 28, 32)
    val page = of(28, 28, 32)
    /** A page in a window of its own shape, as wide as a computer's. */
    val site = of(8, 8, 14)
    val menu = of(16, 16, 28)
    /** The square code another device looks at. */
    val code = RoundedCornerShape(of(20, 20, 32))
    val logo = RoundedCornerShape(of(5, 5, 9))
    /** The effort slider: its bar, its stops and its knob, which is 36 high. */
    val bar = of(12, 12, FULL)
    val stop = of(1.5, 1.5, 3.0)
    val knob = of(28, 28, 36)

    /** A circle, or a pill, where there are any. In Boxy it is a box with this corner. */
    fun orFull(boxy: Dp): Dp = if (at == 0) boxy else FULL.dp

    companion object {
        /** More than half of anything it is given to. */
        private const val FULL = 99

        val BOXY = Corners(0)
        val MIXED = Corners(1)
        val ROUND = Corners(2)

        /** What is stored is a word. One that nobody knows is Boxy. */
        fun of(name: String) = when (name) {
            "mixed" -> MIXED
            "round" -> ROUND
            else -> BOXY
        }
    }
}

internal val LocalCorners = staticCompositionLocalOf { Corners.BOXY }
val corners: Corners @Composable @ReadOnlyComposable get() = LocalCorners.current

val SmallBox: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.small
val Box14: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.box
val Pill: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.pill
val Chip: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.chip
val Soft: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.option
val PictureCorner: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.picture
val MessageBox: RoundedCornerShape @Composable @ReadOnlyComposable get() = RoundedCornerShape(corners.message)
val WindowBox: RoundedCornerShape @Composable @ReadOnlyComposable get() = corners.window

/** A circle where there are any, otherwise a box with this corner. */
@Composable
@ReadOnlyComposable
fun orRound(boxy: Dp) = RoundedCornerShape(corners.orFull(boxy))

/** Round at the top only: what comes up from below. */
fun topped(corner: Dp) = RoundedCornerShape(topStart = corner, topEnd = corner)

/** Buttons that belong together stand side by side as one thing with thin gaps. */
@Composable
@ReadOnlyComposable
fun joined(first: Boolean, last: Boolean): RoundedCornerShape {
    val a = if (first) corners.outer else corners.inner
    val z = if (last) corners.outer else corners.inner
    return RoundedCornerShape(topStart = a, bottomStart = a, topEnd = z, bottomEnd = z)
}

/** The same for things that stand under each other. */
@Composable
@ReadOnlyComposable
fun joinedDown(first: Boolean, last: Boolean): RoundedCornerShape {
    val a = if (first) corners.rows else 0.dp
    val z = if (last) corners.rows else 0.dp
    return RoundedCornerShape(topStart = a, topEnd = a, bottomStart = z, bottomEnd = z)
}
