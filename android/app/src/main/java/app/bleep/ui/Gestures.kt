// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Sideways moves on this belong to it alone, also at its very end: they never open the side menu. */
fun Modifier.keepsDrag() = pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }

/** What a sideways move over a page can do. */
interface Sideways {
    /** True when this takes the move; [right] says which way it began. */
    fun begins(right: Boolean): Boolean
    fun moves(by: Float)
    fun ends(speed: Float)
}

/**
 * Follows a move that is clearly sideways: 12 dp across, and twice as much across as up or down. Whoever
 * lies on top and wants the move for itself gets it first.
 */
fun Modifier.sideways(target: Sideways, enabled: Boolean = true): Modifier = composed {
    val to = rememberUpdatedState(target)
    if (!enabled) return@composed Modifier
    pointerInput(Unit) {
        val far = 12.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var x = 0f
            var y = 0f
            var taken = false
            val speed = VelocityTracker()
            speed.addPosition(down.uptimeMillis, Offset.Zero)
            var last = down.uptimeMillis
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.size > 1 && !taken) break
                val step = change.positionChange()
                last = change.uptimeMillis
                if (!taken) {
                    if (change.isConsumed) break
                    x += step.x
                    y += step.y
                    if (abs(y) > far && abs(y) * 2 > abs(x)) break
                    if (abs(x) > far && abs(x) > abs(y) * 2) {
                        if (!to.value.begins(x > 0)) break
                        taken = true
                        change.consume()
                    }
                } else {
                    // Where the finger is on the page, although the page moves with it.
                    x += step.x
                    speed.addPosition(change.uptimeMillis, Offset(x, 0f))
                    to.value.moves(step.x)
                    change.consume()
                }
                if (!change.pressed) break
            }
            // A flick can be over within one or two pictures, too few to measure. Then the whole way counts.
            if (taken) to.value.ends(speed.calculateVelocity().x.takeIf { abs(it) > 1f } ?: if (last - down.uptimeMillis < 250) x * 1000 / (last - down.uptimeMillis).coerceAtLeast(1) else 0f)
        }
    }
}

/** Something that is open, closed or in between under a finger. 0 is closed and 1 is open. */
@Stable
class Slide {
    // Never past its end, however hard it was thrown: a gap would open at the edge of the screen.
    val at = Animatable(0f).apply { updateBounds(0f, 1f) }
    val open get() = at.targetValue > 0.5f

    suspend fun set(open: Boolean, speed: Float = 0f) {
        at.animateTo(if (open) 1f else 0f, spring(1f, 480f, 0.0005f), speed)
    }

    /** Where the finger has it. The picture follows a moment later, too late to ask it when a flick ends. */
    var held = 0f
        private set

    fun grab() {
        held = at.value
    }

    fun move(by: Float): Float {
        held = (held + by).coerceIn(0f, 1f)
        return held
    }
}

/** A touch anywhere in the box, between its buttons too, is meant for the words in it. */
@Composable
fun Modifier.writesInto(field: FocusRequester, enabled: Boolean = true): Modifier {
    val keyboard = LocalSoftwareKeyboardController.current
    if (!enabled) return this
    return pointerInput(field, keyboard) {
        detectTapGestures {
            if (runCatching { field.requestFocus() }.isSuccess) keyboard?.show()
        }
    }
}
