// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import app.bleep.text.Face
import app.bleep.text.Role
import app.bleep.text.Term
import app.bleep.text.Tex
import kotlin.math.abs
import kotlin.math.max

/** A piece of a formula that knows its size: how far it goes up and down from the line it stands on. */
class Ink(val wide: Float, val up: Float, val down: Float, private val put: (Canvas, Float, Float) -> Unit) {
    val tall get() = up + down
    fun draw(on: Canvas, x: Float, y: Float) = put(on, x, y)
}

/** Sets formulas with the phone's own letters, the way they are printed in books. */
class Setter(private val size: Float, private val color: Int) {
    private val faces = mapOf(
        Face.UPRIGHT to Typeface.SERIF, Face.SLANTED to Typeface.create(Typeface.SERIF, Typeface.ITALIC), Face.HEAVY to Typeface.create(Typeface.SERIF, Typeface.BOLD),
    )
    private val paints = HashMap<Pair<Face, Float>, Paint>()

    private fun paint(face: Face, scale: Float) = paints.getOrPut(face to scale) {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).also { it.typeface = faces[face]; it.textSize = size * scale; it.color = color }
    }

    private fun stroke(scale: Float) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE; it.strokeWidth = rule(scale); it.color = color; it.strokeJoin = Paint.Join.ROUND; it.strokeCap = Paint.Cap.ROUND }

    private fun rule(scale: Float) = max(1.5f, size * scale * 0.055f)

    /** Where fractions and minus signs have their middle. */
    fun axis(scale: Float) = size * scale * 0.27f

    private fun smaller(scale: Float) = max(scale * 0.7f, 0.5f)

    fun set(term: Term, scale: Float = 1f, open: Boolean = true): Ink = when (term) {
        is Term.Sign -> sign(term, scale, open)
        is Term.Gap -> Ink(size * scale * term.em, 0f, 0f) { _, _, _ -> }
        is Term.Line -> line(term.all, scale, open)
        is Term.Raised -> raised(term, scale, open)
        is Term.Part -> part(term, scale, open)
        is Term.Root -> root(term, scale, open)
        is Term.Fence -> fence(term, scale, open)
        is Term.Grid -> grid(term, scale, open)
        is Term.Marked -> marked(term, scale, open)
        is Term.Stacked -> stacked(set(term.base, scale, open), term.over?.let { set(it, smaller(scale), false) }, term.under?.let { set(it, smaller(scale), false) }, scale)
        is Term.Framed -> framed(term, scale, open)
    }

    private fun words(text: String, paint: Paint): Ink {
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val wide = paint.measureText(text)
        // Slanted letters lean out over their own width.
        val lean = max(0f, bounds.right - wide)
        return Ink(wide + lean, max(0f, -bounds.top.toFloat()), max(0f, bounds.bottom.toFloat())) { on, x, y -> on.drawText(text, x, y, paint) }
    }

    private fun sign(sign: Term.Sign, scale: Float, open: Boolean): Ink {
        if (sign.role == Role.BIG && sign.text.length == 1 || sign.role == Role.INTEGRAL) {
            val paint = paint(Face.UPRIGHT, scale * if (!open) 1.1f else if (sign.role == Role.INTEGRAL) 1.9f else 1.6f)
            val ink = words(sign.text, paint)
            // Big signs stand around the middle, however their letter was drawn.
            val lift = axis(scale) + (ink.down - ink.up) / 2
            return Ink(ink.wide, ink.up + lift, ink.down - lift) { on, x, y -> ink.draw(on, x, y - lift) }
        }
        return words(sign.text, paint(sign.face, scale))
    }

    private fun role(term: Term): Role = when (term) {
        is Term.Sign -> term.role
        is Term.Raised -> role(term.base).let { if (it == Role.RELATION || it == Role.OPERATOR) Role.LETTER else it }
        is Term.Stacked -> role(term.base)
        is Term.Marked -> Role.LETTER
        else -> Role.LETTER
    }

    private fun gap(left: Role, right: Role, scale: Float): Float {
        val big = setOf(Role.BIG, Role.INTEGRAL, Role.NAME)
        // Raised and lowered things stand close.
        val em = when {
            left == Role.COMMA -> 0.17f
            scale < 0.9f -> if (left in big && right == Role.LETTER) 0.1f else 0f
            left == Role.RELATION || right == Role.RELATION -> if (left == right) 0f else 0.28f
            left == Role.OPERATOR || right == Role.OPERATOR -> 0.22f
            left in big && right != Role.OPEN && right != Role.CLOSE || right in big && left != Role.OPEN -> 0.17f
            else -> 0f
        }
        return em * size * scale
    }

    private fun line(all: List<Term>, scale: Float, open: Boolean): Ink {
        if (all.isEmpty()) return Ink(0f, size * scale * 0.5f, 0f) { _, _, _ -> }
        val inks = all.map { set(it, scale, open) }
        val at = FloatArray(all.size)
        var x = 0f
        var before: Role? = null
        all.forEachIndexed { i, term ->
            if (term is Term.Gap) {
                at[i] = x
                x += inks[i].wide
                return@forEachIndexed
            }
            var now = role(term)
            // A sign with nothing to its left belongs to the number after it.
            if (now == Role.OPERATOR && (before == null || before == Role.OPERATOR || before == Role.RELATION || before == Role.OPEN || before == Role.COMMA)) now = Role.LETTER
            before?.let { x += gap(it, now, scale) }
            at[i] = x
            x += inks[i].wide
            before = now
        }
        return Ink(x, inks.maxOf { it.up }, inks.maxOf { it.down }) { on, left, y -> inks.forEachIndexed { i, ink -> ink.draw(on, left + at[i], y) } }
    }

    private fun raised(term: Term.Raised, scale: Float, open: Boolean): Ink {
        val base = set(term.base, scale, open)
        // A prime is drawn high up already.
        if (term.down == null && (term.up as? Term.Sign)?.text?.startsWith("′") == true) {
            val prime = set(term.up, scale, false)
            return Ink(base.wide + prime.wide, max(base.up, prime.up), base.down) { on, x, y -> base.draw(on, x, y); prime.draw(on, x + base.wide, y) }
        }
        val small = smaller(scale)
        val up = term.up?.let { set(it, small, false) }
        val down = term.down?.let { set(it, small, false) }
        val role = role(term.base)
        if (role == Role.BIG && open) return stacked(base, up, down, scale)
        val em = size * scale
        val tall = role == Role.INTEGRAL || base.up > em || base.down > em * 0.4f
        var rise = if (tall) base.up - (up?.up ?: 0f) * 0.6f else max(em * 0.36f, base.up - em * 0.28f)
        var fall = if (tall) base.down + (down?.up ?: 0f) * 0.35f else max(em * 0.17f, base.down + em * 0.1f)
        if (up != null) rise = max(rise, up.down + em * 0.22f)
        if (up != null && down != null) {
            val free = (rise - up.down) - (down.up - fall)
            if (free < em * 0.14f) (em * 0.14f - free).let { rise += it / 2; fall += it / 2 }
        }
        val near = em * 0.04f
        // Below an integral the lower number tucks in under its lean.
        val tuck = if (role == Role.INTEGRAL) base.wide * 0.3f else 0f
        val wide = base.wide + near + max(up?.wide ?: 0f, (down?.wide ?: 0f) - tuck)
        return Ink(wide, max(base.up, up?.let { rise + it.up } ?: 0f), max(base.down, down?.let { fall + it.down } ?: 0f)) { on, x, y ->
            base.draw(on, x, y)
            up?.draw(on, x + base.wide + near, y - rise)
            down?.draw(on, x + base.wide + near - tuck, y + fall)
        }
    }

    private fun stacked(base: Ink, over: Ink?, under: Ink?, scale: Float): Ink {
        val free = size * scale * 0.16f
        val wide = maxOf(base.wide, over?.wide ?: 0f, under?.wide ?: 0f)
        return Ink(wide, base.up + (over?.let { it.tall + free } ?: 0f), base.down + (under?.let { it.tall + free } ?: 0f)) { on, x, y ->
            base.draw(on, x + (wide - base.wide) / 2, y)
            over?.draw(on, x + (wide - over.wide) / 2, y - base.up - free - over.down)
            under?.draw(on, x + (wide - under.wide) / 2, y + base.down + free + under.up)
        }
    }

    private fun part(term: Term.Part, scale: Float, open: Boolean): Ink {
        val small = if (open) max(scale * 0.94f, 0.5f) else smaller(scale)
        val top = set(term.top, small, false)
        val bottom = set(term.bottom, small, false)
        val rule = rule(scale)
        val free = size * scale * if (open) 0.2f else 0.13f
        val axis = axis(scale)
        val wide = max(top.wide, bottom.wide) + size * scale * 0.2f
        val side = size * scale * 0.08f
        val stroke = stroke(scale)
        return Ink(wide + side * 2, axis + rule / 2 + free + top.tall, max(0f, -axis + rule / 2 + free + bottom.tall)) { on, x, y ->
            if (term.line) on.drawLine(x + side, y - axis, x + side + wide, y - axis, stroke)
            top.draw(on, x + side + (wide - top.wide) / 2, y - axis - rule / 2 - free - top.down)
            bottom.draw(on, x + side + (wide - bottom.wide) / 2, y - axis + rule / 2 + free + bottom.up)
        }
    }

    private fun root(term: Term.Root, scale: Float, open: Boolean): Ink {
        val body = set(term.body, scale, false.takeIf { !open } ?: open)
        val em = size * scale
        val up = max(body.up, em * 0.7f) + em * 0.16f
        val down = max(body.down, 0f) + em * 0.04f
        val hook = em * 0.55f
        val index = term.index?.let { set(it, 0.55f * scale, false) }
        val left = index?.let { max(0f, it.wide - hook * 0.45f) } ?: 0f
        val stroke = stroke(scale)
        val tall = up + down
        return Ink(left + hook + body.wide + em * 0.1f, max(up + rule(scale), index?.let { tall * 0.55f - down + it.tall } ?: 0f), down) { on, x, y ->
            val at = x + left
            on.drawPath(Path().apply {
                moveTo(at, y + down - tall * 0.42f)
                lineTo(at + hook * 0.22f, y + down - tall * 0.5f)
                lineTo(at + hook * 0.52f, y + down)
                lineTo(at + hook * 0.92f, y - up)
                lineTo(at + hook + body.wide + em * 0.08f, y - up)
            }, stroke)
            body.draw(on, at + hook, y)
            index?.draw(on, x, y + down - tall * 0.55f - index.down)
        }
    }

    private fun fence(term: Term.Fence, scale: Float, open: Boolean): Ink {
        val body = set(term.body, scale, open)
        val em = size * scale
        val axis = axis(scale)
        // As far up from the middle as down, so it looks straight.
        val half = max(maxOf(body.up - axis, body.down + axis) + em * 0.06f, em * 0.55f)
        val cases = term.body is Term.Grid && term.body.sides == "l"
        val left = side(term.open, half, scale, true).let { if (cases) Ink(it.wide + em * 0.12f, it.up, it.down, it::draw) else it }
        val right = side(term.close, half, scale, false)
        return Ink(left.wide + body.wide + right.wide, max(body.up, axis + half), max(body.down, half - axis)) { on, x, y ->
            left.draw(on, x, y - axis)
            body.draw(on, x + left.wide, y)
            right.draw(on, x + left.wide + body.wide, y - axis)
        }
    }

    /** A bracket as tall as what it holds, around the middle. */
    private fun side(sign: String, half: Float, scale: Float, left: Boolean): Ink {
        if (sign.isEmpty()) return Ink(0f, 0f, 0f) { _, _, _ -> }
        val em = size * scale
        val stroke = stroke(scale).also { it.strokeWidth *= if (half > em) 1.25f else 1.1f }
        val room = em * 0.07f
        val wide = when (sign) {
            "|", "∣" -> em * 0.1f
            "‖", "∥" -> em * 0.24f
            "(", ")" -> em * 0.2f + half * 0.12f
            "{", "}" -> em * 0.3f + half * 0.06f
            "⟨", "⟩" -> em * 0.18f + half * 0.1f
            else -> em * 0.22f
        }
        return Ink(wide + room * 2, half, half) { on, at, y ->
            val x = at + room
            // Drawn as an opening one; the closing one is its mirror.
            val turned = sign in setOf(")", "]", "}", "⟩", "⌋", "⌉")
            fun px(share: Float) = x + wide * if (turned) 1 - share else share
            val path = Path()
            when (sign) {
                "|", "∣" -> { path.moveTo(px(0.5f), y - half); path.lineTo(px(0.5f), y + half) }
                "‖", "∥" -> { path.moveTo(px(0.2f), y - half); path.lineTo(px(0.2f), y + half); path.moveTo(px(0.8f), y - half); path.lineTo(px(0.8f), y + half) }
                "(", ")" -> { path.moveTo(px(1f), y - half); path.cubicTo(px(-0.15f), y - half * 0.45f, px(-0.15f), y + half * 0.45f, px(1f), y + half) }
                "[", "]" -> { path.moveTo(px(1f), y - half); path.lineTo(px(0.15f), y - half); path.lineTo(px(0.15f), y + half); path.lineTo(px(1f), y + half) }
                "⌊", "⌋" -> { path.moveTo(px(0.15f), y - half); path.lineTo(px(0.15f), y + half); path.lineTo(px(1f), y + half) }
                "⌈", "⌉" -> { path.moveTo(px(1f), y - half); path.lineTo(px(0.15f), y - half); path.lineTo(px(0.15f), y + half) }
                "⟨", "⟩" -> { path.moveTo(px(1f), y - half); path.lineTo(px(0.05f), y); path.lineTo(px(1f), y + half) }
                "{", "}" -> {
                    val curl = minOf(half * 0.45f, em * 0.32f)
                    path.moveTo(px(1f), y - half)
                    path.quadTo(px(0.5f), y - half, px(0.5f), y - half + curl)
                    path.lineTo(px(0.5f), y - curl * 0.7f)
                    path.quadTo(px(0.5f), y, px(0f), y)
                    path.quadTo(px(0.5f), y, px(0.5f), y + curl * 0.7f)
                    path.lineTo(px(0.5f), y + half - curl)
                    path.quadTo(px(0.5f), y + half, px(1f), y + half)
                }
                else -> { path.moveTo(px(if (left) 0.2f else 0.8f), y + half); path.lineTo(px(if (left) 0.8f else 0.2f), y - half) }
            }
            on.drawPath(path, stroke)
        }
    }

    private fun grid(term: Term.Grid, scale: Float, open: Boolean): Ink {
        val columns = term.rows.maxOf { it.size }
        val cells = term.rows.map { row -> row.map { set(it, scale, open && term.sides != "c") } }
        val em = size * scale
        val widths = FloatArray(columns) { c -> cells.maxOf { row -> row.getOrNull(c)?.wide ?: 0f } }
        val ups = cells.map { row -> max(row.maxOf { it.up }, em * 0.65f) }
        val downs = cells.map { row -> max(row.maxOf { it.down }, em * 0.2f) }
        val between = em * 0.32f
        val pairs = term.sides == "rl"
        fun space(c: Int) = if (c == 0) 0f else if (pairs) if (c % 2 == 1) em * 0.28f else em * 1.6f else em * 0.8f
        val wide = widths.sum() + (0 until columns).sumOf { space(it).toDouble() }.toFloat()
        val tall = ups.sum() + downs.sum() + between * (cells.size - 1)
        val up = tall / 2 + axis(scale)
        return Ink(wide, up, tall - up) { on, left, y ->
            var top = y - up
            cells.forEachIndexed { r, row ->
                val stand = top + ups[r]
                var x = left
                row.forEachIndexed { c, cell ->
                    x += space(c)
                    val free = widths[c] - cell.wide
                    val side = term.sides.getOrElse(if (pairs) c % 2 else c) { term.sides.last() }
                    cell.draw(on, x + when (side) { 'l' -> 0f; 'r' -> free; else -> free / 2 }, stand)
                    x += widths[c]
                }
                top = stand + downs[r] + between
            }
        }
    }

    private fun marked(term: Term.Marked, scale: Float, open: Boolean): Ink {
        val body = set(term.body, scale, open)
        val em = size * scale
        val free = em * 0.1f
        val tall = when (term.mark) { "-" -> 0f; "." , ".." -> em * 0.08f; "{" -> em * 0.24f; else -> em * 0.17f }
        val stroke = stroke(scale)
        val extra = free + tall + stroke.strokeWidth
        return Ink(body.wide, body.up + if (term.under) 0f else extra, body.down + if (term.under) extra else 0f) { on, x, y ->
            body.draw(on, x, y)
            // Everything is drawn for above; below it hangs upside down.
            val turn = if (term.under) 1f else -1f
            val foot = if (term.under) y + body.down + free else y - body.up - free
            val middle = x + body.wide / 2
            val half = when (term.mark) { "-", "{", ">" -> max(body.wide / 2, em * 0.2f); else -> (body.wide / 2).coerceIn(em * 0.14f, em * 0.5f) }
            val path = Path()
            when (term.mark) {
                "-" -> { path.moveTo(middle - half, foot); path.lineTo(middle + half, foot) }
                "^" -> { path.moveTo(middle - half, foot); path.lineTo(middle, foot + turn * tall); path.lineTo(middle + half, foot) }
                "v" -> { path.moveTo(middle - half, foot + turn * tall); path.lineTo(middle, foot); path.lineTo(middle + half, foot + turn * tall) }
                ">" -> {
                    val line = foot + turn * tall / 2
                    path.moveTo(middle - half, line); path.lineTo(middle + half, line)
                    path.moveTo(middle + half - em * 0.13f, line - tall / 2); path.lineTo(middle + half, line); path.lineTo(middle + half - em * 0.13f, line + tall / 2)
                }
                "~" -> { path.moveTo(middle - half, foot + turn * tall * 0.4f); path.cubicTo(middle - half * 0.3f, foot + turn * tall * 1.5f, middle + half * 0.3f, foot - turn * tall * 0.6f, middle + half, foot + turn * tall * 0.6f) }
                "'" -> { path.moveTo(middle - em * 0.05f, foot); path.lineTo(middle + em * 0.09f, foot + turn * tall) }
                "`" -> { path.moveTo(middle + em * 0.05f, foot); path.lineTo(middle - em * 0.09f, foot + turn * tall) }
                "{" -> {
                    val line = foot + turn * tall * 0.5f
                    path.moveTo(middle - half, foot)
                    path.quadTo(middle - half, line, middle - half + tall * 0.6f, line)
                    path.lineTo(middle - tall * 0.5f, line)
                    path.quadTo(middle, line, middle, foot + turn * tall)
                    path.quadTo(middle, line, middle + tall * 0.5f, line)
                    path.lineTo(middle + half - tall * 0.6f, line)
                    path.quadTo(middle + half, line, middle + half, foot)
                }
                else -> {
                    val dot = Paint(stroke).also { it.style = Paint.Style.FILL }
                    val at = if (term.mark == "..") listOf(-0.12f, 0.12f) else listOf(0f)
                    at.forEach { on.drawCircle(middle + it * em, foot + turn * em * 0.04f, em * 0.055f, dot) }
                }
            }
            on.drawPath(path, stroke)
        }
    }

    private fun framed(term: Term.Framed, scale: Float, open: Boolean): Ink {
        val body = set(term.body, scale, open)
        val room = size * scale * 0.3f
        val stroke = stroke(scale)
        return Ink(body.wide + room * 2, body.up + room, body.down + room) { on, x, y ->
            on.drawRoundRect(x + stroke.strokeWidth, y - body.up - room + stroke.strokeWidth, x + body.wide + room * 2 - stroke.strokeWidth, y + body.down + room - stroke.strokeWidth, room / 2, room / 2, stroke)
            body.draw(on, x + room, y)
        }
    }
}

/** A formula on a line of its own, or inside a sentence when [middle] says that its middle sits on the line's middle. */
@Composable
fun FormulaView(tex: String, term: Term, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier, open: Boolean = true) {
    val density = LocalDensity.current
    val pixels = with(density) { fontSize.toPx() }
    val ink = remember(term, pixels, color, open) { Setter(pixels, color.toArgb()).set(term, open = open) }
    val said = remember(tex) { Tex.plain(tex) }
    Spacer(
        modifier.size(with(density) { ink.wide.toDp() }, with(density) { ink.tall.toDp() }).semantics { contentDescription = said }
            .drawBehind { drawIntoCanvas { ink.draw(it.nativeCanvas, 0f, ink.up) } },
    )
}

/** How large a formula inside a sentence is, measured around the middle of the letters next to it. */
fun formulaRoom(term: Term, pixels: Float): Pair<Float, Float> {
    val setter = Setter(pixels, 0)
    val ink = setter.set(term, open = false)
    val axis = setter.axis(1f)
    return ink.wide to 2 * max(abs(ink.up - axis), abs(ink.down + axis))
}
