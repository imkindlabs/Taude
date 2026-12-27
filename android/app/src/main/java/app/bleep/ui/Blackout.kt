// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp

private const val WORDS = "words"
private const val MOST_LINES = 90
private const val SWEEP_MS = 330

/** A private chat is off the record: its lines are blacked out, and then it is gone. */
object Blackout {
    /** The words of one page, and where they stood when the page was asked to go. */
    internal class Page(val root: RootForTest?, val calm: Boolean) {
        var corner = Offset.Zero
        var lines by mutableStateOf(emptyList<Rect>())
        var then: (() -> Unit)? = null
        fun finish() = then?.let { then = null; it() }
    }

    internal var page: Page? = null

    fun then(gone: () -> Unit) {
        val here = page?.takeIf { !it.calm && it.then == null && it.lines.isEmpty() }
        val lines = here?.let { runCatching { linesOnScreen(it) }.getOrNull() }.orEmpty()
        if (here == null || lines.isEmpty()) return gone()
        here.then = gone
        here.lines = lines
    }

    private fun linesOnScreen(page: Page): List<Rect> {
        val all = page.root?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        val words = find(all) { it.config.getOrNull(SemanticsProperties.TestTag) == WORDS } ?: return emptyList()
        val seen = words.boundsInRoot
        val lines = ArrayList<Rect>()
        fun walk(node: SemanticsNode) {
            if (lines.size >= MOST_LINES) return
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { ask ->
                val text = ArrayList<TextLayoutResult>().also { ask(it) }.firstOrNull() ?: return@let
                val at = node.positionInRoot
                for (line in 0 until text.lineCount) {
                    val box = Rect(text.getLineLeft(line), text.getLineTop(line), text.getLineRight(line), text.getLineBottom(line)).translate(at)
                    if (box.width > 3 && box.top < seen.bottom && box.bottom > seen.top) lines += box.translate(-page.corner)
                }
            }
            node.children.forEach(::walk)
        }
        walk(words)
        return lines
    }

    private fun find(node: SemanticsNode, that: (SemanticsNode) -> Boolean): SemanticsNode? = if (that(node)) node else node.children.firstNotNullOfOrNull { find(it, that) }
}

/** How much of a line is covered when the sweep is at [sweep]: from the top down, all within one third of a second. */
internal fun covered(sweep: Float, down: Float): Float = ((sweep - 0.45f * down.coerceIn(0f, 1f)) / 0.55f).coerceIn(0f, 1f)

/** The words in here are blacked out when a private chat ends, and stay so while the page goes away. */
@Composable
fun Modifier.blackedOutAtTheEnd(): Modifier {
    val view = LocalView.current
    val calm = still
    val page = remember(view, calm) { Blackout.Page(view as? RootForTest, calm) }
    DisposableEffect(page) {
        Blackout.page = page
        onDispose {
            if (Blackout.page === page) Blackout.page = null
            // Also when the phone is turned meanwhile: asked to end, it ends.
            page.finish()
        }
    }
    val sweep = remember(page) { Animatable(0f) }
    val going = page.lines.isNotEmpty()
    LaunchedEffect(page, going) {
        if (!going) return@LaunchedEffect
        sweep.animateTo(1f, tween(SWEEP_MS, easing = LinearEasing))
        page.finish()
    }
    val ink = look.ink
    return onPlaced { if (!going) page.corner = it.positionInRoot() }.testTag(WORDS).drawWithContent {
        drawContent()
        val edge = 3.dp.toPx()
        val round = CornerRadius(2.dp.toPx())
        page.lines.forEach { line ->
            val part = SWEEP.transform(covered(sweep.value, line.top / size.height))
            drawRoundRect(ink, Offset(line.left - edge, line.top + line.height * 0.07f), Size((line.width + 2 * edge) * part, line.height * 0.91f), round)
        }
    }
}

private val SWEEP = CubicBezierEasing(0.6f, 0f, 0.2f, 1f)
private val LIFT = CubicBezierEasing(0.7f, 0f, 0.2f, 1f)

/** A censor bar covers this, and slides off it once. */
@Composable
fun Modifier.uncovered(): Modifier {
    if (still) return this
    val bar = remember { Animatable(1f) }
    val ink = look.ink
    LaunchedEffect(Unit) { bar.animateTo(0f, tween(460, delayMillis = 220, easing = LIFT)) }
    return drawWithContent {
        drawContent()
        if (bar.value > 0f) {
            val edge = 10.dp.toPx()
            val wide = (size.width + 2 * edge) * bar.value
            drawRoundRect(ink, Offset(size.width + edge - wide, size.height * 0.04f), Size(wide, size.height * 0.92f), CornerRadius(3.dp.toPx()))
        }
    }
}
