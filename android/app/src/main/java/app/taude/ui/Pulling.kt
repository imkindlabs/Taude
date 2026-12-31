// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pulling a page of the computer down asks the computer again. */
@Stable
class Pull {
    enum class Now { FREE, ASKING, HERE, AWAY }

    /** How far the page stands below its place, in pixels. */
    var by by mutableFloatStateOf(0f)
        private set
    var now by mutableStateOf(Now.FREE)
        private set

    /** Why it is [Now.AWAY]. */
    var why by mutableStateOf("")
        private set

    private var settling: Job? = null

    /** How far it is pulled, from 0 to 1. At 1, letting go asks. */
    fun built(room: Float) = if (now == Now.FREE) (by / room).coerceIn(0f, 1f) else 1f

    /** The finger moves by [y]. The further down, the harder it goes. Returns how much of it was used here. */
    fun drag(y: Float, room: Float, whole: () -> Unit): Float {
        if (now != Now.FREE) return if (y > 0) y else 0f
        if (y <= 0f) return (-minOf(by, -y)).also { by += it }
        settling?.cancel()
        val before = by
        by = (by + y * 0.7f * (1f - by / (room * 2.2f)).coerceAtLeast(0f)).coerceAtMost(room * 1.6f)
        if (before < room && by >= room) whole()
        return y
    }

    /** The finger let go. [ask] says what is wrong, or nothing when the computer answered. */
    fun release(room: Float, scope: CoroutineScope, ask: suspend () -> String?) {
        if (now != Now.FREE || by == 0f) return
        if (by < room) {
            settling = scope.launch { rest(0f) }
            return
        }
        now = Now.ASKING
        scope.launch {
            try {
                launch { rest(room) }
                val began = System.currentTimeMillis()
                val wrong = ask()
                val took = System.currentTimeMillis() - began
                delay(shownAt(took) - took)
                why = wrong.orEmpty()
                now = if (wrong == null) Now.HERE else Now.AWAY
                delay(if (wrong == null) 1_500 else 2_600)
                rest(0f)
            } finally {
                by = 0f
                now = Now.FREE
            }
        }
    }

    private suspend fun rest(at: Float) = animate(by, at, animationSpec = spring(1f, 500f, 0.5f)) { next, _ -> by = next }

    companion object {
        /** An answer after [took] milliseconds shows when his next call has reached the computer. At home it is there long before. */
        fun shownAt(took: Long): Long {
            val (first, every) = ANSWERS * 1000L / FPS to CALL * 1000L / FPS
            return first + ((took - first).coerceAtLeast(0) + every - 1) / every * every
        }
    }
}

/** How far a page must be pulled. */
val PULL = 92.dp

/**
 * The bat hangs asleep under the header. The finger wakes him as it pulls the page away from in front of him. Let go,
 * he calls over to the computer that stands on the page's edge, and it calls back, or nobody does.
 */
@Composable
fun PullScene(pull: Pull, computer: String) {
    val there by remember(pull) { derivedStateOf { pull.by > 0f } }
    if (!there) return
    val context = LocalContext.current
    val frames by produceState(MascotFrames.ready()) { if (value == null) value = withContext(Dispatchers.Default) { MascotFrames.load(context) } }
    val now = pull.now
    val calm = still
    // Frames since he was let go, or since the answer.
    var shot by remember(now) { mutableIntStateOf(0) }
    LaunchedEffect(now, calm) {
        val began = System.currentTimeMillis()
        while (now != Pull.Now.FREE && !calm) {
            delay(1000L / FPS)
            shot = ((System.currentTimeMillis() - began) * FPS / 1000).toInt()
        }
    }
    val dark = look.dark
    val soft = look.soft
    val evil = remember { lateNight() }
    val room = with(LocalDensity.current) { PULL.toPx() }
    Box(Modifier.fillMaxWidth().height(PULL * 1.7f)) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val block = floor(TALL.toPx() / 34).coerceAtLeast(1f)
            val middle = floor(HANGS.toPx())
            val top = floor(4.dp.toPx())
            val screen = floor(STANDS.toPx())
            frames?.run {
                val (act, frame) = when {
                    now == Pull.Now.FREE -> "wake" to (pull.built(room) * (length("wake") - 1)).toInt()
                    calm -> (if (now == Pull.Now.ASKING) "call" else if (now == Pull.Now.HERE) "heard" else "lost").let { it to act(it).still }
                    now == Pull.Now.ASKING -> "call" to shot % CALL
                    // He finishes his call first.
                    shot < CALL - ANSWERS -> "call" to ANSWERS + shot
                    else -> (if (now == Pull.Now.HERE) "heard" else "lost").let { it to (shot - CALL + ANSWERS).coerceAtMost(length(it) - 1) }
                }
                val half = 48 * block
                inset(middle - half, top, size.width - middle - half, size.height - top - tall * block) { draw(act, frame, evil, block, dark, line = 26) }
            }
            val ear = top + 17 * block
            val glass = floor(pull.by) - 17 * block
            val from = middle + 14 * block
            val far = (screen - from) / block - 2
            if (!calm) repeat(3) { i ->
                if (now == Pull.Now.ASKING) wave(from, ear, far, glass - ear, (shot % CALL - SHOUTS - 2 * i) / 10f, block, soft)
                if (now == Pull.Now.HERE) wave(screen - 2 * block, glass, -far, ear - glass, (shot - 2 * i) / 7f, block, YES)
            }
            clipRect { smallComputer(screen, pull.by, 2 * block, now, if (calm) Int.MAX_VALUE else shot, dark) }
        }
        Box(Modifier.fillMaxSize().clipToBounds()) {
            Words(
                when (now) {
                    Pull.Now.FREE -> ""
                    Pull.Now.ASKING -> "Checking $computer"
                    Pull.Now.HERE -> "Up to date"
                    Pull.Now.AWAY -> pull.why
                },
                Modifier.offset { IntOffset(0, (pull.by - room).roundToInt()) }.height(PULL).wrapContentHeight().padding(start = STANDS + 74.dp, end = 18.dp).semantics { liveRegion = LiveRegionMode.Polite },
                Type.small, look.soft, lines = 4,
            )
        }
    }
}

