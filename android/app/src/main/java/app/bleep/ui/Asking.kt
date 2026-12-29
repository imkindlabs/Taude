// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Ask
import app.bleep.data.Reach
import app.bleep.nav.Place
import app.bleep.data.Tabs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The whole of what someone is asked to allow, in the words and colours it deserves. */
data class Wish(val text: String, val language: String, val about: String?, val dangers: List<String>, val notes: List<String>)

private val DELETES = Regex("(^|[\\s;&|(])(rm|rmdir|del|erase|unlink|shred|Remove-Item|ri)\\s|shutil\\.rmtree|os\\.(remove|unlink|rmdir)|\\bclean\\s+-\\w*f|DROP\\s+(TABLE|DATABASE)|TRUNCATE\\s", RegexOption.IGNORE_CASE)
private val THROWS_AWAY = Regex("git\\s+(reset\\s+--hard|checkout\\s+--|restore\\s)|push\\s+.*(--force|-f\\b)", RegexOption.IGNORE_CASE)
private val INTERNET = Regex("https?://|\\b(curl|wget|Invoke-WebRequest|iwr)\\b|\\b(npm|pnpm|yarn|pip|uv|cargo|brew|apt|winget)\\s+(i|install|add|get)\\b|git\\s+(clone|pull|push|fetch)|requests\\.(get|post)", RegexOption.IGNORE_CASE)

