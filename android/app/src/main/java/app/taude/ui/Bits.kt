// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import app.taude.Outgoing
import app.taude.data.Message
import app.taude.data.Part
import app.taude.data.Row
import app.taude.data.Talk
import app.taude.text.Block
import app.taude.text.Markdown
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One row of an open chat. */
sealed interface Bit {
    val key: String

    data class Mine(val message: Message, val parent: String) : Bit { override val key get() = message.id }
    data class Going(val out: Outgoing) : Bit { override val key get() = out.turn.messageId }
    data class Prose(override val key: String, val message: String, val block: Block, val growing: Boolean) : Bit
    data class Steps(override val key: String, val message: Message, val parts: List<Part>, val words: StepWords) : Bit
    data class Pictures(override val key: String, val parts: List<app.taude.data.Picture>) : Bit
    /** What the model looked at itself: a row of small ones. */
    data class Looked(override val key: String, val parts: List<app.taude.data.Picture>) : Bit
    data class Files(override val key: String, val files: List<app.taude.data.Left>) : Bit
    data class Made(override val key: String, val message: String, val part: Part) : Bit
    /** Questions asked together are one card with one answer. */
    data class Choice(override val key: String, val questions: List<Asked>, val answer: String?) : Bit
    /** The to-do list of an answer, with what the model said it is about to do. [running]: somebody works on it at this moment. */
    data class Plan(override val key: String, val goal: String?, val items: List<Todo>, val running: Boolean) : Bit
    /** The model's memory was full: it only sees what comes after this. */
    data class Edge(val message: String) : Bit { override val key get() = "edge-$message" }
    data class Now(val message: Message, val step: Part?, val writing: Boolean) : Bit { override val key get() = "now-${message.id}" }
    data class End(val message: Message, val question: String?, val last: Boolean, val sources: List<Part>) : Bit { override val key get() = "end-${message.id}" }
    /** The chat ends with a question nobody answered: branched there, or cut off before the first word. */
    data class Open(val question: String) : Bit { override val key get() = "open-$question" }
    data class Wrong(val message: Message, val question: String?, val text: String, val last: Boolean) : Bit { override val key get() = "wrong-${message.id}" }
}

/** A message that holds all [words], in the chat [thread]. */
data class Aim(val thread: String, val message: String, val words: List<String>) {
    /** The paragraph with the words, else where the message begins, else -1. */
    fun rowIn(rows: List<Bit>): Int {
        val holds = rows.indexOfFirst { bit -> bit is Bit.Prose && bit.message == message && words.all { bit.block.toString().contains(it, ignoreCase = true) } }
        if (holds >= 0) return holds
        val one = rows.indexOfFirst { bit -> bit is Bit.Prose && bit.message == message && words.any { bit.block.toString().contains(it, ignoreCase = true) } }
        return if (one >= 0) one else rows.indexOfFirst { bit -> bit.key == message || bit is Bit.Prose && bit.message == message }
    }
}

/** [state] is pending, in_progress or completed. */
data class Todo(val text: String, val state: String)

data class StepWords(val text: String, val failed: Int, val denied: Int)

