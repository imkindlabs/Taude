// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taude.text.Block
import app.taude.text.Formula
import app.taude.text.Item
import app.taude.text.Kind
import app.taude.text.Mark
import app.taude.text.Rich
import app.taude.text.placeOf
import app.taude.text.Side
import app.taude.text.TintKind
import app.taude.text.Tints
import kotlinx.coroutines.delay

/** One block of an answer. [growing] is the last block while the model still writes: its letters fade in. */
@Composable
fun BlockView(block: Block, modifier: Modifier = Modifier, growing: Boolean = false, style: TextStyle = Type.body, color: Color = look.ink) {
    when (block) {
        is Block.Para -> RichText(block.text, modifier, style, color, growing)
        is Block.Head -> RichText(
            block.text, modifier.padding(top = if (block.level <= 2) 8.dp else 4.dp).semantics { heading() },
            when (block.level) {
                1 -> style.copy(fontSize = style.fontSize * 1.3f, lineHeight = style.lineHeight * 1.25f, fontWeight = FontWeight.SemiBold)
                2 -> style.copy(fontSize = style.fontSize * 1.15f, lineHeight = style.lineHeight * 1.1f, fontWeight = FontWeight.SemiBold)
                else -> style.copy(fontWeight = FontWeight.SemiBold)
            },
            color, growing,
        )
        is Block.Code -> CodeBox(block.text, block.language, modifier)
        is Block.Maths -> {
            val term = remember(block.text) { Formula.read(block.text) }
            Box(modifier.fillMaxWidth().keepsDrag().horizontalScroll(rememberScrollState()), Alignment.Center) {
                FormulaView(block.text, term, style.fontSize * 1.12f, color, Modifier.padding(vertical = 6.dp, horizontal = 8.dp))
            }
        }
        is Block.Items -> Column(modifier, Arrangement.spacedBy(if (block.loose) 10.dp else 5.dp)) {
            block.items.forEachIndexed { i, item -> ItemView(item, growing && i == block.items.lastIndex, style, color) }
        }
        is Block.Quote -> Row(modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(look.line))
            Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(8.dp)) {
                block.blocks.forEachIndexed { i, inner -> BlockView(inner, growing = growing && i == block.blocks.lastIndex, style = style, color = look.soft) }
            }
        }
        is Block.Table -> TableView(block, modifier, style)
        Block.Rule -> Box(modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(look.line))
    }
}

@Composable
private fun ItemView(item: Item, growing: Boolean, style: TextStyle, color: Color) = Row {
    when {
        item.done != null -> Box(
            Modifier.padding(top = 4.dp).size(16.dp).clip(RoundedCornerShape(4.dp))
                .background(if (item.done) look.blueFill else Color.Transparent).border(1.dp, if (item.done) look.blueFill else look.faint, RoundedCornerShape(4.dp)),
            Alignment.Center,
        ) { if (item.done) Sign(Icons.Tick, color = Color.White, size = 12.dp) }
        item.number != null -> Words("${item.number}.", Modifier.widthIn(min = 20.dp), style, look.soft)
        else -> Box(Modifier.padding(top = 9.dp, start = 5.dp).size(5.dp).clip(orRound(1.dp)).background(look.soft))
    }
    Spacer(Modifier.width(if (item.number != null) 6.dp else 11.dp))
    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
        item.blocks.forEachIndexed { i, inner -> BlockView(inner, growing = growing && i == item.blocks.lastIndex, style = style, color = color) }
    }
}

/** How many letters at the end of growing text are still fading in. */
private const val FADE = 16

