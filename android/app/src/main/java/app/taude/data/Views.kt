// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a computer sends, as it sends it (`studio/backend/core/linked_devices/overview.py` and `view.py`). */

@Immutable
@Serializable
data class Ask(
    val id: String,
    val tool: String = "",
    val args: JsonObject = NO_ARGS,
    /** Where the whole question is, when it was too long to send along. */
    val message: String = "",
    val step: String = "",
    val cut: Boolean = false,
    val paths: JsonObject? = null,
)

/** A pull request on GitHub. */
@Immutable
@Serializable
data class Pull(
    val number: Int = 0,
    val state: String = OPEN,
    val added: Int? = null,
    val removed: Int? = null,
    val title: String = "",
    val url: String = "",
    val head: String? = null,
    val base: String? = null,
    val sha: String? = null,
    val repository: String = "",
    /** How its automatic checks stand: failed, running or passed. */
    val checks: String? = null,
    /** It cannot be merged as it is: the same lines changed on both sides. */
    val conflicts: Boolean = false,
) {
    val failed: Boolean get() = checks == "failed"
    val live: Boolean get() = state == OPEN || state == DRAFT

    companion object {
        const val OPEN = "open"
        const val DRAFT = "draft"
        const val MERGED = "merged"
        const val CLOSED = "closed"
    }
}

@Immutable
@Serializable
data class Row(
    val id: String,
    val title: String = "",
    val at: Long = 0,
    val model: String = "",
    val state: String = IDLE,
    val line: String = "",
    val project: String? = null,
    val code: Boolean = false,
    val pinned: Boolean = false,
    val task: Boolean = false,
    val run: String? = null,
    val ask: Ask? = null,
    /** Messages waiting on the computer for the answer before them. */
    val waiting: Int = 0,
    /** Somebody stopped its last answer, here or on the computer. */
    val stopped: Boolean = false,
    val pull: Pull? = null,
) {
    companion object {
        const val IDLE = "idle"
        const val FAILED = "failed"
        const val WORK = "work"
        const val ASK = "ask"
    }
}

@Immutable
@Serializable
data class Project(
    val id: String,
    val name: String = "",
    val code: Boolean = false,
    val folder: String? = null,
    val branch: String? = null,
    /** The last commit there. */
    val tip: String? = null,
    /** Its work goes to GitHub after every answer. */
    val sends: Boolean = false,
    val at: Long = 0,
)

@Immutable
@Serializable
data class Home(val threads: List<Row> = emptyList(), val projects: List<Project> = emptyList(), val model: Running? = null)

@Immutable
@Serializable
data class ThreadProject(val id: String, val name: String = "", val code: Boolean = false, val folder: Boolean = false, val branch: String? = null)

@Immutable
@Serializable
data class ThreadHead(
    val id: String,
    val title: String = "",
    val model: String = "",
    val at: Long = 0,
    val archived: Boolean = false,
    val effort: String? = null,
    val thinking: Boolean? = null,
    val mode: String? = null,
    val full: Boolean = false,
    val search: Boolean? = null,
    /** Whether the model may make files. Null goes by what is usual on the computer. */
    val files: Boolean? = null,
    val project: ThreadProject? = null,
    val private: Boolean = false,
    /** The connected apps it uses. Null goes by what is usual on the computer. */
    val connectors: List<String>? = null,
    /** How many commands still run although the answer went on without them. */
    val background: Int = 0,
    /** Pinned answers, by the message that asked for them. */
    val pins: List<String> = emptyList(),
)

@Immutable
@Serializable
data class Picture(val src: String, val title: String = "") {
    /** The same for a row of small ones. Only what is kept in a chat comes in a small size too. */
    val small get() = if (src.startsWith("/api/linked/threads/") && "?" !in src) "$src?thumb=480" else src
}

/** A file a step left on the computer. [src] is where it can be had from. */
@Immutable
@Serializable
data class Left(val src: String, val title: String = "", val size: Long? = null)

