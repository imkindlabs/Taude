// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pulling a page of the computer down asks the computer again. While it is pulled, Taude puts a small computer
 * together on the page's edge; its screen then says whether the real one answered.
 */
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

    /** How much of the small computer is there. It is whole when letting go asks. */
    fun built(room: Float) = if (now == Now.FREE) (by / room).coerceIn(0f, 1f) else 1f

    /** The finger moves by [y]. The further down, the harder it goes. Returns how much of it was used here. */
    fun drag(y: Float, room: Float, whole: () -> Unit): Float {
        if (now != Now.FREE) return if (y > 0) y else 0f
        if (y <= 0f) return (-minOf(by, -y)).also { by += it }
        settling?.cancel()
        val before = by
        by = (by + y * 0.55f * (1f - by / (room * 2.2f)).coerceAtLeast(0f)).coerceAtMost(room * 1.6f)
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
                // At home the answer is there before the page has settled. Nobody would see it.
                delay((500 - (System.currentTimeMillis() - began)).coerceAtLeast(0))
                why = wrong.orEmpty()
                now = if (wrong == null) Now.HERE else Now.AWAY
                delay(if (wrong == null) 900 else 2_400)
                rest(0f)
            } finally {
                by = 0f
                now = Now.FREE
            }
        }
    }

    private suspend fun rest(at: Float) = animate(by, at, animationSpec = spring(1f, 500f, 0.5f)) { next, _ -> by = next }
}

/** How far a page must be pulled, and how high the scene is that shows meanwhile. */
val PULL = 72.dp

/** Stands on the edge of the page, which uncovers it from the feet up. */
@Composable
fun PullScene(pull: Pull, computer: String) {
    val there by remember(pull) { derivedStateOf { pull.by > 0f } }
    if (!there) return
    val room = with(LocalDensity.current) { PULL.toPx() }
    val now = pull.now
    Row(
        Modifier.fillMaxWidth().height(PULL).padding(horizontal = 24.dp).drawWithContent { clipRect(top = (size.height - pull.by).coerceAtLeast(0f)) { this@drawWithContent.drawContent() } },
        verticalAlignment = Alignment.Bottom,
    ) {
        Mascot(
            when (now) { Pull.Now.FREE, Pull.Now.ASKING -> "work"; Pull.Now.HERE -> "done"; Pull.Now.AWAY -> "oops" },
            SCENE,
        )
        SmallComputer({ pull.built(room) }, now, Modifier.padding(start = 6.dp))
        Words(
            when (now) {
                Pull.Now.FREE -> ""
                Pull.Now.ASKING -> "Asking $computer"
                Pull.Now.HERE -> "$computer is here"
                Pull.Now.AWAY -> pull.why
            },
            Modifier.weight(1f).align(Alignment.CenterVertically).padding(start = 18.dp).semantics { liveRegion = LiveRegionMode.Polite },
            Type.small, look.soft, lines = 2,
        )
    }
}

private val SCENE: Dp = 51.dp

private const val DOWN = 13
private const val WIDE = 15

/** The parts in the order he puts them together: the foot, the case from below to the top, and the glass last. */
private val PARTS: List<Triple<Int, Int, Char>> = run {
    val drawing = listOf(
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
    val all = drawing.flatMapIndexed { y, row -> row.mapIndexedNotNull { x, part -> if (part == '.') null else Triple(x, y, part) } }
    val (glass, case) = all.partition { it.third == 'g' }
    case.sortedWith(compareBy({ -it.second }, { it.first })) + glass.sortedWith(compareBy({ -it.second }, { it.first }))
}

private val TICK = listOf(4 to 4, 5 to 5, 6 to 6, 7 to 5, 8 to 4, 9 to 3, 10 to 2)
private val CROSS = (0..4).flatMap { listOf(5 + it to 2 + it, 9 - it to 2 + it) }.distinct()

@Composable
private fun SmallComputer(built: () -> Float, now: Pull.Now, modifier: Modifier) {
    Canvas(modifier.size(SCENE).clearAndSetSemantics {}) {
        // Each block is two of his across, and it stands on the same ground.
        val block = 2 * floor(SCENE.toPx() / 34).coerceAtLeast(1f)
        val left = 0f
        val top = floor(size.height) - DOWN * block
        fun DrawScope.put(x: Int, y: Int, color: Color) = drawRect(color, Offset(left + x * block, top + y * block), Size(block, block))
        val many = (built() * PARTS.size).toInt()
        for (i in 0 until many) {
            val (x, y, part) = PARTS[i]
            put(x, y, when (part) { 'c' -> CASE; 'f' -> FOOT; 'b' -> if (now == Pull.Now.HERE) YES else FOOT; else -> GLASS })
        }
        when (now) {
            Pull.Now.HERE -> TICK.forEach { (x, y) -> put(x, y, YES) }
            Pull.Now.AWAY -> CROSS.forEach { (x, y) -> put(x, y, NO) }
            else -> Unit
        }
    }
}

private val CASE = Color(0xFFD9D4C7)
private val FOOT = Color(0xFFA8A294)
private val GLASS = Color(0xFF1C2436)

// The glass is dark in both themes.
private val YES = Color(0xFF4EC27A)
private val NO = Color(0xFFF2746B)
