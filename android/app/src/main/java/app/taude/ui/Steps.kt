// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Part
import app.taude.data.WholeStep
import app.taude.nav.Place
import app.taude.text.Markdown

/** What was done between two pieces of text, on one line. It opens over the page, so the place in the chat stays. */
@Composable
fun StepsLine(app: Hub, place: Place, bit: Bit.Steps) {
    val colors = look
    val text = buildAnnotatedString {
        if (bit.words.text.isBlank()) {
            // Nothing happened, so that is all there is to say.
            val said = listOf("denied", "failed").filter { state -> bit.parts.any { it.t == Part.TOOL && it.state == state } }
                .joinToString(", ") { state -> stepNoun(bit.parts, state).let { if (state == "denied") "denied $it" else "$it failed" } }
            if (said.isEmpty()) append("Waiting for your input") else withStyle(SpanStyle(color = colors.warn)) { append(said.replaceFirstChar { it.uppercase() }) }
            return@buildAnnotatedString
        }
        if (bit.words.failed > 0) withStyle(SpanStyle(color = colors.warn)) { append(if (bit.words.failed == 1) "1 failed" else "${bit.words.failed} failed") }
        if (bit.words.denied > 0) {
            if (length > 0) append(" · ")
            withStyle(SpanStyle(color = colors.warn)) { append(if (bit.words.denied == 1) "1 denied" else "${bit.words.denied} denied") }
        }
        if (length > 0) append(" · ")
        append(bit.words.text)
    }
    Row(
        Modifier.fillMaxWidth().clip(SmallBox).clickable(role = Role.Button, onClickLabel = "Show the steps") { app.stage.open { StepsSheet(app, it, place, bit) } }.heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bit.parts.firstOrNull { it.t == Part.TOOL }?.let { Sign(stepIcon(it), Modifier.padding(end = 9.dp), colors.soft, 18.dp) }
        Words(text, Modifier.weight(1f, fill = false), Type.small.copy(fontSize = Type.label.fontSize), colors.soft, 1)
        Sign(Icons.ChevronRight, Modifier.padding(start = 3.dp), colors.soft, 16.dp)
    }
}

fun stepIcon(part: Part): ImageVector = when {
    part.t == Part.THINK -> Icons.Brain
    part.name == "terminal" -> Icons.Terminal
    part.name == "python" -> Icons.Code
    part.name == "edit_file" -> Icons.Pencil
    part.name == "read_file" -> Icons.File
    part.name == "web_search" || part.name == "fetch_url" -> Icons.Globe
    part.name == "view_image" || part.name == "generate_image" -> Icons.Images
    part.name == "read_skill" || part.name == "create_skill" -> Icons.Book
    part.name.startsWith("search") -> Icons.Search
    part.name == "github" -> Icons.Branch
    part.name.startsWith("mcp__") -> Icons.Plug
    else -> Icons.Tools
}

private fun stateWords(part: Part) = when (part.state) {
    "failed" -> "Failed"
    "denied" -> "Denied"
    "stopped" -> "Stopped"
    "skipped" -> "Skipped"
    "ask" -> "Waiting for your input"
    "run" -> "Running"
    else -> null
}