fun wishOf(tool: String, args: JsonObject, paths: JsonObject?): Wish {
    fun word(name: String) = (args[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val (text, language) = when (tool) {
        "terminal" -> word("command") to "bash"
        "python" -> word("code") to "python"
        "edit_file" -> editText(args) to "diff"
        "github" -> githubWish(args) to "text"
        else -> args.entries.joinToString("\n") { (name, value) -> "$name: ${(value as? JsonPrimitive)?.contentOrNull ?: value}" } to "text"
    }
    val outside = listOf("write", "read").flatMap { kind -> (paths?.get(kind) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList() }.distinct()
    val dangers = buildList {
        if (tool == "terminal" || tool == "python") {
            if (DELETES.containsMatchIn(text)) add("Deletes files")
            if (THROWS_AWAY.containsMatchIn(text)) add("Throws away changes")
        }
        if (tool == "github") addAll(githubDangers(args))
        if (outside.isNotEmpty()) add("Outside the project: ${outside.joinToString(", ")}")
    }
    val notes = buildList {
        // The lines show one place only, however many there are.
        val everywhere = (args["edits"] as? JsonArray)?.any { edit -> ((edit as? JsonObject)?.get("replace_all") as? JsonPrimitive)?.contentOrNull.toBoolean() } == true
        if (tool == "edit_file" && everywhere) add("Changes every place that matches")
        if ((tool == "terminal" || tool == "python") && INTERNET.containsMatchIn(text)) add("Uses the internet")
        if (tool == "web_search" || tool.startsWith("mcp__") || (tool == "github" && githubGoesOut(args))) add("Uses the internet")
    }
    return Wish(text.trim().ifEmpty { tool }, language, word("description").ifBlank { null } ?: word("path").takeIf { path -> tool == "edit_file" && path.any { it == '/' || it == '\\' } }, dangers, notes)
}

/** A change to a file as removed and added lines. */
fun editText(args: JsonObject): String {
    val edits = (args["edits"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: listOf(args)
    fun JsonObject.word(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    return edits.joinToString("\n@@\n") { edit ->
        val old = edit.word("old_string")
        val new = edit.word("new_string")
        (if (old.isEmpty()) emptyList() else old.trimEnd('\n').split("\n").map { "-$it" }).plus(if (new.isEmpty()) emptyList() else new.trimEnd('\n').split("\n").map { "+$it" }).joinToString("\n")
    }
}

/**
 * Asks for permission. Allow stands only under the complete command: a long one has to be scrolled to its
 * end first. Both buttons sleep for half a second, so a tap meant for something else decides nothing.
 */
@Composable
fun AskCard(app: Hub, ask: Ask, thread: String, where: String?, count: String?, modifier: Modifier = Modifier, onAnswered: () -> Unit = {}) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val reach = reachNow()
    val feel = touch
    val colors = look
    var args by remember(ask.id) { mutableStateOf(if (ask.cut) null else ask.args) }
    var problem by remember(ask.id) { mutableStateOf<String?>(null) }
    var awake by remember(ask.id) { mutableStateOf(false) }
    var sent by remember(ask.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(ask.id) {
        feel.catch()
        delay(500)
        awake = true
    }
    if (ask.cut) LaunchedEffect(ask.id, reach) {
        if (args == null && reach == Reach.HERE) runCatching { remote?.whole(thread, ask.message, ask.step)?.args }
            .onSuccess { args = it }.onFailure { problem = "The whole command could not be shown, so it can't be allowed here." }
    }
    val wish = remember(ask.id, args) { wishOf(ask.tool, args ?: ask.args, ask.paths) }
    val scroll = rememberScrollState()
    var read by remember(ask.id) { mutableStateOf(false) }
    if (scroll.maxValue != Int.MAX_VALUE && scroll.value >= scroll.maxValue - 4 && args != null) LaunchedEffect(args) { read = true }

    fun answer(allow: Boolean) {
        val source = remote ?: return
        sent = allow
        feel.tick()
        app.scope.launch {
            try {
                source.answer(ask.id, allow)
                onAnswered()
            } catch (no: app.bleep.line.Refused) {
                sent = null
                if (no.code == "answered") {
                    app.stage.say("This was already answered.")
                    onAnswered()
                } else problem = no.message
            } catch (_: java.io.IOException) {
                // Not sent is not allowed: it stays a question until the computer heard the answer.
                sent = null
                problem = "${app.worker(true)} didn't get the answer. Try again."
            }
        }
    }

    Column(modifier.fillMaxWidth().boxed(colors.card, colors.line).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            // Its two signs reach out past its own square.
            Mascot("approve", 28.dp, Modifier.padding(horizontal = 6.dp), moving = false)
            Spacer(Modifier.width(8.dp))
            Words(askTitle(ask), Modifier.weight(1f), Type.label, lines = 1)
            if (count != null) Words(count, style = Type.tiny, color = colors.soft)
        }
        if (wish.about != null) Words(wish.about, Modifier.padding(top = 6.dp), Type.note, colors.soft, 3)
        val text = remember(wish, colors) { coloured(wish.text, wish.language, colors) }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().clip(SmallBox).background(colors.code).heightIn(max = 140.dp).verticalScroll(scroll)) {
            BasicText(text, Modifier.padding(10.dp), Type.code.copy(color = colors.ink))
        }
        Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(2.dp)) {
            wish.dangers.forEach { Words(it, style = Type.note, color = colors.warn) }
            val quiet = listOfNotNull(where?.let { if (ask.tool == "edit_file") "In $it" else "Runs in $it" }) + wish.notes
            if (quiet.isNotEmpty()) Words(quiet.joinToString(" · "), style = Type.note, color = colors.soft)
            problem?.let { Words(it, style = Type.note, color = colors.warn) }
        }
        val mayWrite = remote?.mayWrite == true
        val needsAll = ask.paths != null && remote?.mayAll != true
        when {
            !mayWrite -> Words("This phone may only look. Answer on your computer.", Modifier.padding(top = 12.dp), Type.note, colors.soft)
            else -> {
                if (needsAll) Words("This phone may not allow steps outside the project. Allow it on your computer, or deny it here.", Modifier.padding(top = 6.dp), Type.note, colors.soft)
                else if (args != null && !read) Words("Read it to the end to allow it.", Modifier.padding(top = 6.dp), Type.note, colors.soft)
                val ready = awake && sent == null && reach == Reach.HERE
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    WideButton(if (sent == false) "Denied" else "Deny", { answer(false) }, Modifier.weight(1f), enabled = ready)
                    WideButton(if (sent == true) "Allowed" else "Allow", { answer(true) }, Modifier.weight(1f), Look3.MAIN, ready && read && args != null && !needsAll)
                }
            }
        }
    }
}

/** Every question that waits, one after the other, over whatever page is open. */
@Composable
fun ReviewSheet(app: Hub, layer: Layer) {
    val home = homeNow()
    val asking = home.threads.filter { it.ask != null }.sortedBy { it.at }
    val row = asking.firstOrNull()
    var first by remember { mutableStateOf(asking.size) }
    if (asking.size > first) first = asking.size
    LaunchedEffect(row == null) {
        if (row == null) {
            delay(350)
            layer.close()
        }
    }
    Sheet(layer, row?.title ?: "All answered", actions = {
        if (row != null) WideButton("Open", {
            layer.close()
            app.go(Place(if (row.code) Tabs.CODE else Tabs.CHAT, Place.CHAT, row.id, row.title))
        }, height = 40.dp)
    }) {
        if (row?.ask != null) {
            val project = home.projects.firstOrNull { it.id == row.project }
            AskCard(app, row.ask, row.id, project?.name, if (first > 1) "${first - asking.size + 1} of $first" else null, Modifier.padding(horizontal = 12.dp))
        }
        SheetEnd()
    }
}