/** Turns a chat into rows. Finished text is read once; only what is still written is read again. */
class Bits {
    private val read = object : LinkedHashMap<String, List<Block>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Block>>) = size > 400
    }

    /** [cut]: nothing comes any more, but the last formula or table is as unfinished as while it was written. */
    private fun blocks(text: String, writing: Boolean, cut: Boolean): List<Block> =
        if (writing) Markdown.read(text, true) else read.getOrPut(if (cut) "$text\u0000" else text) { Markdown.read(text, cut) }

    fun of(talk: Talk, going: List<Outgoing>): List<Bit> {
        val out = ArrayList<Bit>()
        var before = ""
        var question: String? = null
        val lastPlan = talk.messages.lastOrNull { m -> m.parts.any { it.name == "update_todos" } }?.id
        talk.messages.forEachIndexed { i, message ->
            if (i > 0 && message.id == talk.edge) out += Bit.Edge(message.id)
            if (message.mine) {
                out += Bit.Mine(message, before)
                question = message.id
            } else answer(out, message, question, i == talk.messages.lastIndex, talk.messages.getOrNull(i + 1), message.id == lastPlan)
            before = message.id
        }
        val known = talk.messages.mapTo(HashSet()) { it.id }
        val waiting = talk.queue.mapTo(HashSet()) { it.id }
        // One that has to wait anyway shows in the queue as soon as the computer has it.
        val leaving = going.filter { it.turn.messageId !in known && it.turn.messageId !in waiting }
        leaving.forEach { out += Bit.Going(it) }
        if (leaving.isEmpty() && talk.run == null && talk.queue.isEmpty()) talk.messages.lastOrNull()?.takeIf { it.mine }?.let { out += Bit.Open(it.id) }
        return out
    }

    private fun answer(out: MutableList<Bit>, message: Message, question: String?, last: Boolean, next: Message?, plan: Boolean) {
        val steps = ArrayList<Part>()
        val sources = ArrayList<Part>()
        var group = 0
        fun close() {
            val shown = steps.filter { it.t == Part.THINK || it.state != "run" && it.state != "ask" }
            if (shown.isNotEmpty() && (shown.any { it.t == Part.TOOL } || !message.running || shown.any { !it.open })) {
                out += Bit.Steps("${message.id}-s$group", message, steps.toList(), stepWords(shown, message.info?.thought))
            }
            val (looked, made) = steps.partition { looksAt(it.name) }
            looked.flatMap { it.pictures }.let { if (it.isNotEmpty()) out += Bit.Looked("${message.id}-l$group", it) }
            val pictures = made.flatMap { it.pictures }
            if (pictures.isNotEmpty()) out += Bit.Pictures("${message.id}-p$group", pictures)
            // A file that was written twice is there once, as it was left.
            val files = steps.flatMap { it.files }.associateBy { it.src }.values.toList()
            if (files.isNotEmpty()) out += Bit.Files("${message.id}-f$group", files)
            steps.clear()
            group++
        }
        message.parts.forEachIndexed { i, part ->
            when {
                part.t == Part.TEXT -> if (part.x.isNotBlank()) {
                    close()
                    val writing = message.running && i == message.parts.lastIndex
                    val all = blocks(part.x, writing, i == message.parts.lastIndex && (message.failed || message.info?.incomplete != null))
                    all.forEachIndexed { b, block -> out += Bit.Prose("${message.id}-$i-$b", message.id, block, writing && b == all.lastIndex) }
                }
                part.t == Part.THINK -> if (part.x.isNotBlank()) steps += part
                part.t == Part.IMAGE -> { close(); out += Bit.Pictures("${message.id}-$i", listOf(app.taude.data.Picture(part.src, part.title))) }
                part.t == Part.FILE -> { close(); out += Bit.Made("${message.id}-$i", message.id, part) }
                part.t == Part.SOURCE -> sources += part
                part.name == "ask_user" -> if (!message.running && part === message.parts.first { it.name == "ask_user" }) {
                    close()
                    val questions = message.parts.mapNotNull { if (it.name == "ask_user") Asked.of(it) else null }
                    if (questions.isNotEmpty()) out += Bit.Choice("${message.id}-$i", questions, next?.takeIf { it.mine }?.text)
                }
                part.name == "update_todos" -> {}
                part.name == "render_html" && part.state == "done" -> { close(); out += Bit.Made("${message.id}-$i", message.id, part) }
                else -> steps += part
            }
        }
        close()
        if (plan) planOf(message)?.let { out += it }
        when {
            message.running -> {
                val going = message.parts.lastOrNull()
                if (message.parts.none { it.state == "ask" }) out += Bit.Now(message, message.parts.lastOrNull { it.t == Part.TOOL && it.state == "run" } ?: going?.takeIf { it.t == Part.THINK }, going?.t == Part.TEXT)
            }
            message.failed || message.info?.error != null -> out += Bit.Wrong(message, question, message.info?.error ?: "The response failed with an error.", last)
            else -> out += Bit.End(message, question, last, sources)
        }
    }

    /** The computer puts the whole list into every call, also where the model only said "next" (view.py). */
    private fun planOf(message: Message): Bit.Plan? {
        val calls = message.parts.filter { it.name == "update_todos" && it.state != "failed" }.asReversed()
        val items = calls.firstNotNullOfOrNull { todos(it).ifEmpty { null } } ?: return null
        val goal = calls.firstNotNullOfOrNull { (it.args["goal"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null } }
        // The step at work at the end of a whole answer was the last one: the model is not asked to tick it.
        val last = message.parts.lastOrNull { it.t != Part.SOURCE }
        val whole = !message.running && !message.failed && message.info?.error == null && message.info?.incomplete == null && last?.t == Part.TEXT && last.x.isNotBlank()
        val ended = whole && items.filter { it.state != "completed" }.let { it.size == 1 && it[0].state == "in_progress" }
        return Bit.Plan("${message.id}-plan", goal, if (ended) items.map { it.copy(state = "completed") } else items, message.running && message.parts.none { it.state == "ask" })
    }

    private fun todos(part: Part): List<Todo> {
        val list = part.args["todos"] as? JsonArray ?: return emptyList()
        val items = list.mapNotNull {
            val item = it as? JsonObject ?: return@mapNotNull (it as? JsonPrimitive)?.contentOrNull?.let { text -> Todo(text, "pending") }
            fun word(name: String) = (item[name] as? JsonPrimitive)?.contentOrNull
            word("step")?.takeIf(String::isNotBlank)?.let { text -> Todo(text, word("status") ?: "pending") }
        }
        val first = if (items.none { it.state == "in_progress" }) items.indexOfFirst { it.state == "pending" } else -1
        return items.mapIndexed { i, item -> if (i == first) item.copy(state = "in_progress") else item }
    }
}