private val TALL = 68.dp
private val HANGS = 72.dp
private val STANDS = 164.dp

private const val FPS = 24

/** One call in frames, the one he shouts at, and the one at which his last wave has reached the computer. */
private const val CALL = 30
private const val SHOUTS = 10
private const val ANSWERS = 24

/** A wave of sound that has gone the part [at] of its way, which is [far] blocks long and goes [down]. It opens and fades as it goes. */
private fun DrawScope.wave(x: Float, y: Float, far: Float, down: Float, at: Float, block: Float, color: Color) {
    if (at < 0f || at > 1f) return
    val half = 3 + (5 * at).roundToInt()
    val there = (far * at).roundToInt()
    val lower = (down * at / block).roundToInt()
    for (row in -half..half) {
        val bow = (3f * row * row / (half * half)).roundToInt()
        drawRect(color, Offset(x + (there + if (far > 0) -bow else bow) * block, y + (lower + row) * block), Size(2 * block, block), alpha = 1f - 0.6f * at)
    }
}

private val SCREEN = listOf(
    "ccccccccccccccc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "cgggggggggggggc",
    "ccccccccccccbcc",
    "......fff......",
    "......fff......",
    "...fffffffff...",
    "...fffffffff...",
)
private val TICK = listOf(4 to 4, 5 to 5, 6 to 6, 7 to 5, 8 to 4, 9 to 3, 10 to 2)
private val CROSS = (0..4).flatMap { listOf(5 + it to 2 + it, 9 - it to 2 + it) }.distinct()

/** Stands with its foot at [ground]. An answer makes it hop and draws a tick on its glass, none a cross. */
private fun DrawScope.smallComputer(x: Float, ground: Float, cell: Float, now: Pull.Now, shot: Int, dark: Boolean) {
    val case = if (dark) CASE else CASE_LIGHT
    val foot = if (dark) FOOT else FOOT_LIGHT
    val here = now == Pull.Now.HERE
    val left = x + if (now == Pull.Now.AWAY && shot < 10) (if (shot / 2 % 2 == 0) cell / 2 else -cell / 2) else 0f
    val top = floor(ground) - SCREEN.size * cell - if (here && shot in 1..4) cell else 0f
    fun put(column: Int, row: Int, color: Color, wide: Int = 1) = drawRect(color, Offset(left + column * cell, top + row * cell), Size(wide * cell, cell))
    SCREEN.forEachIndexed { row, line ->
        var column = 0
        while (column < line.length) {
            val part = line[column]
            val end = line.indices.firstOrNull { it > column && line[it] != part } ?: line.length
            if (part != '.') put(column, row, when (part) { 'c' -> case; 'f' -> foot; 'b' -> if (here) YES else foot; else -> if (here && shot < 3) LIT else GLASS }, end - column)
            column = end
        }
    }
    when (now) {
        Pull.Now.FREE -> Unit
        Pull.Now.ASKING -> if (shot / 6 % 2 == 0) put(3, 6, FOOT, 2)
        Pull.Now.HERE -> TICK.take((shot - 1).coerceAtLeast(0)).forEach { (column, row) -> put(column, row, YES) }
        Pull.Now.AWAY -> CROSS.take(shot * 2).forEach { (column, row) -> put(column, row, NO) }
    }
}

private val CASE = Color(0xFFD9D4C7)
private val FOOT = Color(0xFFA8A294)
private val CASE_LIGHT = Color(0xFFB4AEA0)
private val FOOT_LIGHT = Color(0xFF878172)
private val GLASS = Color(0xFF1C2436)
private val LIT = Color(0xFF2C5A48)

// The glass is dark in both themes.
private val YES = Color(0xFF4EC27A)
private val NO = Color(0xFFF2746B)
