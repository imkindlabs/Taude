// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.taude.Hub
import app.taude.data.Tabs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// Small moving pictures for pages that have nothing to show yet. Each one shows what the page is for.

/**
 * Seconds inside a scene that is [length] long. It plays a few times and then stays at [rest], so a page
 * that somebody left open costs nothing. Only drawing may read it.
 */
@Composable
private fun play(length: Float, rest: Float, times: Int = 4): State<Float> {
    val at = remember { mutableFloatStateOf(rest) }
    val calm = still
    LaunchedEffect(calm) {
        if (calm) return@LaunchedEffect
        val from = withFrameNanos { it }
        while (true) {
            val gone = withFrameNanos { it - from } / 1e9f
            if (gone >= length * (times - 1) + rest) break
            at.floatValue = gone % length
        }
        at.floatValue = rest
    }
    return at
}

/** From 0 to 1 while [this] goes from [from] to [to], without a corner at either end. */
private fun Float.between(from: Float, to: Float): Float {
    val x = ((this - from) / (to - from)).coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/** What stands in a tab that can't do its work yet: a scene, what the tab is for, and the one thing to do. */
@Composable
fun Explained(title: String, note: String, button: String, onClick: () -> Unit, other: Pair<String, () -> Unit>? = null, scene: @Composable () -> Unit) = Explained(title, note, scene) {
    WideButton(button, onClick, Modifier.padding(top = 22.dp), Look3.MAIN)
    if (other != null) WideButton(other.first, other.second, Modifier.padding(top = 8.dp))
}

/** The words of an empty page under its [scene], or beside it on a phone held sideways, where the height is missing. */
@Composable
fun SceneWith(scene: @Composable () -> Unit, title: String, note: String, foot: @Composable () -> Unit) {
    val rail = hasRail
    val words: @Composable (Modifier) -> Unit = { modifier ->
        val align = if (rail) TextAlign.Start else TextAlign.Center
        Column(modifier, horizontalAlignment = if (rail) Alignment.Start else Alignment.CenterHorizontally) {
            Words(title, Modifier.semantics { heading() }, Type.head, align = align)
            Words(note, Modifier.padding(top = 8.dp).widthIn(max = 330.dp), Type.small, look.soft, align = align)
            foot()
        }
    }
    if (rail) Row(Modifier.widthIn(max = 720.dp), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f), Alignment.Center) { scene() }
        words(Modifier.weight(1f))
    } else {
        scene()
        words(Modifier.padding(top = 26.dp))
    }
}

@Composable
fun Explained(title: String, note: String, scene: @Composable () -> Unit, foot: @Composable () -> Unit) {
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = under + 20.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            SceneWith(scene, title, note, foot)
        }
    }
}

/** What a tab says while no computer is linked. */
@Composable
fun NeedsComputer(app: Hub, tab: String) {
    val connect: () -> Unit = { app.stage.open { LinkSheet(app, it) } }
    when (tab) {
        Tabs.CODE -> Explained(
            "Code from anywhere", "Your computer does the work in your own projects, or a rented one does. From here you say what to do, watch it happen and answer its questions.",
            "Connect a computer", connect, "Use a cloud machine" to { app.stage.open { CloudSheet(app, it) } },
        ) { CodeScene() }
        Tabs.IMAGES -> Explained(
            "Say what you want to see", "Your computer paints it with a model of your own, so nobody else sees what you asked for. A company does it with an API key.",
            "Connect a computer", connect, "Use an API key" to { app.stage.open { AddKeySheet(app, it, pictures = true) } },
        ) { PictureScene() }
        Tabs.TASKS -> Explained("Work that starts by itself", "Every morning, every Monday, or once at a time you choose. Your computer does it, and this phone tells you how it went.", "Connect a computer", connect) { DayScene() }
        else -> Explained("The files of your projects", "Look at what is in them, find a line, or show a file to somebody. They stay on your computer.", "Connect a computer", connect) { FilesScene() }
    }
}