@Composable
fun RichText(rich: Rich, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = look.ink, growing: Boolean = false) {
    val colors = look
    val context = LocalContext.current
    // Formulas that need more than letters in a row are drawn in their place.
    val pixels = with(LocalDensity.current) { style.fontSize.toPx() }
    val most = with(LocalDensity.current) { 300.dp.toPx() }
    val density = LocalDensity.current
    val drawn = remember(rich, pixels) {
        rich.marks.filter { it.kind == Kind.MATHS }.mapNotNull { mark ->
            val term = Formula.read(mark.link)
            val plain = rich.text.substring(mark.start, mark.end)
            if (Formula.isFlat(term) && '^' !in plain && '_' !in plain) return@mapNotNull null
            val (wide, tall) = formulaRoom(term, pixels)
            if (wide > most) null else Triple(mark, term, with(density) { Placeholder(wide.toSp(), tall.toSp(), PlaceholderVerticalAlign.TextCenter) })
        }
    }
    val pictures = remember(drawn, style, color) {
        drawn.associate { (mark, term, room) -> "f${mark.start}" to InlineTextContent(room) { Box(Modifier.fillMaxSize(), Alignment.Center) { FormulaView(mark.link, term, style.fontSize, color, open = false) } } }
    }
    val inPlace = remember(drawn) { drawn.map { it.first } }
    val app = hub
    val whole = remember(rich, colors, inPlace) { rich.shown(colors, inPlace = inPlace) { follow(app, context, it) } }
    val length = rich.text.length
    val aim by rememberUpdatedState(length)
    var seen by remember { mutableFloatStateOf(if (growing) (length - 40).coerceAtLeast(0).toFloat() else Float.MAX_VALUE) }
    val calm = still
    if (growing || seen < length + FADE) {
        LaunchedEffect(growing) {
            if (calm) {
                seen = Float.MAX_VALUE
                return@LaunchedEffect
            }
            if (seen == Float.MAX_VALUE) seen = aim.toFloat() + FADE
            var last = withFrameNanos { it }
            while (growing || seen < aim + FADE) {
                val now = withFrameNanos { it }
                val behind = aim + FADE - seen
                // Quicker when more is waiting, so it never falls behind the model.
                if (behind > 0) seen += minOf(behind, (30f + behind * 4f) * (now - last) / 1e9f)
                last = now
                delay(30)
            }
        }
    }
    val text = if (seen >= length + FADE) whole else remember(whole, seen.toInt()) {
        buildAnnotatedString {
            // What is behind code must not show before the code itself.
            append(rich.shown(colors, upTo = seen.toInt(), inPlace = inPlace) { follow(app, context, it) })
            val clear = (seen - FADE).toInt().coerceIn(0, length)
            for (i in clear until minOf(length, seen.toInt())) addStyle(SpanStyle(color = color.copy(alpha = ((seen - i) / FADE).coerceIn(0.05f, 1f))), i, i + 1)
            if (seen < length) addStyle(SpanStyle(color = Color.Transparent), seen.toInt(), length)
        }
    }
    val codes = remember(rich) { rich.marks.filter { it.kind == Kind.CODE && it.end > it.start } }
    val saying = LocalSaying.current
    val said = remember(rich, saying) { saying?.let { placeOf(rich.text, it) } }
    if (codes.isEmpty() && said == null) return BasicText(text, modifier, style.copy(color = color), inlineContent = pictures)
    var placed by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        text,
        modifier.drawBehind {
            val now = placed ?: return@drawBehind
            if (said != null && said.first < seen) lineBoxes(now, said.first, minOf(said.last + 1, seen.toInt().coerceAtMost(length)), colors.ink.copy(alpha = 0.11f))
            // What is behind code must not show before the code itself.
            for (mark in codes) if (mark.start < seen) codeBoxes(now, mark.start, minOf(mark.end, seen.toInt().coerceAtMost(length)), colors)
        },
        style.copy(color = color), inlineContent = pictures, onTextLayout = { placed = it },
    )
}

/** A wash behind some of the words, one on every line they run over. */
private fun DrawScope.lineBoxes(text: TextLayoutResult, start: Int, end: Int, color: Color) {
    if (start >= end || end > text.layoutInput.text.length) return
    for (line in text.getLineForOffset(start)..text.getLineForOffset(end - 1)) {
        val from = maxOf(start, text.getLineStart(line))
        val to = minOf(end, text.getLineEnd(line, visibleEnd = true))
        if (from >= to) continue
        val a = text.getBoundingBox(from)
        val z = text.getBoundingBox(to - 1)
        val left = minOf(a.left, z.left) - 2.dp.toPx()
        drawRoundRect(color, Offset(left, text.getLineTop(line) + 1.dp.toPx()), Size(maxOf(a.right, z.right) + 2.dp.toPx() - left, text.getLineBottom(line) - text.getLineTop(line) - 2.dp.toPx()), CornerRadius(3.dp.toPx()))
    }
}

