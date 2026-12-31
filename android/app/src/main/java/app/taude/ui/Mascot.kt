// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.taude.R
import java.io.DataInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The mascot, drawn from the desktop's own frames. They are plain rectangles, so he is sharp at any size
 * and costs no picture memory.
 */
class MascotFrames private constructor(
    val fps: Int,
    private val unit: Float,
    private val colors: List<Color>,
    private val states: Map<String, Array<ShortArray>>,
) {
    fun count(state: String) = (states[state] ?: states.getValue("idle")).size

    /** Draws one frame with [block] pixels to a block. In [small] only the figure is drawn, not his whole stage. */
    fun DrawScope.draw(state: String, frame: Int, block: Float, small: Boolean) {
        val frames = states[state] ?: states.getValue("idle")
        val rects = frames[frame.mod(frames.size)]
        val scale = block / unit
        // His stage is 32 by 30 with the ground at 28; close up it is 17 by 17 with the ground at 16.5.
        val dx = if (small) -(16f - 8.5f) * block else 0f
        val dy = if (small) -(28f - 16.5f) * block else 0f
        val left = floor((size.width - (if (small) 17 else 32) * block) / 2) + dx
        val top = floor((size.height - (if (small) 17 else 30) * block) / 2) + dy
        var i = 0
        while (i < rects.size) {
            val head = rects[i++].toInt()
            val color = colors[head and 127]
            val x0 = rects[i++] * scale
            val y0 = rects[i++] * scale
            val x1 = rects[i++] * scale
            val y1 = rects[i++] * scale
            if (head and 128 == 0) {
                // On whole pixels, so neighbouring blocks never show a seam.
                val l = (left + x0).roundToInt().toFloat()
                val t = (top + y0).roundToInt().toFloat()
                val r = (left + x1).roundToInt().toFloat()
                val b = (top + y1).roundToInt().toFloat()
                if (r > l && b > t) drawRect(color, Offset(l, t), Size(r - l, b - t))
            } else {
                val cx = left + rects[i++] * scale
                val cy = top + rects[i++] * scale
                rotate(rects[i++] / 100f, Offset(cx, cy)) {
                    drawRect(color, Offset(cx + x0, cy + y0), Size(x1 - x0, y1 - y0))
                }
            }
        }
    }

    companion object {
        @Volatile
        private var kept: MascotFrames? = null

        fun ready() = kept

        fun load(context: Context): MascotFrames = kept ?: synchronized(this) {
            kept ?: DataInputStream(InflaterInputStream(context.resources.openRawResource(R.raw.mascot), Inflater(true)).buffered()).use(::read).also { kept = it }
        }

        private fun read(from: DataInputStream): MascotFrames {
            check(ByteArray(4).also(from::readFully).decodeToString() == "BLM1")
            val fps = from.readUnsignedByte()
            from.readUnsignedByte()
            from.readUnsignedByte()
            val unit = from.readUnsignedByte().toFloat()
            val colors = List(from.readUnsignedByte()) { Color(from.readUnsignedByte(), from.readUnsignedByte(), from.readUnsignedByte()) }
            val states = List(from.readUnsignedByte()) {
                val name = ByteArray(from.readUnsignedByte()).also(from::readFully).decodeToString()
                var last = ShortArray(0)
                name to Array(from.readShort().toInt()) {
                    val count = from.readUnsignedByte()
                    if (count != 255) {
                        val all = ShortArray(count * 8)
                        var n = 0
                        repeat(count) {
                            val head = from.readUnsignedByte()
                            all[n++] = head.toShort()
                            repeat(if (head and 128 == 0) 4 else 7) { all[n++] = from.readShort() }
                        }
                        last = all.copyOf(n)
                    }
                    last
                }
            }.toMap()
            return MascotFrames(fps, unit, colors, states)
        }
    }
}

/** What he does for a tool, by its name. */
fun poseFor(tool: String): String = when {
    "search" in tool || tool == "fetch_url" || "browse" in tool -> "search"
    tool in setOf("terminal", "python", "run_code") || "shell" in tool -> "work"
    "edit" in tool || "write" in tool || "create" in tool -> "work"
    "read" in tool || "list" in tool || "glob" in tool || "grep" in tool -> "search"
    tool == "github" -> "push"
    "skill" in tool || "memory" in tool -> "remember"
    tool.startsWith("mcp__") -> "plug"
    "image" in tool || "video" in tool || "audio" in tool -> "uncensor"
    else -> "work"
}

/**
 * [blocks] is how many blocks the box holds across: 17 close up, 32 with his stage. He moves at most
 * [perSecond] times a second, and not at all when the phone saves its battery or wants no motion.
 * An act with something [after] it is played once, and in full.
 */
@Composable
fun Mascot(
    state: String,
    size: Dp,
    modifier: Modifier = Modifier,
    small: Boolean = true,
    moving: Boolean = true,
    perSecond: Int = 8,
    restFrame: Int = 0,
    restAfterMs: Long = Long.MAX_VALUE,
    after: String? = null,
) {
    val context = LocalContext.current
    val frames by produceState(MascotFrames.ready()) { if (value == null) value = withContext(Dispatchers.Default) { MascotFrames.load(context) } }
    val density = LocalDensity.current
    val across = if (small) 17 else 32
    val block = remember(size, density) { floor(with(density) { size.toPx() } / across).coerceAtLeast(1f) }
    var frame by remember(state) { mutableIntStateOf(restFrame) }
    var act by remember(state) { mutableStateOf(state) }
    val calm = still
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(state, moving, calm, frames) {
        val all = frames ?: return@LaunchedEffect
        saving = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (!moving || calm || saving) {
            act = after ?: state
            frame = restFrame
            return@LaunchedEffect
        }
        val end = if (restAfterMs == Long.MAX_VALUE) restAfterMs else System.currentTimeMillis() + restAfterMs
        while (System.currentTimeMillis() < end || frame != 0) {
            val step = if (after != null && act == state) 1 else (all.fps / perSecond).coerceAtLeast(1)
            delay(1000L * step / all.fps)
            val next = frame + step
            if (next < all.count(act)) {
                frame = next
            } else {
                act = after ?: state
                frame = 0
            }
        }
    }
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        frames?.run { draw(act, frame, block, small) }
    }
}