/** The mascot at work, and the things he works with around him. Each lights up as his work reaches it. */
@Composable
fun CodeScene() = Box(Modifier.size(320.dp, 128.dp).clearAndSetSemantics {}, Alignment.Center) {
    val now = play(length = 6f, rest = 0f, times = 6)
    val calm = still
    listOf(
        Triple(Icons.Code, -136, -26), Triple(Icons.Folder, -106, 20), Triple(Icons.Branch, -72, -32),
        Triple(Icons.Terminal, 74, -36), Triple(Icons.Checklist, 104, 14), Triple(Icons.PullRequest, 138, -28),
    ).forEachIndexed { i, (icon, x, y) ->
        Box(
            Modifier.offset(x.dp, y.dp).graphicsLayer {
                val t = now.value
                // The light goes round once, and everything floats a little, each at its own time.
                val light = if (calm) 0.4f else (1f - abs((t - 0.6f - i * 0.85f)) / 0.7f).coerceIn(0f, 1f)
                alpha = 0.45f + 0.55f * light
                translationY = (sin((t / 6f + i * 0.31f) * 2 * PI).toFloat() * 3f - 3f * light) * density
            },
        ) { Sign(icon, color = look.soft, size = 23.dp) }
    }
    Mascot("work", 85.dp, restAfterMs = 36_000)
}

/** What lies on the desk and what somebody finds there: he looks at one paper after the other, and it shows what is in it. */
@Composable
fun FilesScene() = Box(Modifier.size(320.dp, 128.dp).clearAndSetSemantics {}, Alignment.Center) {
    val now = play(length = 6f, rest = 0f, times = 6)
    val calm = still
    val colors = look
    PAPERS.forEachIndexed { i, (kind, x, y) ->
        Canvas(
            Modifier.offset(x.dp, y.dp).size(38.dp, 48.dp).graphicsLayer {
                val t = now.value
                val light = if (calm) 0.6f else (1f - abs(t - 0.6f - i * 0.95f) / 0.75f).coerceIn(0f, 1f)
                alpha = 0.5f + 0.5f * light
                translationY = (sin((t / 6f + i * 0.31f) * 2 * PI).toFloat() * 2.5f - 5f * light) * density
            },
        ) { paper(kind, colors) }
    }
    Mascot("idle", 85.dp, restAfterMs = 36_000)
}

private enum class Paper { PICTURE, TABLE, WRITING, CODE, CHART, SOUND }

private val PAPERS = listOf(
    Triple(Paper.PICTURE, -137, -24), Triple(Paper.TABLE, -100, 22), Triple(Paper.CODE, -84, -36),
    Triple(Paper.CHART, 64, -36), Triple(Paper.WRITING, 86, 22), Triple(Paper.SOUND, 128, -22),
)

/** One sheet with a corner folded over, drawn in blocks like everything around him. */
private fun DrawScope.paper(kind: Paper, colors: Colors) {
    val block = size.width / 13
    fun put(x: Int, y: Int, wide: Int, tall: Int, color: Color) = drawRect(color, Offset(x * block, y * block), Size(wide * block + 0.5f, tall * block + 0.5f))
    put(0, 0, 10, 16, colors.raised)
    put(10, 3, 3, 13, colors.raised)
    put(10, 0, 1, 3, colors.faint); put(11, 1, 1, 2, colors.faint); put(12, 2, 1, 1, colors.faint)
    val line = colors.faint
    when (kind) {
        Paper.PICTURE -> {
            put(2, 5, 9, 8, Color(0xFF4F78B8)); put(8, 6, 2, 2, Color(0xFFF2B84B))
            put(2, 11, 9, 2, Color(0xFF2F7D5B)); put(3, 10, 3, 1, Color(0xFF2F7D5B)); put(4, 9, 1, 1, Color(0xFF2F7D5B))
        }
        Paper.TABLE -> {
            put(2, 5, 9, 2, Color(0xFF3E8E63))
            for (y in listOf(8, 10, 12)) for (x in listOf(2, 5, 8)) put(x, y, 2, 1, line)
        }
        Paper.WRITING -> { put(2, 5, 5, 1, colors.soft); for ((y, wide) in listOf(7 to 9, 9 to 8, 11 to 9, 13 to 4)) put(2, y, wide, 1, line) }
        Paper.CODE -> {
            put(2, 5, 4, 1, Color(0xFFB08CE0)); put(4, 7, 3, 1, Color(0xFF5B93E6)); put(8, 7, 3, 1, line)
            put(4, 9, 5, 1, Color(0xFF4EC27A)); put(4, 11, 2, 1, line); put(2, 13, 3, 1, Color(0xFFB08CE0))
        }
        Paper.CHART -> { put(2, 10, 2, 3, Color(0xFF5B93E6)); put(5, 7, 2, 6, Color(0xFF5B93E6)); put(8, 5, 2, 8, Color(0xFF5B93E6)); put(2, 13, 9, 1, line) }
        Paper.SOUND -> listOf(2, 5, 3, 7, 4, 6, 2, 4, 1).forEachIndexed { x, tall -> put(2 + x, 9 - tall / 2, 1, tall, if (x % 2 == 0) Color(0xFFE08E6D) else line) }
    }
}

