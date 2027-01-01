// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val EMBER = Color(92, 8, 16)
private val HOT = Color(255, 206, 200)
private const val IGNITE_MS = 620f

/**
 * How long the model thinks, from faster to smarter: a track with a mark for each stop. The
 * highest stop is the logo's red, with an uneven stream pouring back from the knob.
 */
@Composable
fun EffortBar(levels: List<String>, value: String?, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = look
    val feel = touch
    val calm = still
    // While a finger is on it only this bar changes. The rest of the app hears of it on letting go.
    var aimed by remember { mutableStateOf<Int?>(null) }
    val chosen = aimed ?: levels.indexOf(value).let { if (it < 0) levels.indexOf("medium").coerceAtLeast(levels.size / 2) else it }.coerceIn(levels.indices)
    val top = chosen == levels.lastIndex && levels.size > 2
    val pick by rememberUpdatedState(onChange)
    val was by rememberUpdatedState(chosen)
    val set by rememberUpdatedState(value)
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Words("Effort", style = Type.label)
            Words(effortName(levels[chosen], levels), style = Type.label, color = if (top) colors.logo else colors.blue)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), Arrangement.SpaceBetween) {
            Words("Faster", style = Type.tiny, color = colors.soft)
            Words("Smarter", style = Type.tiny, color = colors.soft)
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(44.dp).semantics {
                contentDescription = "Effort"
                stateDescription = effortName(levels[chosen], levels)
                progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), 0f..levels.lastIndex.toFloat(), (levels.size - 2).coerceAtLeast(0))
                setProgress { pick(levels[it.roundToInt().coerceIn(levels.indices)]); true }
            },
        ) {
            val density = LocalDensity.current
            val shape = corners
            val knob = with(density) { shape.knob.toPx() }
            val inset = with(density) { 4.dp.toPx() }
            val span = constraints.maxWidth - knob - 2 * inset
            val steps = levels.lastIndex.coerceAtLeast(1)
            val knobAt = remember { Animatable(chosen / steps.toFloat()) }
            val scope = rememberCoroutineScope()
            var held by remember { mutableStateOf(false) }
            LaunchedEffect(aimed, held, value) {
                if (held || aimed == null) return@LaunchedEffect
                // Until the app has taken it over, the bar shows what was picked.
                kotlinx.coroutines.delay(300)
                aimed = null
            }
            LaunchedEffect(chosen, held, steps) { if (!held) knobAt.animateTo(chosen / steps.toFloat(), spring(0.72f, 520f)) }

            // The stream: how hot it is now, and since when it pours.
            var heat by remember { mutableFloatStateOf(if (top) 1f else 0f) }
            // Opened at the top it pours already. Only moving the knob there lets it burst out.
            var full by remember { mutableStateOf(top) }
            var since by remember { mutableLongStateOf(if (top) -IGNITE_MS.toLong() else 0L) }
            var now by remember { mutableLongStateOf(0L) }
            LaunchedEffect(top, calm) {
                if (calm) {
                    heat = if (top) 1f else 0f
                    return@LaunchedEffect
                }
                var last = withFrameMillis { it }
                now = last
                if (top) since = if (full) last - IGNITE_MS.toLong() else last
                full = false
                while (top || heat > 0f) {
                    val time = withFrameMillis { it }
                    if (time - last < 30) continue
                    heat = if (top) minOf(1f, heat + (time - last) / 120f) else maxOf(0f, heat - (time - last) / 260f)
                    last = time
                    now = time
                }
            }

            Canvas(
                Modifier.fillMaxSize().pointerInput(levels, span) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        held = true
                        var stop = was
                        fun at(x: Float) {
                            val share = ((x - inset - knob / 2) / span).coerceIn(0f, 1f)
                            scope.launch { knobAt.snapTo(share) }
                            val next = (share * steps).roundToInt()
                            if (next != stop) {
                                feel.tick()
                                stop = next
                                aimed = next
                            }
                        }
                        at(down.position.x)
                        horizontalDrag(down.id) {
                            at(it.position.x)
                            it.consume()
                        }
                        held = false
                        if (levels[stop] != set) pick(levels[stop])
                    }
                },
            ) {
                val radius = CornerRadius(minOf(shape.bar.toPx(), size.height / 2))
                val tall = 36.dp.toPx()
                val circle = knob >= tall
                val edge = inset + knobAt.value * span
                drawRoundRect(colors.pressed, cornerRadius = radius)
                val fill = if (heat > 0f) lerp(colors.blueFill, Color(0xFF3A0A10), heat) else colors.blueFill
                // What is filled ends behind a box, and goes round a circle.
                if (circle) drawRoundRect(fill, size = Size(edge + knob + inset, size.height), cornerRadius = radius)
                else clipRect(right = edge + knob / 2) { drawRoundRect(fill, cornerRadius = radius) }
                if (heat > 0f) {
                    val (seconds, front) = if (calm) 3f to 1.2f else now / 1000f to (now - since) / IGNITE_MS * 1.2f
                    // It stays inside a round end, and comes from under the middle of a circle.
                    if (circle) clipPath(Path().apply { addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(radius.x - inset))) }) { stream(edge + knob / 2, heat, seconds, front, colors.logo) }
                    else stream(edge, heat, seconds, front, colors.logo)
                }
                val dot = 6.dp.toPx()
                for (i in levels.indices) {
                    val x = inset + knob / 2 + span * i / steps
                    if (x > edge + knob || (x < edge && heat < 0.5f)) drawRoundRect(
                        if (x < edge) Color.White.copy(alpha = 0.55f) else colors.faint,
                        Offset(x - dot / 2, size.height / 2 - dot / 2), Size(dot, dot), CornerRadius(shape.stop.toPx()),
                    )
                }
                drawRoundRect(Color.White, Offset(edge, (size.height - tall) / 2), Size(knob, tall), CornerRadius(if (circle) tall / 2 else 8.dp.toPx()))
                val grip = 2.dp.toPx()
                if (!circle) for (i in -1..1) drawRect(Color(0x33000000), Offset(edge + knob / 2 + i * 5.dp.toPx() - grip / 2, size.height / 2 - 6.dp.toPx()), Size(grip, 12.dp.toPx()))
            }
        }
    }
}