/** One piece of a message. [t] says which: text, think, tool, image, file or source. */
@Immutable
@Serializable
data class Part(
    val t: String,
    val x: String = "",
    val open: Boolean = false,
    val id: String = "",
    val name: String = "",
    val args: JsonObject = NO_ARGS,
    val out: String? = null,
    val live: Boolean = false,
    val cut: Boolean = false,
    val state: String = "",
    val ask: String? = null,
    val paths: JsonObject? = null,
    val pictures: List<Picture> = emptyList(),
    val files: List<Left> = emptyList(),
    val src: String = "",
    val kind: String = "",
    val size: Long? = null,
    val url: String = "",
    val title: String = "",
) {
    fun arg(name: String): String? = (args[name] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val TEXT = "text"
        const val THINK = "think"
        const val TOOL = "tool"
        const val IMAGE = "image"
        const val FILE = "file"
        const val SOURCE = "source"
    }
}

@Immutable
@Serializable
data class Info(
    val model: String? = null,
    val provider: String? = null,
    val ms: Double? = null,
    val tps: Double? = null,
    val tokens: Double? = null,
    val thought: Double? = null,
    val incomplete: String? = null,
    val error: String? = null,
    /** How many tokens of the model's memory this chat fills after it. */
    val used: Long? = null,
)

@Immutable
@Serializable
data class Message(
    val id: String,
    val role: String = "",
    val at: Long = 0,
    val parts: List<Part> = emptyList(),
    val info: Info? = null,
    val quotes: List<JsonElement> = emptyList(),
    val running: Boolean = false,
    /** The run that is writing it, to stop it by. */
    val run: String? = null,
    val status: String? = null,
    val failed: Boolean = false,
    val spoken: Boolean = false,
    /** The computer sent it by itself, and what for: "checks" are the failed ones of a pull request. */
    val auto: String? = null,
    val doing: Doing? = null,
) {
    val mine get() = role == "user"
    val text get() = parts.filter { it.t == Part.TEXT }.joinToString("\n\n") { it.x }

    /** What was said after the last step; the notes between the steps are not read aloud. */
    val said get() = parts.drop(parts.indexOfLast { it.t == Part.TOOL } + 1).filter { it.t == Part.TEXT }.joinToString("\n\n") { it.x }.ifBlank { text }
}

/** What happens before the next words come: older messages are summed up, or the chat is read, so far by [share] percent. */
@Immutable
@Serializable
data class Doing(val what: String = "", val share: Int? = null)

@Immutable
@Serializable
data class Model(
    val id: String,
    val name: String = "",
    val loaded: Boolean = false,
    val quant: String? = null,
    val context: Long? = null,
    val from: String? = null,
    val kind: String? = null,
    /** Behind a connection, but on the computer itself or on the same network. */
    val near: Boolean = false,
    /** For a server of one's own: "on", "starting" or "off". Null when it was not asked. */
    val state: String? = null,
    /** It can look at pictures. */
    val sees: Boolean = false,
    /** The stops of its effort bar, lowest first. Empty when there is nothing to choose. */
    val efforts: List<String> = emptyList(),
    /** Where it stands when nobody chose one, as far as that is known. */
    val usual: String? = null,
)

@Immutable
@Serializable
data class Running(
    val id: String? = null,
    val name: String? = null,
    val vision: Boolean = false,
    val context: Long? = null,
    val efforts: List<String> = emptyList(),
    val usual: String? = null,
)

private val SCALE = listOf("off", "minimal", "low", "medium", "high", "xhigh", "max")

/** Where the effort bar stands. The computer fits a [chosen] level that the model lacks in the same way. */
fun standsAt(chosen: String?, levels: List<String>, usual: String?): String? = when {
    levels.isEmpty() -> null
    chosen in levels -> chosen
    chosen == "off" -> levels.first()
    chosen == "xhigh" && "max" in levels -> "max"
    usual in levels -> usual
    chosen != null -> levels.lastOrNull { it != "off" && SCALE.indexOf(it) < SCALE.indexOf(chosen) } ?: levels.first { it != "off" }
    else -> listOf("medium", "high").firstOrNull { it in levels } ?: levels.last()
}