/** A day goes by while he sleeps. At the hour somebody chose he gets up, does the work, and lies down again. */
@Composable
fun DayScene() = Box(Modifier.size(320.dp, 128.dp).clearAndSetSemantics {}, Alignment.BottomCenter) {
    val now = play(length = 9f, rest = 4.6f, times = 5)
    val at by remember { derivedStateOf { val t = now.value; if (t < 3.4f) "sleep" else if (t < 5.6f) "work" else if (t < 6.6f) "done" else "sleep" } }
    val colors = look
    Canvas(Modifier.fillMaxSize()) {
        val t = now.value
        val block = 3.dp.toPx()
        val middle = Offset(size.width / 2, size.height + 6.dp.toPx())
        val far = 122.dp.toPx()
        fun on(turn: Float) = Offset(middle.x - kotlin.math.cos(turn * PI).toFloat() * far * 1.18f, middle.y - sin(turn * PI).toFloat() * far)
        fun put(place: Offset, x: Float, y: Float, wide: Float, tall: Float, color: Color) = drawRect(color, Offset(place.x + x * block, place.y + y * block), Size(wide * block, tall * block))
        // The way of the sun, with a mark at the chosen hour that lights up when it is there.
        for (i in 1 until HOURS) if (i != HOURS / 2) put(on(i / HOURS.toFloat()), -0.5f, -0.5f, 1f, 1f, colors.pressed)
        val turn = when { t < 3.4f -> 0.06f + 0.44f * t.between(0f, 3.4f); t < 6.6f -> 0.5f; else -> 0.5f + 0.44f * t.between(6.6f, 9f) }
        val top = on(0.5f)
        val lit = t in 3.4f..6.6f
        val ring = if (lit) colors.blue else colors.faint
        put(top, -4.5f, -3.5f, 1f, 7f, ring); put(top, 3.5f, -3.5f, 1f, 7f, ring); put(top, -3.5f, -4.5f, 7f, 1f, ring); put(top, -3.5f, 3.5f, 7f, 1f, ring)
        val sun = on(turn)
        put(sun, -2.5f, -1.5f, 5f, 3f, SUN); put(sun, -1.5f, -2.5f, 3f, 5f, SUN)
    }
    Mascot(at, 68.dp, restAfterMs = 46_000)
}

private const val HOURS = 24
private val SUN = Color(0xFFF2B84B)

