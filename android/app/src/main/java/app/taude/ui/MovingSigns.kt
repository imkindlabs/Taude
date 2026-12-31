// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import app.taude.data.Tabs
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The signs of the tabs, each cut into the parts that move. A finger on a sign lifts it a little and draws its
 * parts slowly out of place; letting go lets them spring back, one just after the other. At rest a sign looks
 * exactly as it does everywhere else.
 */
@Stable
class SignMoves {
    /** How far the parts are out of place, before they are let go. */
    internal val drawn = Animatable(0f)

    /** Seconds since they were let go. */
    internal var since by mutableFloatStateOf(0f)

    /** Where a part is that starts [after] seconds later than the first: 1 out of place, 0 at rest, and for a moment a little beyond. */
    fun at(after: Float = 0f): Float = drawn.value * springBack(since - after)
}

private const val STIFF = 21f
private const val DAMPED = 0.56f
private const val LONGEST = 0.75f

/** From 1 to 0 like something on a spring. */
internal fun springBack(seconds: Float): Float {
    if (seconds <= 0f) return 1f
    val turn = STIFF * sqrt(1 - DAMPED * DAMPED)
    return exp(-DAMPED * STIFF * seconds) * (cos(turn * seconds) + DAMPED * STIFF / turn * sin(turn * seconds))
}

/** Follows a finger that is on a sign ([held]) and lets go each time [played] goes up. */
@Composable
fun signMoves(held: Boolean, played: Int): SignMoves {
    val moves = remember { SignMoves() }
    val calm = still
    val seen = remember { intArrayOf(played) }
    LaunchedEffect(held, played, calm) {
        // Touched again while they still spring back: they go on from where they are.
        val here = moves.at()
        moves.since = 0f
        moves.drawn.snapTo(here)
        when {
            calm -> moves.drawn.snapTo(0f)
            held -> {
                moves.drawn.animateTo(1f, tween(280, easing = LinearOutSlowInEasing))
            }
            played > seen[0] -> {
                seen[0] = played
                // A quick tap has not drawn them out yet.
                moves.drawn.animateTo(1f, tween((80 * (1f - here)).toInt().coerceAtLeast(0), easing = FastOutSlowInEasing))
                val from = withFrameNanos { it }
                while (moves.since < LONGEST) moves.since = withFrameNanos { it - from } / 1e9f
                moves.drawn.snapTo(0f)
                moves.since = 0f
            }
            else -> {
                seen[0] = played
                moves.drawn.animateTo(0f, spring(1f, 500f))
            }
        }
    }
    return moves
}

/** The sign named [name]: a line drawing that fills as [chosen] goes to 1. [ground] shows through the filled one. */
@Composable
fun MovingSign(name: String, held: Boolean, played: Int, chosen: () -> Float, ground: Color, line: Color = look.soft, fill: Color = look.ink, high: Boolean = true) {
    val moves = signMoves(held, played)
    // Up and a little larger, from its foot: it comes towards the finger instead of swelling on all sides.
    val lift = animateFloatAsState(if (held && !still) 1f else 0f, if (held) tween(320, easing = LinearOutSlowInEasing) else spring(0.5f, 420f), label = "lift")
    Box(
        Modifier.size(24.dp).graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleX = 1f + 0.12f * lift.value
            scaleY = scaleX
            translationY = (if (high) -4 else -2).dp.toPx() * lift.value
        },
    ) { SignAt(SIGNS.getValue(name), moves, chosen, ground, line, fill) }
}

@Composable
internal fun SignAt(sign: SignParts, moves: SignMoves, chosen: () -> Float, ground: Color, line: Color, fill: Color) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - chosen() }) { sign.line.forEach { draw(it, line, moves) } }
    if (sign.solid.isNotEmpty()) Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = chosen() }) {
        sign.solid.forEach { draw(it, fill, moves) }
        sign.cut.forEach { draw(it, ground, moves) }
    }
}

