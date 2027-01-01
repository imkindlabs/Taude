// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import app.taude.line.Line
import kotlinx.serialization.Serializable

/** One open chat as the phone knows it. */
data class Talk(
    val head: ThreadHead? = null,
    val messages: List<Message> = emptyList(),
    /** Older messages wait on the computer. */
    val more: Boolean = false,
    val run: String? = null,
    val deleted: Boolean = false,
    val queue: List<Waiting> = emptyList(),
    /** Set while the chat is shown only up to where it was taken back to. */
    val rewound: Rewound? = null,
    /** The first message the model still sees, once the chat has outgrown its memory. Only for chats on this phone. */
    val edge: String? = null,
) {
    /** The chat as somebody sees it who took it back. Once it goes on from there, or on the computer, that is over. */
    fun upTo(rewound: Rewound?): Talk {
        val at = if (rewound == null) -1 else messages.indexOfFirst { it.id == rewound.message }
        return if (at < 0) this else copy(messages = messages.take(at), rewound = rewound)
    }
}

/** A chat taken back to an earlier message. The computer hears of it with the next one, so until then it can be undone. */
data class Rewound(
    /** The message that came back into the box, and the one before it. */
    val message: String,
    val parent: String,
    /** What the model has to know about files that kept their changes. */
    val note: String? = null,
    val before: Draft = Draft(),
    val put: Draft = Draft(),
    val files: Int = 0,
    val undoTurn: String? = null,
    /** Files that were sent with the message. Only the computer has them, and it attaches them again. */
    val along: List<String> = emptyList(),
)

@Serializable
private data class Op(
    val op: String,
    // Lists.
    val threads: List<Row> = emptyList(),
    val projects: List<Project> = emptyList(),
    val row: Row? = null,
    // A chat.
    val thread: ThreadHead? = null,
    val messages: List<Message> = emptyList(),
    val more: Boolean = false,
    val run: String? = null,
    val message: Message? = null,
    val id: String = "",
    val i: Int = 0,
    val part: Part? = null,
    val x: String = "",
    val ids: List<String> = emptyList(),
    val queue: List<Waiting> = emptyList(),
    val model: Running? = null,
    val doing: Doing? = null,
    // The clipboard.
    val on: Boolean = false,
    val mark: Long? = null,
)

/** What a line says about the computer's clipboard, or null when it is about something else. */
fun clipIn(line: String): FarClip? =
    if ("\"clipboard\"" !in line) null else Line.json.decodeFromString<Op>(line).let { op -> if (op.op == "clipboard") FarClip(op.on, op.mark) else null }

/** The line and this phone no longer agree on what is shown. The chat is asked for whole again. */
class OutOfStep : IllegalStateException("The change does not fit what is shown")

/** The computer sends a list or a chat once and then only what changed; these put the changes in. */
fun Home.take(line: String): Home {
    val op = Line.json.decodeFromString<Op>(line)
    return when (op.op) {
        "home" -> Home(op.threads, op.projects, model)
        "model" -> copy(model = op.model)
        "projects" -> copy(projects = op.projects)
        "gone" -> copy(threads = threads.filter { it.id != op.id })
        "row" -> {
            val row = op.row ?: return this
            // New and changed chats go where the computer's own order would put them.
            copy(threads = (threads.filter { it.id != row.id } + row).sortedByDescending { it.at })
        }
        else -> this
    }
}

fun Talk.take(line: String): Talk {
    val op = Line.json.decodeFromString<Op>(line)
    return when (op.op) {
        "thread" -> Talk(op.thread, op.messages, op.more, op.run, queue = op.queue)
        "head" -> copy(head = op.thread ?: head)
        "queue" -> copy(queue = op.queue)
        "deleted" -> copy(deleted = true, run = null)
        "message" -> {
            val message = op.message ?: return this
            val known = messages.indexOfFirst { it.id == message.id }
            val next = if (known < 0) messages + message else messages.replaced(known, message)
            copy(messages = next, run = next.lastOrNull { it.running }?.let { it.run ?: run })
        }
        "part" -> changed(op.id) { message ->
            val part = op.part ?: return@changed message
            when (op.i) {
                in message.parts.indices -> message.copy(parts = message.parts.replaced(op.i, part))
                message.parts.size -> message.copy(parts = message.parts + part)
                else -> throw OutOfStep()
            }
        }
        "add" -> changed(op.id) { message ->
            val part = message.parts.getOrNull(op.i) ?: throw OutOfStep()
            message.copy(parts = message.parts.replaced(op.i, part.copy(x = part.x + op.x)))
        }
        "doing" -> changed(op.id) { it.copy(doing = op.doing) }
        "order" -> {
            val known = messages.associateBy { it.id }
            copy(messages = op.ids.map { known[it] ?: throw OutOfStep() })
        }
        else -> this
    }
}

private fun Talk.changed(id: String, change: (Message) -> Message): Talk {
    val at = messages.indexOfLast { it.id == id }
    if (at < 0) throw OutOfStep()
    return copy(messages = messages.replaced(at, change(messages[at])))
}

private fun <T> List<T>.replaced(at: Int, item: T): List<T> = toMutableList().also { it[at] = item }