/** A small box around code between other words, one on every line it runs over. */
private fun DrawScope.codeBoxes(text: TextLayoutResult, start: Int, end: Int, colors: Colors) {
    val last = text.layoutInput.text.length
    if (start >= end || end > last) return
    val round = CornerRadius(6.dp.toPx())
    for (line in text.getLineForOffset(start)..text.getLineForOffset(end - 1)) {
        val from = maxOf(start, text.getLineStart(line))
        val to = minOf(end, text.getLineEnd(line, visibleEnd = true))
        if (from >= to) continue
        val a = text.getBoundingBox(from)
        val z = text.getBoundingBox(to - 1)
        val spare = if (to == end && android.os.Build.VERSION.SDK_INT < 35) 3.sp.toPx() else 0f
        val left = minOf(a.left, z.left) - 3.dp.toPx()
        val right = maxOf(a.right, z.right) - spare + 3.dp.toPx()
        val middle = (text.getLineTop(line) + text.getLineBottom(line)) / 2
        val half = (text.layoutInput.style.fontSize.toPx() * 0.66f)
        val at = Offset(left, middle - half)
        val size = Size(right - left, half * 2)
        drawRoundRect(colors.raised.copy(alpha = if (colors.dark) 0.62f else 0.8f), at, size, round)
        drawRoundRect(colors.line, at, size, round, style = Stroke(1.dp.toPx()))
    }
}

fun Rich.shown(colors: Colors, upTo: Int = Int.MAX_VALUE, inPlace: List<Mark> = emptyList(), open: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var at = 0
    // What stands in for a drawn formula is exactly as long as its text, so no mark has to move.
    for (mark in inPlace) if (mark.start >= at && mark.start < upTo) {
        append(text.substring(at, mark.start))
        appendInlineContent("f${mark.start}", text.substring(mark.start, mark.end))
        at = mark.end
    }
    append(text.substring(at))
    for (mark in marks) when (mark.kind) {
        Kind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), mark.start, mark.end)
        Kind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), mark.start, mark.end)
        Kind.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.soft), mark.start, mark.end)
        Kind.CODE -> {
            addStyle(SpanStyle(fontFamily = Mono, fontSize = 14.sp, fontFeatureSettings = "calt 0, liga 0"), mark.start, mark.end)
            addStyle(SpanStyle(color = colors.blue), mark.start, mark.end)
            // Room for the edge of the box that is drawn around it. Newer phones put half of the space on each side of a letter.
            val halves = android.os.Build.VERSION.SDK_INT >= 35
            val gap = SpanStyle(letterSpacing = if (halves) 6.sp else 3.sp)
            if (mark.start > 0 && text[mark.start - 1] != '\n') addStyle(gap, mark.start - 1, mark.start)
            if (!halves) addStyle(gap, mark.end - 1, mark.end)
            else if (mark.end < text.length && text[mark.end] != '\n') addStyle(gap, mark.end, mark.end + 1)
            // Models like to write the address of a website as code. It opens all the same.
            val said = text.substring(mark.start, mark.end)
            if (LocalPage.of(said) != null) addLink(LinkAnnotation.Clickable(said, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { open(said) }, mark.start, mark.end)
        }
        Kind.MATHS -> addStyle(SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontStyle = FontStyle.Italic), mark.start, mark.end)
        Kind.LINK -> addLink(
            LinkAnnotation.Clickable(mark.link, TextLinkStyles(SpanStyle(color = colors.blue, textDecoration = TextDecoration.Underline))) { open(mark.link) },
            mark.start, mark.end,
        )
    }
}

