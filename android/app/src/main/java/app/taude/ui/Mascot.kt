// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.taude.R
import java.io.DataInputStream
import java.io.InputStream
import java.time.LocalTime
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The bat, drawn from the desktop's own frames, with his good and his evil side. They are plain rectangles, so
 * he is sharp at any size and costs no picture memory.
 */
class MascotFrames private constructor(
    val fps: Int,
    private val width: Int,
    private val height: Int,
    private val floor: Int,
    /** So many blocks tall is the square he stands or hangs in. */
    val tall: Int,
    private val dark: List<Color>,
    private val light: List<Color>,
    private val acts: Map<String, Act>,
) {
    /** [base]: his square starts so many blocks above the floor. [still]: the frame that shows best what he does. */
    class Act(val base: Int, val still: Int, val good: Array<ByteArray>, val evil: Array<ByteArray>)

    fun act(name: String) = acts[name] ?: acts.getValue("idle")

    /** How long an act is, in frames. */
    fun length(name: String) = act(name).good.size

    /** Draws one frame with [block] pixels to a block. His square stands on the edge of the box, his wings may reach out of it. The line he hangs from is [line] blocks long. */
    fun DrawScope.draw(name: String, frame: Int, evil: Boolean, block: Float, onDark: Boolean, line: Int = width) {
        val act = act(name)
        val parts = (if (evil) act.evil else act.good).let { it[frame.mod(it.size)] }
        val colors = if (onDark) dark else light
        val left = floor((size.width - width * block) / 2)
        val top = floor(size.height) - tall * block - (height - floor - act.base - tall) * block
        val count = parts.size / 5
        for (i in 0 until count) {
            fun part(kind: Int) = parts[kind * count + i].toInt()
            val from = if (part(0) % 16 == LINE) maxOf(part(1), (width - line) / 2) else part(1)
            val to = if (part(0) % 16 == LINE) minOf(part(1) + part(3), (width + line) / 2) else part(1) + part(3)
            if (to > from) drawRect(colors[part(0)], Offset(left + from * block, top + part(2) * block), Size((to - from) * block, part(4) * block))
        }
    }

    companion object {
        /** The colour of the line he hangs from. */
        private const val LINE = 9

        @Volatile
        private var kept: MascotFrames? = null

        fun ready() = kept

        fun load(context: Context): MascotFrames = kept ?: synchronized(this) {
            kept ?: context.resources.openRawResource(R.raw.mascot).use(::read).also { kept = it }
        }

        fun read(packed: InputStream): MascotFrames {
            val from = DataInputStream(InflaterInputStream(packed, Inflater(true)).buffered())
            check(ByteArray(4).also(from::readFully).decodeToString() == "BAT1")
            fun next() = from.readUnsignedByte()
            fun colors() = List(32) { Color(next(), next(), next()) }
            fun side(count: Int): Array<ByteArray> {
                var last = ByteArray(0)
                return Array(count) { next().let { if (it != 255) last = ByteArray(it * 5).also(from::readFully) }; last }
            }
            val (fps, width, height, floor, tall) = List(5) { next() }
            return MascotFrames(
                fps, width, height, floor, tall, colors(), colors(),
                List(next()) {
                    val name = ByteArray(next()).also(from::readFully).decodeToString()
                    val (base, still, count) = List(3) { next() }
                    name to Act(base, still, side(count), side(count))
                }.toMap(),
            )
        }
    }
}

/** The hours in which he shows his evil side, as on the desktop. */
fun lateNight(hour: Int = LocalTime.now().hour) = hour >= 23 || hour < 4

/** Beside text he gets a box this much wider than tall, for his laptop and his wings. */
private const val WIDE = 44f / 34f

/**
 * The bat, [size] tall. He moves at most [perSecond] times a second, and not at all when the phone saves its battery or
 * wants no motion. An act with something [after] it is played once, and in full. Where he [turns], a tap shows his other side.
 */
@Composable
fun Mascot(
    state: String,
    size: Dp,
    modifier: Modifier = Modifier,
    evil: Boolean = lateNight(),
    moving: Boolean = true,
    perSecond: Int = 24,
    restAfterMs: Long = Long.MAX_VALUE,
    after: String? = null,
    turns: Boolean = false,
) {
    val context = LocalContext.current
    val frames by produceState(MascotFrames.ready()) { if (value == null) value = withContext(Dispatchers.Default) { MascotFrames.load(context) } }
    val density = LocalDensity.current
    val beside = size < 60.dp
    val onDark = look.dark
    var frame by remember(state) { mutableIntStateOf(0) }
    var act by remember(state) { mutableStateOf(state) }
    var side by remember(evil) { mutableStateOf(evil) }
    var quiet by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }
    val calm = still
    LaunchedEffect(state, moving, calm, frames, taps) {
        val all = frames ?: return@LaunchedEffect
        quiet = !moving || calm || context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (quiet) {
            act = after ?: state
            frame = all.act(act).still
            return@LaunchedEffect
        }
        val end = if (restAfterMs == Long.MAX_VALUE) restAfterMs else System.currentTimeMillis() + restAfterMs
        while (System.currentTimeMillis() < end || frame != 0) {
            val once = act == "flip" || after != null && act == state
            val step = if (once) 1 else (all.fps / perSecond).coerceAtLeast(1)
            delay(1000L * step / all.fps)
            val next = frame + step
            if (next < all.act(act).good.size) {
                frame = next
            } else {
                if (act == "flip") side = !side
                act = after ?: state
                frame = 0
            }
        }
    }
    fun turn() {
        if (act == "flip") return
        if (quiet) { side = !side; return }
        act = "flip"
        frame = 0
        taps++
    }
    val tap = if (turns) Modifier.pointerInput(state) { detectTapGestures { turn() } } else Modifier
    Canvas(modifier.size(if (beside) size * WIDE else size, size).clearAndSetSemantics {}.then(tap)) {
        val all = frames ?: return@Canvas
        val block = floor(with(density) { size.toPx() } / all.tall).coerceAtLeast(1f)
        // Beside text the line he hangs from ends where his box does.
        val hangs = beside && all.act(act).base > 9
        val far = 2f * this.size.height
        clipRect(if (hangs) 0f else -far, -far, if (hangs) this.size.width else this.size.width + far, this.size.height + far) {
            all.run { draw(act, frame, side, block, onDark) }
        }
    }
}