@Composable
private fun StepsSheet(app: Hub, layer: Layer, place: Place, bit: Bit.Steps) {
    val remote by app.remote.collectAsStateWithLifecycle()
    // The chat may go on while this is open.
    val message = talkOf(app, place.id).messages.firstOrNull { it.id == bit.message.id } ?: bit.message
    val ids = remember(bit) { bit.parts.map { it.id } }
    val parts = bit.parts.mapIndexed { i, part -> if (part.t == Part.TOOL) message.parts.firstOrNull { it.t == Part.TOOL && it.id == ids[i] } ?: part else part }
    var at by remember { mutableStateOf(if (parts.size == 1) 0 else -1) }
    layer.onBack = { if (at >= 0 && parts.size > 1) { at = -1; true } else false }
    val part = parts.getOrNull(at)
    if (part != null) Sheet(layer, if (part.t == Part.THINK) "Thinking" else stepTitle(part), onBack = if (parts.size > 1) ({ at = -1 }) else null) { StepView(app, place, bit.message.id, part) }
    else Sheet(layer, bit.words.text) {
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 16.dp)) {
            itemsIndexed(parts) { i, step ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(SmallBox).clickable { at = i }.padding(horizontal = 4.dp)) {
                    // A line runs from step to step.
                    Column(Modifier.width(28.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(1.dp).height(11.dp).background(if (i == 0) androidx.compose.ui.graphics.Color.Transparent else look.line))
                        Sign(stepIcon(step), Modifier.padding(vertical = 4.dp), if (step.state == "failed" || step.state == "denied") look.warn else look.ink, 20.dp)
                        Box(Modifier.width(1.dp).weight(1f).background(if (i == parts.lastIndex) androidx.compose.ui.graphics.Color.Transparent else look.line))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp, top = 12.dp, bottom = 14.dp)) {
                        val bad = step.state == "failed" || step.state == "denied"
                        if (step.t == Part.THINK) Words(step.x.trim().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim('*', '#', ' '), style = Type.body.copy(fontSize = Type.label.fontSize), lines = 2)
                        else {
                            Words(stepTitle(step), style = Type.title, lines = 2)
                            stepDetail(step)?.let { Words(it, Modifier.padding(top = 3.dp), Type.code, look.soft, 2) }
                        }
                        stateWords(step)?.let { Words(it, Modifier.padding(top = 3.dp), Type.small, if (bad) look.warn else look.soft) }
                    }
                    Sign(Icons.ChevronRight, Modifier.align(Alignment.CenterVertically), look.faint, 16.dp)
                }
            }
        }
        SheetEnd()
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.StepView(app: Hub, place: Place, message: String, part: Part) {
    var whole by remember(part.id) { mutableStateOf<WholeStep?>(null) }
    var loading by remember(part.id) { mutableStateOf(false) }
    val shown = whole?.let { part.copy(args = it.args, out = it.out ?: part.out) } ?: part
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        if (part.t == Part.THINK) {
            val blocks = remember(part.x) { Markdown.read(part.x) }
            blocks.forEach { BlockView(it, style = Type.small, color = look.soft) }
        } else {
            stateWords(part)?.let { Words(it, style = Type.label, color = if (part.state == "failed" || part.state == "denied") look.warn else look.soft) }
            when (part.name) {
                "terminal" -> CodeBox(shown.arg("command").orEmpty(), "bash")
                "python" -> CodeBox(shown.arg("code").orEmpty(), "python")
                "edit_file" -> {
                    Words(shown.arg("path").orEmpty(), style = Type.code, color = look.soft)
                    CodeBox(editText(shown.args), "diff")
                }
                "web_search" -> Words(shown.arg("query").orEmpty(), style = Type.label)
                else -> if (shown.args.isNotEmpty()) CodeBox(wishOf(part.name, shown.args, null).text, "")
            }
            if (part.pictures.isNotEmpty()) SmallPictures(app, part.pictures, 16.dp)
            val out = shown.out?.trimEnd()
            val named = if (part.name == "terminal" || part.name == "python") "Output" else "Result"
            // A change that worked answers with the change, which stands above already.
            val twice = part.name == "edit_file" && out != null && "\n@@ " in out
            if (!out.isNullOrBlank() && !twice) {
                Words(if (part.live) "$named (live)" else named, style = Type.section, color = look.soft)
                if (part.name == "web_search") remember(out) { Markdown.read(out) }.forEach { BlockView(it, style = Type.small) } else CodeBox(out, "")
            } else if (part.state == "done" && !twice) Words("No ${named.lowercase()}", style = Type.note, color = look.soft)
            if (part.cut && whole == null) WideButton(if (loading) "Loading" else "Show full output", {
                loading = true
                app.act { try { whole = app.sourceOf(place.id)?.whole(place.id, message, part.id) } finally { loading = false } }
            }, Modifier.fillMaxWidth(), enabled = !loading)
        }
    }
    SheetEnd()
}
