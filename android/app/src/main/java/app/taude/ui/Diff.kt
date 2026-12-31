// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Change
import app.taude.data.Changes
import app.taude.data.Diff
import app.taude.data.changes
import app.taude.data.diff
import app.taude.data.fileText
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A line of a change, with its number in the old and the new file. */
class DiffLine(val kind: Char, val old: Int?, val new: Int?, val text: String)

/** Part of a change: a line, or lines that stayed the same and are not shown. Without [to] they go on to the end of the file. */
sealed interface Piece {
    class Shown(val line: DiffLine) : Piece
    data class Same(val from: Int, val to: Int?, /** Old number minus new number. */ val shift: Int) : Piece
}

private val HUNK = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@")

fun diffPieces(diff: String): List<Piece> {
    val out = ArrayList<Piece>()
    var old = 1
    var new = 1
    var inside = false
    for (line in diff.trimEnd('\n').split("\n")) {
        val hunk = HUNK.find(line)
        when {
            hunk != null -> {
                fun number(at: Int) = hunk.groupValues[at].toInt()
                // Of a side with no lines, git names the line before.
                val startOld = number(1) + if (hunk.groupValues[2] == "0") 1 else 0
                val startNew = number(3) + if (hunk.groupValues[4] == "0") 1 else 0
                if (startNew > new) out += Piece.Same(new, startNew - 1, startOld - startNew)
                old = startOld
                new = startNew
                inside = true
            }
            !inside -> {}
            line.startsWith("+") -> out += Piece.Shown(DiffLine('+', null, new++, line.drop(1)))
            line.startsWith("-") -> out += Piece.Shown(DiffLine('-', old++, null, line.drop(1)))
            line.startsWith("\\") -> {}
            else -> out += Piece.Shown(DiffLine(' ', old++, new++, line.drop(1)))
        }
    }
    // Git shows three lines after a change, and fewer only where the file ends.
    if (out.size > 3 && out.takeLast(3).all { it is Piece.Shown && it.line.kind == ' ' }) out += Piece.Same(new, null, old - new)
    return out
}

private const val AT_ONCE = 40

/** Opens lines that stayed the same: the ones next to the change first. */
fun List<Piece>.opened(at: Int, file: List<String>): List<Piece> {
    val gap = this[at] as? Piece.Same ?: return this
    val end = minOf(gap.to ?: file.size, file.size)
    fun lines(from: Int, to: Int) = (from..to).map { Piece.Shown(DiffLine(' ', it + gap.shift, it, file[it - 1].removeSuffix("\r"))) }
    val instead: List<Piece> = when {
        end < gap.from -> emptyList()
        end - gap.from < AT_ONCE * 3 / 2 -> lines(gap.from, end)
        gap.from == 1 && gap.to != null -> listOf(gap.copy(to = end - AT_ONCE)) + lines(end - AT_ONCE + 1, end)
        else -> lines(gap.from, gap.from + AT_ONCE - 1) + gap.copy(from = gap.from + AT_ONCE)
    }
    return take(at) + instead + drop(at + 1)
}

/** One file as it is shown, or the reason why it is not. */
internal class OpenFile(val pieces: List<Pair<Piece, AnnotatedString?>>, val note: String? = null) {
    val longest = pieces.maxOfOrNull { (it.first as? Piece.Shown)?.line?.text?.length ?: 0 } ?: 0
}

/** The files that were opened so far. */
class DiffFiles {
    internal val open = mutableStateMapOf<String, OpenFile>()

    /** Where a file's name stands in the list. */
    fun placeOf(path: String, files: List<Change>): Int =
        files.takeWhile { it.path != path }.sumOf { file -> 1 + (open[file.path]?.let { if (it.note != null) 1 else it.pieces.size } ?: 1) }
}

private fun painted(pieces: List<Piece>, path: String, colors: Colors) = OpenFile(
    pieces.map { it to (it as? Piece.Shown)?.let { shown -> coloured(shown.line.text.replace("\t", "    "), path.substringAfterLast('.', ""), colors) } },
)