private fun DrawScope.draw(part: SignPart, color: Color, moves: SignMoves) = scale(size.width / 24f, Offset.Zero) {
    val path = part.at(moves)
    if (part.full) drawPath(path, color)
    drawPath(path, color, style = LINE)
}

private val LINE = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** A part of a sign: where it is at rest, and what [move] does to it when it is out of place. Lines stay as thick as they are. */
internal class SignPart(drawing: String, val full: Boolean = false, private val after: Float = 0f, private val move: (Matrix.(Float) -> Unit)? = null) {
    private val rest by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(drawing).toPath() }
    private val moved by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private val how = Matrix()

    fun at(moves: SignMoves): Path {
        val out = if (move == null) 0f else moves.at(after)
        if (out == 0f) return rest
        how.reset()
        move?.invoke(how, out)
        moved.rewind()
        moved.addPath(rest)
        moved.transform(how)
        return moved
    }
}

internal class SignParts(val line: List<SignPart>, val solid: List<SignPart> = emptyList(), val cut: List<SignPart> = emptyList())

private fun Matrix.about(x: Float, y: Float, change: Matrix.() -> Unit) {
    translate(x, y)
    change()
    translate(-x, -y)
}

/** Two short round strokes: a circle this small would keep a hole in its middle. */
private fun dot(x: Float, after: Float) = SignPart("M${x - 0.4f} 12H${x + 0.4f} M$x 11.6V12.4", after = after) { translate(0f, -3f * it) }