/** Only web pages and mail open from an answer: a model must not be able to start other apps. */
fun openLink(context: Context, link: String) {
    val uri = Uri.parse(link)
    if (uri.scheme !in setOf("http", "https", "mailto")) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun copyText(context: Context, text: String) =
    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Taude", text))

fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun coloured(code: String, language: String, colors: Colors): AnnotatedString = buildAnnotatedString {
    append(code)
    for (tint in Tints.of(code, language)) {
        val style = when (tint.kind) {
            TintKind.KEY -> SpanStyle(color = colors.words.key)
            TintKind.TEXT -> SpanStyle(color = colors.words.text)
            TintKind.NUMBER -> SpanStyle(color = colors.words.number)
            TintKind.NOTE -> SpanStyle(color = colors.words.note)
            TintKind.NAME -> SpanStyle(color = colors.words.name)
            TintKind.ADDED -> SpanStyle(color = colors.green, background = colors.added)
            TintKind.REMOVED -> SpanStyle(color = colors.warn, background = colors.removed)
        }
        addStyle(style, tint.start, tint.end)
    }
}

/** Code in its own box: its language, copy, and a button that opens it over the whole screen. */
@Composable
fun CodeBox(code: String, language: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val stage = stage
    val feel = touch
    var copied by remember { mutableStateOf(false) }
    val wrap = LocalReading.current.wrap
    Column(modifier.fillMaxWidth().boxed(look.code, look.line, SmallBox).keepsDrag()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(language.ifBlank { "text" }, Modifier.weight(1f), Type.tiny.copy(fontFamily = Mono), look.soft, 1)
            IconButton(if (copied) Icons.Tick else Icons.Copy, if (copied) "Copied" else "Copy code", {
                copyText(context, code)
                copied = true
                feel.tick()
            }, color = if (copied) look.blue else look.soft, iconSize = 17.dp)
            IconButton(Icons.Expand, "Expand", { stage.open { CodeSheet(it, code, language) } }, color = look.soft, iconSize = 17.dp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
        CodeText(code, language, wrap, Modifier.heightIn(max = 420.dp))
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
}

@Composable
private fun CodeText(code: String, language: String, wrap: Boolean, modifier: Modifier = Modifier) {
    val colors = look
    val text = remember(code, language, colors) { coloured(code, language, colors) }
    val size = LocalReading.current.codeSize
    SelectionContainer(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())),
    ) {
        BasicText(text, Modifier.padding(12.dp), Type.code.copy(color = colors.ink, fontSize = size.sp, lineHeight = (size * 1.5f).sp), softWrap = wrap)
    }
}

@Composable
private fun CodeSheet(layer: Layer, code: String, language: String) {
    val context = LocalContext.current
    var wrap by remember { mutableStateOf(false) }
    Sheet(layer, language.ifBlank { "Text" }, full = true, actions = {
        IconButton(Icons.Wrap, if (wrap) "Do not wrap lines" else "Wrap lines", { wrap = !wrap }, color = if (wrap) look.blue else look.ink)
        IconButton(Icons.Copy, "Copy code", { copyText(context, code) })
        IconButton(Icons.Share, "Share", { shareText(context, code) })
    }) {
        CodeText(code, language, wrap, Modifier.weight(1f))
        SheetEnd()
    }
}

@Composable
private fun TableView(table: Block.Table, modifier: Modifier, style: TextStyle) {
    val line = look.line
    val columns = table.head.size
    val small = style.copy(fontSize = style.fontSize * 0.92f, lineHeight = style.lineHeight * 0.9f)
    // The frame is as wide as the table and no wider.
    Box(modifier) { Box(Modifier.boxed(Color.Transparent, line, SmallBox).keepsDrag().horizontalScroll(rememberScrollState())) {
        Layout(
            content = {
                table.head.forEach { RichText(it, Modifier.padding(12.dp, 9.dp), small.copy(fontWeight = FontWeight.SemiBold)) }
                table.rows.forEach { row -> row.forEach { RichText(it, Modifier.padding(12.dp, 9.dp), small) } }
                repeat(table.rows.size) { Box(Modifier.height(1.dp).background(line)) }
            },
        ) { all, _ ->
            val cells = all.subList(0, columns * (table.rows.size + 1))
            val rules = all.subList(cells.size, all.size)
            val most = 240.dp.roundToPx()
            val widths = IntArray(columns) { c -> cells.indices.filter { it % columns == c }.maxOf { cells[it].maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(48.dp.roundToPx(), most) }
            val placed = cells.mapIndexed { i, cell -> cell.measure(Constraints(maxWidth = widths[i % columns])) }
            val heights = placed.chunked(columns).map { row -> row.maxOf { it.height } }
            val width = widths.sum()
            val lines = rules.map { it.measure(Constraints.fixedWidth(width)) }
            layout(width, heights.sum()) {
                var y = 0
                heights.forEachIndexed { r, height ->
                    if (r > 0) lines[r - 1].place(0, y)
                    var x = 0
                    for (c in 0 until columns) {
                        val cell = placed[r * columns + c]
                        val free = widths[c] - cell.width
                        cell.place(x + when (table.sides[c]) { Side.START -> 0; Side.MIDDLE -> free / 2; Side.END -> free }, y)
                        x += widths[c]
                    }
                    y += height
                }
            }
        }
    } }
}

/** How the person likes to read code. */
data class Reading(val wrap: Boolean = false, val codeSize: Int = 13)

val LocalReading = androidx.compose.runtime.staticCompositionLocalOf { Reading() }