/** A repeatable pseudo-random number in 0..1 for a cell. */
internal fun cellNoise(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)).toLong() and 0xffffffffL) / 4294967296f
}

private fun drift(x: Float, row: Int): Float {
    val at = floor(x).toInt()
    val f = x - at
    val ease = f * f * (3 - 2 * f)
    return cellNoise(at, row) * (1 - ease) + cellNoise(at + 1, row) * ease
}

private fun smooth(from: Float, to: Float, x: Float): Float {
    val f = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return f * f * (3 - 2 * f)
}

/** How bright one cell is. Rows run at their own speeds, which is what makes the stream uneven. */
internal fun cellHeat(back: Float, column: Int, row: Int, seconds: Float, front: Float): Float {
    if (back < 0 || back > front) return 0f
    val flow = column + seconds * (7 + cellNoise(row, 91) * 9)
    val body = drift(flow * 0.42f, row) * 0.75f + drift(flow * 0.13f, row + 40) * 0.55f
    val spark = if (cellNoise(floor(flow / 1.6f).toInt(), row + 200) > 0.93f) 0.85f else 0f
    val fall = (1 - back).pow(1.35f)
    val lip = 1 - smooth(front - 0.16f, front, back)
    return minOf(1f, (body * 0.78f + spark * (0.35f + fall * 0.65f)) * (0.12f + fall * 0.98f) * lip)
}

private fun DrawScope.stream(edge: Float, heat: Float, seconds: Float, front: Float, red: Color) {
    val cell = 5.dp.toPx()
    val gap = 1.dp.toPx()
    val inset = 4.dp.toPx()
    val rows = floor((size.height - 2 * inset + gap) / cell).toInt()
    val top = (size.height - (rows * cell - gap)) / 2
    val across = edge - inset
    for (c in 0 until floor(across / cell).toInt()) {
        val x = edge - (c + 1) * cell
        val back = c * cell / across
        for (r in 0 until rows) {
            val glow = cellHeat(back, -c, r, seconds, front)
            if (glow < 0.03f) continue
            val color = if (glow < 0.55f) lerp(EMBER, red, glow / 0.55f) else lerp(red, HOT, ((glow - 0.55f) / 0.45f).pow(1.6f) * 0.9f)
            drawRect(color, Offset(x, top + r * cell), Size(cell - gap, cell - gap), alpha = heat * minOf(1f, 0.25f + glow * 1.2f))
        }
    }
}