/** Changed files one under the other, each under its name. [whole] reads a file as it is now, to open lines that are left out. */
@Composable
fun ColumnScope.DiffList(app: Hub, files: List<Change>, list: LazyListState, load: suspend (String) -> Diff?, whole: (suspend (String) -> String)? = null, state: DiffFiles = remember(files, look) { DiffFiles() }) {
    val colors = look
    val settings by app.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val open = state.open
    val texts = remember(files) { HashMap<String, List<String>>() }
    val sideways = remember(files) { HashMap<String, ScrollState>() }
    val wrap = LocalReading.current.wrap
    val signs = settings.signs
    val style = Type.code.copy(lineHeight = 23.sp)
    val measurer = rememberTextMeasurer()
    val letter = with(LocalDensity.current) { remember(style) { measurer.measure("0".repeat(20), style).size.width / 20f }.toDp() }

    fun more(path: String, at: Int) = scope.launch {
        val now = open[path] ?: return@launch
        val file = texts[path] ?: try {
            withContext(Dispatchers.Default) { whole?.invoke(path)?.split("\n")?.let { if (it.lastOrNull() == "") it.dropLast(1) else it } } ?: return@launch
        } catch (gone: CancellationException) { throw gone } catch (_: IOException) { app.stage.say("The file can't be read right now."); return@launch }
        texts[path] = file
        open[path] = withContext(Dispatchers.Default) { painted(now.pieces.map { it.first }.opened(at, file), path, colors) }
    }

    LazyColumn(Modifier.weight(1f).fillMaxWidth().keepsDrag(), list, PaddingValues(bottom = 24.dp)) {
        files.forEach { change ->
            stickyHeader("h-${change.path}", "file") { FileName(change) }
            val file = open[change.path]
            when {
                file == null -> item("w-${change.path}", "wait") {
                    LaunchedEffect(change.path) {
                        open[change.path] = try {
                            val got = load(change.path)
                            withContext(Dispatchers.Default) {
                                when {
                                    got == null -> OpenFile(emptyList(), "Not loaded")
                                    got.binary -> OpenFile(emptyList(), "This is not a text file.")
                                    else -> painted(diffPieces(got.diff), change.path, colors).let { if (it.pieces.isEmpty()) OpenFile(emptyList(), "Only the name or permissions changed.") else it }
                                }
                            }
                        } catch (gone: CancellationException) { throw gone } catch (no: IOException) { OpenFile(emptyList(), no.message ?: "Not loaded") }
                    }
                    // About as high as a small change, so the ones after it are not all loaded at once.
                    Box(Modifier.fillMaxWidth().height(180.dp).background(colors.code).padding(20.dp)) { Words("Loading", style = Type.note, color = colors.soft) }
                }
                file.note != null -> item("n-${change.path}", "note") {
                    Box(Modifier.fillMaxWidth().background(colors.code).padding(horizontal = 20.dp, vertical = 16.dp)) { Words(file.note, style = Type.small, color = colors.soft) }
                }
                else -> items(file.pieces.size, { "${change.path}-$it" }, { if (file.pieces[it].first is Piece.Same) "gap" else "line" }) { i ->
                    val (piece, text) = file.pieces[i]
                    if (piece is Piece.Same) GapRow(piece, i == 0, if (whole == null) null else ({ more(change.path, i) }))
                    else LineRow((piece as Piece.Shown).line, text ?: AnnotatedString(""), signs, wrap, sideways.getOrPut(change.path) { ScrollState(0) }, letter * (file.longest + 2), style)
                }
            }
        }
    }
}

@Composable
private fun FileName(change: Change) = Column(Modifier.fillMaxWidth().background(look.page)) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val folder = change.path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        Words(buildAnnotatedString { withStyle(SpanStyle(look.soft)) { append(folder) }; append(change.path.substringAfterLast('/')) }, Modifier.weight(1f).semantics { heading() }, Type.code, lines = 2)
        val (word, color) = signOf(change)
        if (word.isNotEmpty()) Words(word, Modifier.padding(start = 8.dp), Type.note, color(look))
        Counts(change.added, change.removed)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
}

@Composable
private fun GapRow(gap: Piece.Same, first: Boolean, onOpen: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().background(look.blueWash.copy(alpha = if (look.dark) 0.62f else 0.7f)).then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Show them", onClick = onOpen) else Modifier).height(if (onOpen != null) 44.dp else 32.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.width(NUMBERS).fillMaxHeight().background(look.blue.copy(alpha = 0.12f)), Alignment.Center) { if (onOpen != null) Sign(if (first) Icons.ChevronUp else if (gap.to == null) Icons.ChevronDown else Icons.Unfold, color = look.soft, size = 17.dp) }
    val many = gap.to?.let { it - gap.from + 1 }
    Words(if (many == null) (if (onOpen != null) "Show more" else "More below") else if (many == 1) "1 unchanged line" else "$many unchanged lines", Modifier.padding(start = 10.dp), Type.code, look.soft)
}

private val NUMBERS = 46.dp