/** Steps whose pictures were for the model's eyes: pages, screens and files it opened. */
fun looksAt(tool: String) = tool == "view_image" || tool == "browser_screenshot" || tool == "computer" || tool.startsWith("mcp__")

/** "Ran 4 commands, changed 2 files": what a group of steps came to. What was denied or skipped never happened, and what waits for an answer has not yet. */
fun stepWords(parts: List<Part>, thought: Double?): StepWords {
    val all = parts.filter { it.t == Part.TOOL }
    val tools = all.filter { it.state != "denied" && it.state != "ask" && it.state != "skipped" }
    fun some(n: Int, one: String, many: String) = if (n == 1) one else "$n $many"
    val said = buildList {
        // What a command left behind says more than that one ran.
        val (making, running) = tools.filter { it.name == "terminal" || it.name == "python" }.partition { it.files.isNotEmpty() || it.pictures.isNotEmpty() }
        val made = making.flatMap { part -> part.files.map { it.title } + part.pictures.map { it.title } }.distinct()
        if (made.isNotEmpty()) add("created ${made.singleOrNull()?.ifBlank { "a file" } ?: "${made.size} files"}")
        val ran = running.size
        if (ran > 0) add("ran ${some(ran, "a command", "commands")}")
        val changed = tools.filter { it.name == "edit_file" && it.state != "failed" && it.state != "stopped" }.mapNotNull { it.arg("path") }.distinct().size
        if (changed > 0) add("edited ${some(changed, "a file", "files")}")
        val files = tools.filter { it.name == "read_file" && it.state != "failed" && it.state != "stopped" }
        val read = files.filter { it.first("find") == null && !it.listsFiles() }.mapNotNull { it.arg("path") }.distinct().size
        if (read > 0) add("read ${some(read, "a file", "files")}")
        else if (files.isNotEmpty()) add("searched the files")
        val searched = tools.count { it.name == "web_search" }
        if (searched > 0) add(if (searched == 1) "searched the web" else "searched the web $searched times")
        val seen = tools.count { it.name == "view_image" && it.state != "failed" }
        if (seen > 0) add("viewed ${some(seen, "an image", "images")}")
        val looked = tools.count { it.name in setOf("search_knowledge_base", "search_conversation", "read_skill", "fetch_url") }
        if (looked > 0) add("read ${some(looked, "a source", "sources")}")
        tools.filter { it.name.startsWith("mcp__") }.groupBy { appName(it.name) }.forEach { (name, uses) -> add("used $name${if (uses.size > 1) " ${uses.size} times" else ""}") }
        val hub = tools.filter { it.name == "github" && it.state != "failed" && it.state != "stopped" }
        if (hub.isNotEmpty()) add(hub.singleOrNull()?.let { deedOf(it.args) }?.over?.replaceFirstChar { it.lowercase() } ?: "used GitHub${if (hub.size > 1) " ${hub.size} times" else ""}")
        val rest = tools.count { !it.name.startsWith("mcp__") && it.name !in KNOWN }
        if (rest > 0) add("used ${some(rest, "another tool", "other tools")}")
        if (all.any { it.state == "skipped" }) add("skipped ${stepNoun(all, "skipped")}")
        if (tools.any { it.name == "edit_file" && it.state == "stopped" }) add("stopped an edit")
        if (isEmpty() && all.isEmpty() && parts.any { it.t == Part.THINK }) add(if (thought != null && thought >= 1) "thought for ${lasted((thought * 1000).toLong())}" else "thought briefly")
    }
    return StepWords(said.joinToString(", ").replaceFirstChar { it.uppercase() }, tools.count { it.state == "failed" }, all.count { it.state == "denied" })
}

