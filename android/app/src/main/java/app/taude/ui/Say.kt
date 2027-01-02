// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import app.taude.data.Ask
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import app.taude.data.Row
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlinx.coroutines.delay

/** The time everything on screen agrees on. It moves on twice a minute. */
var clock by mutableLongStateOf(System.currentTimeMillis())
    private set

@Composable
fun KeepTime() = LaunchedEffect(Unit) {
    while (true) {
        clock = System.currentTimeMillis()
        delay(30_000)
    }
}

/** "2 min ago", as it is said. */
fun ago(at: Long, now: Long = maxOf(clock, at)): String {
    val minutes = (now - at) / 60_000
    return when {
        at <= 0 -> ""
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "yesterday"
        minutes < 7 * 24 * 60 -> "${minutes / 1440} days ago"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))
    }
}

/** "14:32 (2 min ago)". [time] is the time of day as this phone writes it; longer ago the date says more than counting. */
fun stamp(time: String, at: Long, now: Long = maxOf(clock, at)): String = when {
    at <= 0 -> ""
    now - at < 7L * 24 * 60 * 60_000 -> "$time (${ago(at, now)})"
    else -> "${ago(at, now)}, $time"
}

fun agoShort(at: Long): String {
    val minutes = (maxOf(clock, at) - at) / 60_000
    return when {
        at <= 0 -> ""
        minutes < 1 -> "now"
        minutes < 60 -> "$minutes min"
        minutes < 24 * 60 -> "${minutes / 60} h"
        minutes < 7 * 24 * 60 -> "${minutes / 1440} d"
        else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(at))
    }
}

fun lasted(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min ${seconds % 60} s"
        else -> "${seconds / 3600} h ${seconds % 3600 / 60} min"
    }
}

/** Which heading a chat stands under: Today, Yesterday, This week, or its month. */
fun dayName(at: Long, now: Long = maxOf(clock, at)): String {
    val day = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    fun number(c: Calendar) = c.get(Calendar.YEAR) * 366 + c.get(Calendar.DAY_OF_YEAR)
    val apart = number(today) - number(day)
    return when {
        apart <= 0 -> "Today"
        apart == 1 -> "Yesterday"
        apart < 7 -> "This week"
        day.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> day.getDisplayName(Calendar.MONTH, Calendar.LONG, java.util.Locale.getDefault()).orEmpty()
        else -> "${day.getDisplayName(Calendar.MONTH, Calendar.LONG, java.util.Locale.getDefault())} ${day.get(Calendar.YEAR)}"
    }
}

/** The end of a model's name is what tells it apart; where it was made and how it was packed is not. */
private val SIZE = Regex("\\d+(\\.\\d+)?[bmk]|gpt|glm|ai|it")

fun modelName(raw: String): String {
    var name = raw.substringAfterLast("::").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
    name = name.replace('\\', '/').trimEnd('/').substringAfterLast('/').removeSuffix(".gguf")
    name = name.replace(Regex("[-_]GGUF$", RegexOption.IGNORE_CASE), "")
    name = name.replace(Regex("[-_.:](UD[-_])?I?Q\\d\\w*$", RegexOption.IGNORE_CASE), "")
    name = name.replace('_', ' ').replace(Regex("(?<=[A-Za-z0-9])-(?=[A-Za-z0-9])"), " ").trim()
    // "qwen4 35b" reads as a file name. A name that already has capitals was written by someone who knows better.
    if (name.none(Char::isUpperCase)) name = name.split(' ').joinToString(" ") { word -> if (SIZE.matches(word)) word.uppercase() else word.replaceFirstChar(Char::uppercase) }
    return name.ifEmpty { "Model" }
}

private val SWITCH = listOf("off", "high")

fun effortName(level: String?, levels: List<String> = emptyList()): String = when (level) {
    null, "" -> ""
    // A model that only switches: beside its name a bare "On" would not say what is on.
    "off", "none" -> if (levels == SWITCH) "Thinking off" else "Off"
    "high" -> if (levels == SWITCH) "Thinking" else "High"
    "xhigh" -> "xhigh"
    else -> level.replaceFirstChar { it.uppercase() }
}

fun bytes(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    size < 1024L * 1024 * 1024 -> "%.1f MB".format(size / 1048576.0)
    else -> "%.1f GB".format(size / 1073741824.0)
}

/** "terminal: npm test" from the computer's list, in words. */
fun doing(row: Row): String {
    val (tool, what) = row.line.split(": ", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    if (row.state == Row.ASK) return row.ask?.let(::askTitle) ?: askTitle(tool)
    if (what.isEmpty() || ' ' in tool) return row.line.trim()
    return "${stepDoing(tool)} $what".trim()
}

/** What a question for permission is about. */
/** A question in one line, with the file it is about. */
fun askTitle(ask: Ask): String {
    val file = (ask.args["path"] as? JsonPrimitive)?.contentOrNull.orEmpty().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
    return if (ask.tool == "edit_file" && file.isNotBlank()) "Wants to edit $file" else askTitle(ask.tool)
}

/** What a notification says without being opened: as little as possible in front, so that the request itself has the room. */
fun askLine(ask: Ask, wish: Wish): String {
    val first = wish.text.lineSequence().first()
    return when (ask.tool) {
        "edit_file" -> askTitle(ask)
        "terminal", "python" -> "Run: $first"
        "github" -> first
        else -> "${askTitle(ask)}: $first"
    }
}

/** Whether that line shows all there is to allow, on a narrow phone too. */
fun seenWhole(ask: Ask, wish: Wish): Boolean {
    val line = askLine(ask, wish)
    return !ask.cut && ask.paths == null && wish.dangers.isEmpty() && line.length <= 40 && line.endsWith(wish.text)
}

fun askTitle(tool: String): String = when {
    tool == "terminal" -> "Wants to run a command"
    tool == "python" -> "Wants to run Python"
    tool == "edit_file" -> "Wants to edit a file"
    tool == "web_search" -> "Wants to search the web"
    tool == "github" -> "Wants to use GitHub"
    tool == "read_terminal" -> "Wants to read the computer's terminal"
    tool.startsWith("mcp__") -> "Wants to use ${appName(tool)}"
    tool.isEmpty() -> "Waiting for your input"
    else -> "Wants to use ${tool.replace('_', ' ')}"
}

fun appName(tool: String): String =
    tool.removePrefix("mcp__").substringBefore("__").replace('_', ' ').replaceFirstChar { it.uppercase() }

fun stepDoing(tool: String): String = when (tool) {
    "terminal" -> "Running"
    "python" -> "Running Python"
    "edit_file" -> "Editing"
    "view_image" -> "Viewing"
    "read_file" -> "Reading"
    "web_search" -> "Searching for"
    "fetch_url" -> "Reading"
    "search_knowledge_base" -> "Searching your documents for"
    "search_conversation" -> "Searching this chat for"
    "read_skill" -> "Opening the skill"
    "render_html" -> "Creating a page"
    "update_todos" -> "Planning"
    "read_terminal" -> "Reading the terminal"
    "generate_image" -> "Creating an image"
    else -> if (tool.startsWith("mcp__")) "Using ${appName(tool)}" else tool.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