/** What went is hatched at its edge and what came is a full stripe, so it can be told without the colours. */
@Composable
private fun LineRow(line: DiffLine, text: AnnotatedString, signs: Boolean, wrap: Boolean, across: ScrollState, wide: Dp, style: androidx.compose.ui.text.TextStyle) {
    val colors = look
    val edge = when (line.kind) { '+' -> colors.green; '-' -> colors.warn; else -> null }
    Row(Modifier.fillMaxWidth().background(when (line.kind) { '+' -> colors.added; '-' -> colors.removed; else -> colors.code }).height(IntrinsicSize.Min)) {
        Box(
            Modifier.width(NUMBERS).fillMaxHeight().clipToBounds().drawBehind {
                val stripe = 4.dp.toPx()
                if (line.kind == '+') drawRect(edge!!, size = size.copy(width = stripe))
                if (line.kind == '-') {
                    val step = 4.dp.toPx()
                    var y = -step
                    while (y < size.height + step) {
                        drawLine(edge!!, Offset(0f, y + stripe), Offset(stripe, y), 1.6.dp.toPx())
                        y += step
                    }
                }
                drawLine(colors.line, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx())
            }.padding(end = 8.dp),
            Alignment.TopEnd,
        ) {
            val sign = if (signs && line.kind != ' ') (if (line.kind == '+') "+" else "−") else ""
            Words("$sign${line.new ?: line.old}", style = style.copy(fontSize = 11.5.sp), color = if (edge != null) colors.ink else colors.faint, lines = 1, align = TextAlign.End)
        }
        BasicText(
            text, if (wrap) Modifier.weight(1f).padding(start = 10.dp, end = 10.dp) else Modifier.weight(1f).horizontalScroll(across).width(wide + 10.dp).padding(start = 10.dp),
            style.copy(color = colors.ink), softWrap = wrap,
        )
    }
}

/** Everything that changed, one file under the other. [branch] takes all the work on this branch, not only what is not saved yet. */
@Composable
fun DiffSheet(app: Hub, layer: Layer, project: String, branch: Boolean) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf(branch) }
    var now by remember { mutableStateOf<Changes?>(null) }
    var problem by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(remote, all, tries) {
        problem = false
        now = null
        now = try { remote?.changes(project, branch = all) } catch (gone: CancellationException) { throw gone } catch (_: IOException) { problem = true; null }
    }
    val filesAt = rememberAnchor()
    val moreAt = rememberAnchor()
    val whichAt = rememberAnchor()
    val files = now?.changes ?: emptyList()
    val colors = look
    val state = remember(now, colors) { DiffFiles() }
    Sheet(layer, "Changes", full = true, actions = {
        IconButton(Icons.List, "Go to a file", {
            app.stage.open { small ->
                Window(small, filesAt.bounds, 280.dp, "Files") {
                    files.forEach { file ->
                        WindowRow(file.path.substringAfterLast('/'), {
                            small.close()
                            scope.launch { list.scrollToItem(state.placeOf(file.path, files)) }
                        }, detail = file.path.substringBeforeLast('/', "").ifEmpty { null }, end = { Counts(file.added, file.removed) })
                    }
                }
            }
        }, Modifier.anchor(filesAt), enabled = files.size > 1, size = 44.dp, iconSize = 23.dp)
        IconButton(Icons.More, "How it is shown", {
            app.stage.open { small ->
                Window(small, moreAt.bounds, 250.dp, "How it is shown") {
                    WindowRow("Plus and minus signs", { app.set { it.copy(signs = !it.signs) }; small.close() }, Icons.Plus, chosen = settings.signs)
                    WindowRow("Wrap long lines", { app.set { it.copy(wrapCode = !it.wrapCode) }; small.close() }, Icons.Wrap, chosen = settings.wrapCode)
                }
            }
        }, Modifier.anchor(moreAt), size = 44.dp, iconSize = 23.dp)
    }) {
        val changes = now
        if (changes?.base != null) Row(
            Modifier.align(Alignment.CenterHorizontally).anchor(whichAt).clip(SmallBox).clickable(role = Role.Button) {
                app.stage.open { small ->
                    Window(small, whichAt.bounds, 270.dp, "Which changes") {
                        WindowRow("All work on this branch", { all = true; small.close() }, Icons.Branch, detail = "Since ${changes.base}", chosen = all)
                        WindowRow("Not saved yet", { all = false; small.close() }, Icons.Pencil, chosen = !all)
                    }
                }
            }.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (all) {
                Words(changes.base, style = Type.small, color = look.soft, lines = 1)
                Sign(Icons.ArrowRight, Modifier.padding(horizontal = 6.dp), look.soft, 15.dp)
                Words(changes.branch.orEmpty(), Modifier.weight(1f, fill = false), Type.small, look.soft, 1)
            } else Words("Not saved yet", style = Type.small, color = look.soft)
            Sign(Icons.ChevronDown, Modifier.padding(start = 4.dp), look.soft, 16.dp)
        }
        Spacer(Modifier.height(6.dp))
        when {
            problem -> Empty(Icons.Alert, "Not loaded", "${app.worker(true)} can't be reached.", Modifier.weight(1f)) { WideButton("Try again", { tries++ }) }
            changes == null -> Box(Modifier.weight(1f).padding(20.dp)) { Words("Looking", style = Type.small, color = look.soft) }
            files.isEmpty() -> Empty(Icons.Tick, "Nothing changed", if (all) "This branch is the same as ${changes.base}." else "No uncommitted changes.", Modifier.weight(1f))
            else -> DiffList(app, files, list, { path -> remote?.diff(project, path, branch = all) }, { path -> remote?.fileText(project, path)?.text.orEmpty() }, state)
        }
    }
}