/** A picture comes out of the noise, block by block, as an image model makes one. */
@Composable
fun PictureScene() {
    val now = play(length = 5.4f, rest = 3.6f, times = 6)
    val colors = look
    val noise = remember { FloatArray(ACROSS * DOWN) { abs((sin(it * 12.9898) * 43758.5453) % 1.0).toFloat() } }
    // Wider than a narrow phone: what is too much falls off on both sides.
    Row(Modifier.height(128.dp).wrapContentWidth(unbounded = true).clearAndSetSemantics {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        listOf(0.22f, 0.5f, 1f, 0.5f, 0.22f).forEachIndexed { i, strength ->
            val middle = i == 2
            Canvas(Modifier.size(if (middle) 112.dp else 58.dp).graphicsLayer { alpha = strength }.clip(if (middle) Box14 else SmallBox).background(colors.card).border(1.dp, colors.line, if (middle) Box14 else SmallBox)) {
                if (!middle) {
                    // The ones before and after it, too far away to be seen well.
                    drawRect(colors.raised, Offset(0f, size.height * (0.56f + 0.05f * (i % 2))), Size(size.width, size.height))
                    drawRect(colors.pressed, Offset(size.width * (0.2f + 0.12f * i), size.height * 0.24f), Size(size.width * 0.16f, size.width * 0.16f))
                    return@Canvas
                }
                val t = now.value
                val made = t.between(0.5f, 3.3f) * (1f - t.between(4.9f, 5.4f))
                val step = size.width / ACROSS
                for (y in 0 until DOWN) for (x in 0 until ACROSS) {
                    val n = noise[y * ACROSS + x]
                    // Blocks settle one after the other, the calm ones first.
                    val own = ((made * 1.6f - n * 0.6f)).coerceIn(0f, 1f)
                    val flicker = abs(sin(n * 40 + (t * 9).toInt() * 1.7f))
                    val gray = lerp(colors.raised, colors.faint, flicker * 0.7f)
                    drawRect(lerp(gray, painted(x, y), own), Offset(x * step, y * step), Size(step + 1, step + 1))
                }
            }
        }
    }
}

private const val ACROSS = 14
private const val DOWN = 14

private fun lerp(a: Color, b: Color, by: Float) = androidx.compose.ui.graphics.lerp(a, b, by)

/** An evening over hills. */
private fun painted(x: Int, y: Int): Color {
    val far = 8 + (sin(x * 0.55f) * 1.4f).toInt()
    val near = 10 + (sin(x * 0.42f + 2.2f) * 1.6f).toInt()
    val sun = (x - 9.5f) * (x - 9.5f) + (y - 4.5f) * (y - 4.5f)
    return when {
        y >= near -> Color(0xFF1F5D43)
        y >= far -> Color(0xFF2F7D5B)
        sun < 5.5f -> Color(0xFFF2B84B)
        y < 3 -> Color(0xFF274B86)
        y < 6 -> Color(0xFF4F78B8)
        else -> Color(0xFFE08E6D)
    }
}

/** A phone, a machine somewhere far away, and what goes to and fro. He sits on the machine and works. */
@Composable
fun RackScene(modifier: Modifier = Modifier) = Box(modifier.size(320.dp, 140.dp).clearAndSetSemantics {}, Alignment.TopCenter) {
    val now = play(length = 6f, rest = 0f, times = 6)
    val colors = look
    Mascot("work", 51.dp, Modifier.offset(x = 74.dp, y = 3.dp), restAfterMs = 36_000)
    Canvas(Modifier.fillMaxSize()) {
        val t = now.value
        val block = 4.dp.toPx()
        fun put(x: Float, y: Float, wide: Float, tall: Float, color: Color) = drawRect(color, Offset(x * block, y * block), Size(wide * block, tall * block))
        // The phone: a frame with its corners taken off, and three lines of a chat.
        put(7f, 13f, 10f, 1f, colors.faint); put(7f, 32f, 10f, 1f, colors.faint); put(6f, 14f, 1f, 18f, colors.faint); put(17f, 14f, 1f, 18f, colors.faint)
        put(7f, 14f, 10f, 18f, colors.card)
        put(11f, 17f, 5f, 2f, colors.raised); put(8f, 21f, 6f, 1f, colors.pressed); put(8f, 23f, 7f, 1f, colors.pressed)
        put(8f, 25f, 1f + 5f * t.between(1.2f, 3f), 1f, colors.blue)
        // The machine: three drawers with their lights.
        for (i in 0..2) {
            val y = 13.5f + i * 7f
            put(47f, y, 20f, 6f, colors.raised); put(46f, y + 1f, 1f, 4f, colors.raised); put(67f, y + 1f, 1f, 4f, colors.raised)
            for (n in 0..3) put(56f + n * 2.5f, y + 2f, 1.5f, 2f, colors.pressed)
            val busy = ((t * (3 + i)).toInt() + i) % 3 != 0
            put(49f, y + 2f, 1.5f, 2f, colors.green); put(52f, y + 2f, 1.5f, 2f, if (busy) colors.blue else colors.pressed)
        }
        // What is asked goes over, and what was done comes back.
        for (i in 0 until 9) put(20f + i * 2.8f, 22.5f, 1f, 1f, colors.pressed)
        val over = t.between(0.2f, 1.5f)
        val home = t.between(3.6f, 5f)
        if (over in 0.02f..0.98f) put(20f + 22.4f * over, 22f, 2f, 2f, colors.blue)
        if (home in 0.02f..0.98f) put(42.4f - 22.4f * home, 22f, 2f, 2f, colors.green)
    }
}

/**
 * Taude's own window on the computer, in small: the pointer goes to the switch, turns it on, and the
 * computer can be reached. Nobody has to read where that is.
 */
@Composable
fun WindowScene(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(206.dp).clearAndSetSemantics {}) {
    val now = play(length = 7f, rest = 5f)
    val on by remember { derivedStateOf { now.value >= PRESSED } }
    val colors = look
    val frame = RoundedCornerShape(topStart = 14.dp)
    // It sits on the window and is glad when it works.
    Mascot(if (on) "done" else "idle", 51.dp, Modifier.align(Alignment.TopEnd).padding(end = 34.dp).offset(y = (-3).dp), after = if (on) "idle" else null)
    Row(Modifier.fillMaxSize().padding(top = 48.dp, start = 20.dp).clip(frame).background(colors.card).border(1.dp, colors.line, frame)) {
        Column(Modifier.width(122.dp).fillMaxHeight().background(colors.ground.copy(alpha = if (colors.dark) 0.45f else 0.5f)).padding(8.dp)) {
            Row(Modifier.padding(start = 6.dp, top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(5.dp)) {
                repeat(3) { Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(colors.pressed)) }
            }
            listOf("General", "Voice", "Linked devices", "Shortcuts").forEach { name ->
                val here = name == "Linked devices"
                Box(Modifier.fillMaxWidth().height(29.dp).clip(RoundedCornerShape(7.dp)).background(if (here) colors.raised else Color.Transparent).padding(horizontal = 8.dp), Alignment.CenterStart) {
                    Words(name, style = Type.tiny, color = if (here) colors.ink else colors.faint, lines = 1)
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(start = 16.dp, top = 14.dp, end = 16.dp)) {
            Words("Linked devices", style = Type.label, lines = 1)
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Words("Let devices connect", Modifier.weight(1f).padding(end = 8.dp), Type.note, lines = 2)
                Switch(on)
            }
            Row(Modifier.padding(top = 10.dp).graphicsLayer { alpha = now.value.between(PRESSED + 0.2f, PRESSED + 0.7f) }, verticalAlignment = Alignment.CenterVertically) {
                StateSquare(colors.green)
                Words("Open on this Wi-Fi", Modifier.padding(start = 7.dp), Type.tiny, colors.soft, 1)
            }
        }
    }
    // The pointer, on its way to the switch.
    val ink = colors.ink
    val rim = colors.page
    Canvas(Modifier.fillMaxSize()) {
        val t = now.value
        val go = t.between(0.7f, PRESSED - 0.25f)
        val leave = t.between(PRESSED + 0.6f, PRESSED + 1.5f)
        val x = size.width - (150.dp.toPx() + (34.dp.toPx() - 150.dp.toPx()) * go) - 26.dp.toPx() * leave
        val y = 176.dp.toPx() + (110.dp.toPx() - 176.dp.toPx()) * go + 46.dp.toPx() * leave
        val press = 1f - 0.18f * (1f - (abs(t - PRESSED) / 0.16f).coerceIn(0f, 1f))
        val u = 1.05.dp.toPx() * press
        val arrow = Path().apply {
            moveTo(x, y)
            lineTo(x, y + 16 * u)
            lineTo(x + 4 * u, y + 12.4f * u)
            lineTo(x + 6.6f * u, y + 18 * u)
            lineTo(x + 9.2f * u, y + 16.8f * u)
            lineTo(x + 6.7f * u, y + 11.4f * u)
            lineTo(x + 11.6f * u, y + 11.2f * u)
            close()
        }
        drawPath(arrow, ink)
        drawPath(arrow, rim, style = Stroke(1.2.dp.toPx()))
    }
}

/** When the pointer presses. */
private const val PRESSED = 2.1f