/** "a command", for a line that says only that it failed or was denied. */
fun stepNoun(parts: List<Part>, state: String): String {
    val names = parts.filter { it.t == Part.TOOL && it.state == state }.map { it.name }
    val one = when (names.distinct().singleOrNull()) {
        "terminal", "python" -> "command"
        "edit_file" -> "edit"
        "web_search" -> "search"
        else -> "step"
    }
    return if (names.size == 1) "${if (one == "edit") "an" else "a"} $one" else "${names.size} ${if (one == "search") "searches" else "${one}s"}"
}

private val KNOWN = setOf("terminal", "python", "edit_file", "read_file", "web_search", "view_image", "search_knowledge_base", "search_conversation", "read_skill", "fetch_url", "github")

private fun Part.first(name: String) = arg(name)?.trim()?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()

private fun Part.listsFiles() = arg("path").orEmpty().let { it.isEmpty() || it == "." || it.endsWith("/") }

/** One step as a line. It is told as going on, as over, or as something that never happened. */
fun stepTitle(part: Part): String {
    if (part.t == Part.THINK) return if (part.open) "Thinking" else "Thought"
    val ran = part.name == "terminal" || part.name == "python"
    // The model's own words for a command say more than the command.
    if (ran) part.first("description")?.let { return it }
    val file = part.arg("path").orEmpty().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { "a file" }
    fun say(going: String, over: String, plain: String) = when (part.state) {
        "run" -> going
        "done", "failed" -> over
        else -> plain
    }
    return when (part.name) {
        "terminal" -> say("Running a command", "Ran a command", "Run a command")
        "python" -> say("Running Python", "Ran Python", "Run Python")
        "edit_file" -> say("Editing $file", "Edited $file", "Edit $file")
        "view_image" -> say("Viewing $file", "Viewed $file", "View $file")
        "read_file" -> when {
            part.first("find") != null -> say("Searching the files", "Searched the files", "Search the files")
            part.listsFiles() -> say("Listing the files", "Listed the files", "List the files")
            else -> say("Reading $file", "Read $file", "Read $file")
        }
        "web_search" -> say("Searching the web", "Searched the web", "Search the web")
        "fetch_url" -> say("Reading a page", "Read a page", "Read a page")
        "search_knowledge_base" -> say("Searching your documents", "Searched your documents", "Search your documents")
        "search_conversation" -> say("Searching this chat", "Searched this chat", "Search this chat")
        "read_skill" -> say("Opening a skill", "Opened a skill", "Open a skill")
        "render_html" -> say("Creating a page", "Created a page", "Create a page")
        "update_todos" -> say("Planning", "Planned", "Plan")
        "read_terminal" -> say("Reading the terminal", "Read the terminal", "Read the terminal")
        "generate_image" -> say("Creating an image", "Created an image", "Create an image")
        // One that failed changed nothing, so it is not told as done.
        "github" -> deedOf(part.args)?.let { if (part.state == "failed") it.plain else say(it.going, it.over, it.plain) } ?: say("Using GitHub", "Used GitHub", "Use GitHub")
        else -> if (part.name.startsWith("mcp__")) appName(part.name).let { say("Using $it", "Used $it", "Use $it") } else part.name.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

/** What exactly it was about: the command, the search, the page. */
fun stepDetail(part: Part): String? = when (part.name) {
    "terminal" -> part.arg("command")?.trim()?.replace(Regex("\\s*\n\\s*"), " ")
    "python" -> part.first("code")
    "edit_file" -> part.arg("path")?.takeIf { '/' in it || '\\' in it }
    "read_file" -> part.first("find") ?: part.arg("path")?.takeIf { '/' in it || '\\' in it }
    "github" -> part.first("title") ?: part.first("text") ?: part.first("query")
    else -> part.first("query") ?: part.first("url") ?: part.first("name")
}?.takeIf { it.isNotBlank() }

fun rowOf(home: app.taude.data.Home, id: String): Row? = home.threads.firstOrNull { it.id == id }
