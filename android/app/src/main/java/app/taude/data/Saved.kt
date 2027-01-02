// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import androidx.compose.runtime.Immutable
import app.taude.cloud.Berth
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class Settings(
    /** system, dark or light. */
    val look: String = "system",
    /** boxy, mixed or round, see [app.taude.ui.Corners]. */
    val corners: String = "boxy",
    val tabs: List<String> = Tabs.DEFAULT,
    val haptics: Boolean = true,
    /** Hides the bar in an open chat, for more room. */
    val roomyChats: Boolean = false,
    /** The tab a freshly started app opens; null is wherever it was left. */
    val first: String? = null,
    /** Whether the app is locked at all. How is kept apart and sealed, see [Guard]. */
    val lock: Boolean = false,
    /** A message written while the model works: wait for the end, or stop it and go first. */
    val sendAtOnce: Boolean = false,
    val showThinking: Boolean = false,
    /** Offer what could be said next, when an answer asks for it. */
    val suggest: Boolean = true,
    /** What a rewind does with the files changed since: ask, undo or keep. */
    val rewindFiles: String = "ask",
    val wrapCode: Boolean = false,
    /** Plus and minus next to the numbers of changed lines. */
    val signs: Boolean = false,
    val codeSize: Int = 13,
    val tellDone: Boolean = true,
    val tellAsk: Boolean = true,
    /** Who writes down what is said: phone or computer. */
    val ears: String = "computer",
    /** Who reads aloud: computer or phone. */
    val mouth: String = "computer",
    /** The computer's voice this phone likes best; null is the one downloaded last. */
    val voice: String? = null,
    /** New responses are read aloud by themselves. */
    val aloud: Boolean = false,
    /** How fast is read, 1 is normal. */
    val pace: Float = 1f,
    /** Stay connected in the background even when nothing runs. */
    val stayConnected: Boolean = false,
    // What a new chat starts with.
    val model: String? = null,
    /** The last one chosen on the computer. Code always runs there, also when new chats begin on this phone. */
    val far: String? = null,
    val effort: String? = null,
    val mode: String = "auto",
    val search: Boolean = false,
    val files: Boolean = true,
    /** The connected apps a new chat may use; null goes by the computer. */
    val connectors: List<String>? = null,
    val project: String? = null,
    /** How the list of sessions is grouped: date, status, project or none. */
    val group: String = "date",
    /** The computer in use. */
    val source: String? = null,
    /** How hard each model of this phone's own thinks, once somebody chose that. */
    val efforts: Map<String, String> = emptyMap(),
    /** The models behind a key that were used last, newest first. A company can have hundreds. */
    val lately: List<String> = emptyList(),
    /** What the models of this phone should know about its owner. The computer has its own words for that. */
    val told: String = "",
    /** Who makes the pictures: null or "computer", or a model behind a key as "key::model". */
    val painter: String? = null,
    /** The outline of the next picture, one of [app.taude.phone.Shape]. */
    val shape: String = "SQUARE",
    /** How copied text gets from one device to the other, see [Clips]. */
    val clip: String = Clips.BY_HAND,
    /** The last news that was closed or followed. */
    val news: String? = null,
    /** Whether the app asks GitHub for newer versions by itself. */
    val updates: Boolean = true,
    /** The newer version its owner has seen on the page about the app. */
    val later: String? = null,
)

/** What the computer is asked for when something new begins there. */
val Settings.onComputer: String? get() = if (Here.owns(model)) far else model

object Tabs {
    const val CHAT = "chat"
    const val CODE = "code"
    const val IMAGES = "images"
    const val FILES = "files"
    const val COMPUTER = "computer"
    const val TASKS = "tasks"
    const val MODELS = "models"

    val ALL = listOf(CHAT, CODE, IMAGES, FILES, TASKS, MODELS, COMPUTER)

    /** The same with and without a computer: a tab that needs one says so, instead of coming and going. */
    val DEFAULT = listOf(CHAT, CODE, IMAGES, MODELS, COMPUTER)

    /** What does something on a phone alone. */
    val ALONE = listOf(CHAT, IMAGES, MODELS, COMPUTER)
    const val FEWEST = 2

    /** What was saved may name a tab this version does not have, or have too few. */
    fun usable(saved: List<String>): List<String> {
        val known = saved.filter { it in ALL }.distinct()
        return if (known.size >= FEWEST) known else DEFAULT
    }
}

/** A linked computer, with the key only it and this phone have. */
@Serializable
data class Computer(
    val id: String,
    /** The 32-byte key in base64. The file that holds this is sealed. */
    val key: String,
    val name: String,
    val addresses: List<String>,
    val level: String = "chat",
    val seenAt: Long = 0,
    /** Where it leaves notes for this phone, see [app.taude.line.Note]. Empty while it can't be reached from anywhere. */
    val note: String = "",
    /** What it is called by over the [app.taude.line.Direct] line. Empty while it can't be reached from anywhere. */
    val direct: String = "",
    /** For a cloud machine, which has no address but a sign-in over SSH. */
    val berth: Berth? = null,
)

@Immutable
@Serializable
data class DraftPicture(val id: String, val name: String, val file: String, val type: String = "image/jpeg")

@Immutable
@Serializable
data class DraftFile(val id: String, val name: String, val text: String, val type: String = "text/plain")

/** What was written and not sent. It survives everything, the app being closed included. */
@Immutable
@Serializable
data class Draft(
    val text: String = "",
    val pictures: List<DraftPicture> = emptyList(),
    val files: List<DraftFile> = emptyList(),
    val quotes: List<Quoted> = emptyList(),
) {
    val empty get() = text.isBlank() && pictures.isEmpty() && files.isEmpty() && quotes.isEmpty()
}