@Serializable
data class Models(
    val models: List<Model> = emptyList(),
    val now: Running? = null,
    /** The computer was asked, so an empty list means it has none. */
    val known: Boolean = false,
)

fun isConnection(model: String) = model.startsWith("external::")

/**
 * The model from the list that answers when [wanted] was picked some time ago. Null means the one that
 * runs on the computer, or none when nothing runs there.
 *
 * What was said to a model on the computer never goes to a company's server because that model stopped,
 * nor from one company to another: only a [fresh] chat takes the one connection there is by itself.
 */
fun Models.settle(wanted: String?, running: Running?, fresh: Boolean): Model? {
    val own = models.firstOrNull { it.id == wanted }
    return when {
        own != null && (own.loaded || own.from != null) -> own
        // The list is not here yet: believe what was picked.
        !known && models.isEmpty() && wanted != null && isConnection(wanted) -> Model(wanted, wanted.substringAfterLast("::"), loaded = true, from = "")
        running?.id != null -> null
        // With only one to choose from there is nothing to ask.
        fresh && (wanted == null || isConnection(wanted)) -> models.singleOrNull { it.loaded }
        else -> null
    }
}

/** The stopped model on the computer that would answer once it is started: the picked one, the one that answered [last], or the only one. */
fun Models.stopped(wanted: String?, last: String?): Model? {
    if (wanted != null && isConnection(wanted)) return null
    val here = models.filter { it.from == null && !it.loaded }
    fun called(name: String?) = name?.let { here.firstOrNull { model -> model.id == it || model.id.substringAfterLast('/') == it.substringAfterLast('/') } }
    return called(wanted) ?: called(last) ?: here.singleOrNull()
}

@Serializable
data class DeviceSelf(val id: String = "", val name: String = "", val level: String = "watch")

@Serializable
data class Me(
    val device: DeviceSelf = DeviceSelf(),
    val computer: String = "",
    val addresses: List<String> = emptyList(),
    val note: String = "",
    val direct: String = "",
    /** Of the Taude there. One from before it was told says nothing. */
    val version: String = "",
    val model: Running? = null,
)

/** A message that waits on the computer until the answer before it is done. */
@Immutable
@Serializable
data class Waiting(
    val id: String,
    val text: String = "",
    val at: Long = 0,
    val pictures: Int = 0,
    val files: Int = 0,
    val quotes: Int = 0,
    /** It waits for the person, not for the model: the answer before it was stopped or failed. */
    val held: Boolean = false,
    val problem: String? = null,
)

@Serializable
data class Attached(val name: String, val type: String, val data: String? = null, val text: String? = null)

@Serializable
data class Quoted(val text: String, val note: String = "")

@Serializable
data class Turn(
    val messageId: String,
    val runId: String,
    val text: String = "",
    val threadId: String? = null,
    val projectId: String? = null,
    val attachments: List<Attached> = emptyList(),
    val quotes: List<Quoted> = emptyList(),
    val model: String? = null,
    val effort: String? = null,
    val mode: String? = null,
    val search: Boolean? = null,
    val files: Boolean? = null,
    val parentId: String? = null,
    /** The message this is a changed version of. Its pictures, files and quotes go along. */
    val replaces: String? = null,
    /** The message the chat was taken back to, and what the model has to know about the files since. */
    val rewound: String? = null,
    val note: String? = null,
    val wait: Boolean = false,
    val private: Boolean = false,
    val connectors: List<String>? = null,
    /** Said in a call: the answer is short and read aloud. */
    val spoken: Boolean = false,
)

@Serializable
data class Started(val threadId: String, val messageId: String, val runId: String, val answerId: String? = null, val waiting: Boolean = false)

/** The files a chat changed since a message. [stuck] were changed by somebody else too. */
@Serializable
data class LookedBack(
    val files: List<String> = emptyList(),
    val stuck: List<String> = emptyList(),
    val undoTurn: String? = null,
    val note: String? = null,
    val mayUndo: Boolean = false,
)

val NO_ARGS = JsonObject(emptyMap())