internal val SIGNS: Map<String, SignParts> by lazy(LazyThreadSafetyMode.NONE) {
    mapOf(
        // The bubble pops out of its tail, and the dots drop into it one after the other.
        Tabs.CHAT to run {
            val bubble = "M12 21.5C17.2467 21.5 21.5 17.2467 21.5 12C21.5 6.75329 17.2467 2.5 12 2.5C6.75329 2.5 2.5 6.75329 2.5 12C2.5 13.3377 2.66372 14.5604 3.1189 15.6954C3.81756 17.4374 3.68195 18.9241 2.5 20.5C3.86146 21.1644 5.86811 21.1419 7 20.0725C8.45323 20.9748 10.1636 21.5 12 21.5Z"
            val pop: Matrix.(Float) -> Unit = { about(3.5f, 20.5f) { scale(1f - 0.09f * it, 1f - 0.09f * it) } }
            val dots = listOf(dot(7.6f, 0f), dot(12f, 0.06f), dot(16.4f, 0.12f))
            SignParts(listOf(SignPart(bubble, move = pop)) + dots, listOf(SignPart(bubble, true, move = pop)), dots)
        },
        // The two arrows stand wide apart and close in on the stroke, which leans further until they have it.
        Tabs.CODE to run {
            val frame = "M2.5 12C2.5 7.52166 2.5 5.28249 3.89124 3.89124C5.28249 2.5 7.52166 2.5 12 2.5C16.4783 2.5 18.7175 2.5 20.1088 3.89124C21.5 5.28249 21.5 7.52166 21.5 12C21.5 16.4783 21.5 18.7175 20.1088 20.1088C18.7175 21.5 16.4783 21.5 12 21.5C7.52166 21.5 5.28249 21.5 3.89124 20.1088C2.5 18.7175 2.5 16.4783 2.5 12Z"
            val signs = listOf(
                SignPart("M8 10L6.77346 11.0572C6.25782 11.5016 6 11.7239 6 12C6 12.2761 6.25782 12.4984 6.77346 12.9428L8 14") { translate(-1.9f * it, 0f) },
                SignPart("M16 10L17.2265 11.0572C17.7422 11.5016 18 11.7239 18 12C18 12.2761 17.7422 12.4984 17.2265 12.9428L16 14") { translate(1.9f * it, 0f) },
                SignPart("M13 9L11 15", after = 0.03f) { about(12f, 12f) { rotateZ(20f * it); scale(1f, 1f + 0.18f * it) } },
            )
            val wide: Matrix.(Float) -> Unit = { about(12f, 12f) { scale(1f + 0.07f * it, 1f + 0.02f * it) } }
            SignParts(listOf(SignPart(frame, move = wide)) + signs, listOf(SignPart(frame, true, move = wide)), signs)
        },
        // The hills grow out of the ground, and then the sun comes up behind them.
        Tabs.IMAGES to run {
            val frame = "M3.69797 19.7472C2.5 18.3446 2.5 16.2297 2.5 12C2.5 7.77027 2.5 5.6554 3.69797 4.25276C3.86808 4.05358 4.05358 3.86808 4.25276 3.69797C5.6554 2.5 7.77027 2.5 12 2.5C16.2297 2.5 18.3446 2.5 19.7472 3.69797C19.9464 3.86808 20.1319 4.05358 20.302 4.25276C21.5 5.6554 21.5 7.77027 21.5 12C21.5 16.2297 21.5 18.3446 20.302 19.7472C20.1319 19.9464 19.9464 20.1319 19.7472 20.302C18.3446 21.5 16.2297 21.5 12 21.5C7.77027 21.5 5.6554 21.5 4.25276 20.302C4.05358 20.1319 3.86808 19.9464 3.69797 19.7472Z"
            val inside = listOf(
                SignPart("M3 16L7.46967 11.5303C7.80923 11.1908 8.26978 11 8.75 11C9.23022 11 9.69077 11.1908 10.0303 11.5303L14 15.5M15.5 17L14 15.5M21 16L18.5303 13.5303C18.1908 13.1908 17.7302 13 17.25 13C16.7698 13 16.3092 13.1908 15.9697 13.5303L14 15.5") { about(12f, 16.5f) { scale(1f, 1f - 0.5f * it) } },
                SignPart("M15.5 8C15.7761 8 16 7.77614 16 7.5C16 7.22386 15.7761 7 15.5 7M15.5 8C15.2239 8 15 7.77614 15 7.5C15 7.22386 15.2239 7 15.5 7M15.5 8V7", after = 0.06f) { translate(0f, 3.6f * it) },
            )
            SignParts(listOf(SignPart(frame)) + inside, listOf(SignPart(frame, true)), inside)
        },
        // The front sheet is held up a little; it is put down, and its lines are written.
        Tabs.FILES to run {
            val sheet = "M14.4998 19H12.4998C9.67139 19 8.25718 19 7.3785 18.1213C6.49982 17.2426 6.49982 15.8284 6.49982 13V8C6.49982 5.17157 6.49982 3.75736 7.3785 2.87868C8.25718 2 9.67139 2 12.4998 2H13.843C14.6605 2 15.0692 2 15.4368 2.15224C15.8043 2.30448 16.0933 2.59351 16.6714 3.17157L19.3282 5.82843C19.9063 6.40648 20.1953 6.69552 20.3476 7.06306C20.4998 7.4306 20.4998 7.83935 20.4998 8.65685V13C20.4998 15.8284 20.4998 17.2426 19.6211 18.1213C18.7425 19 17.3282 19 14.4998 19Z"
            val behind = "M6.49945 5C4.8426 5 3.49945 6.34315 3.49945 8V16C3.49945 18.8285 3.49945 20.2427 4.37813 21.1213C5.25681 22 6.67102 22 9.49945 22H14.4998C16.1566 22 17.4998 20.6568 17.4998 19"
            val up: Matrix.(Float) -> Unit = { translate(0.9f * it, -1.3f * it) }
            fun written(line: String, after: Float) = SignPart(line, after = after) { translate(0.9f * it, -1.3f * it); about(10f, 0f) { scale(1f - 0.85f * it.coerceAtLeast(0f), 1f) } }
            val inside = listOf(
                SignPart("M14.9998 2.5V3.5C14.9998 5.38562 14.9998 6.32843 15.5856 6.91421C16.1714 7.5 17.1142 7.5 18.9998 7.5H19.9998", move = up),
                written("M10 11H14", 0.05f), written("M10 15H17", 0.11f),
            )
            val back = SignPart(behind, after = 0.03f) { translate(-0.5f * it, 0.5f * it) }
            SignParts(listOf(back, SignPart(sheet, move = up)) + inside, listOf(back, SignPart(sheet, true, move = up)), inside)
        },
        // The hands are wound back and spring to the hour, the long one further than the short one.
        Tabs.TASKS to run {
            val face = "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0Z"
            val hands = listOf(
                SignPart("M12 12L14 14", after = 0.04f) { about(12f, 12f) { rotateZ(-45f * it) } },
                SignPart("M12 8V12") { about(12f, 12f) { rotateZ(-125f * it) } },
            )
            SignParts(listOf(SignPart(face)) + hands, listOf(SignPart(face, true)), hands)
        },
        // It is opened.
        Tabs.COMPUTER to run {
            val lid = "M20.4999 16.5V8.5C20.4999 6.14298 20.4999 4.96447 19.7676 4.23223C19.0354 3.5 17.8569 3.5 15.4999 3.5H8.49988C6.14286 3.5 4.96434 3.5 4.23211 4.23223C3.49988 4.96447 3.49988 6.14298 3.49988 8.5V16.5"
            val keys = "M21.9841 20.5H2.01567C1.63273 20.5 1.38367 20.1088 1.55493 19.7764L3.49988 16.5H20.4999L22.4448 19.7764C22.6161 20.1088 22.367 20.5 21.9841 20.5Z"
            val open: Matrix.(Float) -> Unit = { about(12f, 16.5f) { scale(1f - 0.02f * it, 1f - 0.5f * it) } }
            SignParts(listOf(SignPart(lid, move = open), SignPart(keys)), listOf(SignPart(lid + "Z", true, move = open), SignPart(keys, true)), listOf(SignPart("M4.5 16.5H19.5")))
        },
        // The lid stands open and falls shut.
        Tabs.MODELS to run {
            // It lands on the box and bounces up again instead of going through it.
            val off: Matrix.(Float) -> Unit = { about(20.5f, 7f) { rotateZ(15f * abs(it)) } }
            val sit: Matrix.(Float) -> Unit = { about(12f, 21.5f) { scale(1f, 1f + 0.05f * it) } }
            SignParts(
                listOf(
                    SignPart("M12 22C11.1818 22 10.4002 21.6698 8.83693 21.0095C4.94564 19.3657 3 18.5438 3 17.1613C3 16.7742 3 10.0645 3 7M12 22C12.8182 22 13.5998 21.6698 15.1631 21.0095C19.0544 19.3657 21 18.5438 21 17.1613V7M12 22L12 11.3548M6 12L8 13", move = sit),
                    SignPart("M8.32592 9.69138L5.40472 8.27785C3.80157 7.5021 3 7.11423 3 6.5C3 5.88577 3.80157 5.4979 5.40472 4.72215L8.32592 3.30862C10.1288 2.43621 11.0303 2 12 2C12.9697 2 13.8712 2.4362 15.6741 3.30862L18.5953 4.72215C20.1984 5.4979 21 5.88577 21 6.5C21 7.11423 20.1984 7.5021 18.5953 8.27785L15.6741 9.69138C13.8712 10.5638 12.9697 11 12 11C11.0303 11 10.1288 10.5638 8.32592 9.69138Z M17 4L7 9", move = off),
                ),
                listOf(SignPart("M3.5 7L12 11.5L20.5 7V17L12 21.5L3.5 17Z", true, move = sit), SignPart("M12 2.5L20.5 7L12 11.5L3.5 7Z", true, move = off)),
                listOf(SignPart("M4.2 7.4L12 11.5L19.8 7.4 M12 11.5V20.8")),
            )
        },
        // A turn of the wheel.
        SETTINGS_SIGN to SignParts(
            listOf(
                SignPart("M3.95631 10.5829L3.03254 9.07084C2.74505 8.60024 2.7389 8.00978 3.01652 7.5333L3.63533 6.47124C3.90953 6.00064 4.41721 5.71571 4.96162 5.7269L6.69131 5.76245C6.92616 5.76728 7.15379 5.68727 7.34333 5.54846C7.79531 5.21745 8.28334 4.93276 8.80042 4.70139C9.01191 4.60675 9.19222 4.45165 9.30469 4.24903L10.1203 2.77965C10.3847 2.30328 10.8865 2.00781 11.4312 2.00781H12.6937C13.2384 2.00781 13.7403 2.30329 14.0047 2.77966L14.8202 4.24902C14.9327 4.45165 15.113 4.60675 15.3245 4.70139C15.8416 4.93274 16.3296 5.2174 16.7815 5.54838C16.9711 5.68718 17.1987 5.76718 17.4336 5.76235L19.1634 5.72676C19.7078 5.71557 20.2155 6.00049 20.4897 6.47111L21.1085 7.53314C21.3862 8.00963 21.38 8.60009 21.0925 9.07068L20.1687 10.5828C20.0481 10.7803 20.002 11.0134 20.0235 11.2439C20.0707 11.7486 20.0707 12.267 20.0235 12.7717C20.002 13.0022 20.0481 13.2353 20.1687 13.4329L21.0924 14.9448C21.3799 15.4154 21.3861 16.0058 21.1084 16.4823L20.4896 17.5444C20.2154 18.015 19.7077 18.2999 19.1633 18.2887L17.4338 18.2531C17.1989 18.2483 16.9713 18.3283 16.7817 18.4671C16.3297 18.7982 15.8416 19.0829 15.3245 19.3142C15.113 19.4089 14.9327 19.564 14.8202 19.7666L14.0047 21.236C13.7403 21.7123 13.2384 22.0078 12.6937 22.0078H11.4312C10.8866 22.0078 10.3847 21.7123 10.1203 21.236L9.30468 19.7665C9.19222 19.5639 9.01191 19.4088 8.80042 19.3142C8.28329 19.0828 7.79519 18.798 7.34316 18.467C7.15362 18.3282 6.92597 18.2482 6.69111 18.253L4.96175 18.2886C4.41733 18.2998 3.90963 18.0148 3.63543 17.5442L3.01663 16.4822C2.739 16.0057 2.74515 15.4152 3.03264 14.9446L3.95631 13.4327C4.07699 13.2351 4.12309 13.002 4.10154 12.7715C4.05437 12.267 4.05438 11.7486 4.10154 11.244C4.12308 11.0135 4.07699 10.7805 3.95631 10.5829Z") { about(12.06f, 12f) { rotateZ(-60f * it) } },
                SignPart("M8.563 12.008a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0Z"),
            ),
        ),
        // The pen is lifted off the paper and set down again.
        NEW_SIGN to SignParts(
            listOf(
                SignPart("M18.9999 13.5C18.9999 16.7875 18.9999 18.4312 18.092 19.5376C17.9258 19.7401 17.7401 19.9258 17.5375 20.092C16.4312 21 14.7874 21 11.4999 21H11C7.22876 21 5.34316 21 4.17159 19.8284C3.00003 18.6569 3 16.7712 3 13V12.5C3 9.21252 3 7.56879 3.90794 6.46244C4.07417 6.2599 4.2599 6.07417 4.46244 5.90794C5.56879 5 7.21252 5 10.5 5"),
                SignPart("M16.4249 4.60509L17.4149 3.6151C18.2351 2.79497 19.5648 2.79497 20.3849 3.6151C21.205 4.43524 21.205 5.76493 20.3849 6.58507L19.3949 7.57506M16.4249 4.60509L9.76558 11.2644C9.25807 11.772 8.89804 12.4078 8.72397 13.1041L8 16L10.8959 15.276C11.5922 15.102 12.228 14.7419 12.7356 14.2344L19.3949 7.57506M16.4249 4.60509L19.3949 7.57506") { about(14f, 10f) { translate(1.5f * it, -1.7f * it); rotateZ(9f * it) } },
            ),
        ),
    )
}

const val SETTINGS_SIGN = "settings"
const val NEW_SIGN = "new"
