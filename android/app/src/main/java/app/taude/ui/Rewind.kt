// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.taude.Hub
import app.taude.data.Draft
import app.taude.data.LookedBack
import app.taude.data.Message
import app.taude.data.Part
import app.taude.data.Source
import app.taude.data.Rewound
import app.taude.nav.Place
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Takes the chat back to before [message]. Asks about the files changed since, unless there is nothing to choose. */
fun rewind(app: Hub, place: Place, message: Message, parent: String) {
    val source = app.sourceOf(place.id) ?: return
    if (source.talk(place.id).value.run != null) return app.stage.say("Wait for the response to finish, or stop it.")
    app.act {
        val since = source.lookBack(place.id, message.id)
        val usual = app.settings.value.rewindFiles
        when {
            since.files.isEmpty() || usual == "keep" -> goBack(app, source, place, message, parent, since, kept = true)
            !since.mayUndo -> {
                goBack(app, source, place, message, parent, since, kept = true)
                app.stage.say("Files are left unchanged. This phone doesn't have permission to change them.")
            }
            usual == "undo" -> goBack(app, source, place, message, parent, since, kept = false)
            else -> app.stage.open { RewindSheet(it, since) { kept -> app.act { goBack(app, source, place, message, parent, since, kept) } } }
        }
    }
}

private suspend fun goBack(app: Hub, source: Source, place: Place, message: Message, parent: String, since: LookedBack, kept: Boolean) {
    val done = if (kept) since else source.rewindFiles(place.id, message = message.id)
    if (!kept && done.files.isEmpty()) throw IOException("The files could not be restored, so nothing was changed.")
    val pictures = message.parts.filter { it.t == Part.IMAGE }.mapNotNull { part ->
        try {
            withContext(Dispatchers.IO) {
                val raw = Seen.bytes(app, part.src)
                BitmapFactory.decodeByteArray(raw, 0, raw.size)?.let { app.keepPicture(it, "Image") }
            }
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            null
        }
    }
    if (pictures.size < message.parts.count { it.t == Part.IMAGE }) app.stage.say("Its image couldn't be restored to the message box.")
    val before = app.draft(place.id)
    val put = Draft(message.text, pictures, emptyList(), quotesOf(message))
    val along = message.parts.filter { it.t == Part.FILE }.map { it.name.ifBlank { "File" } }
    app.draft(place.id) { put }
    app.rewound.update { it + (place.id to Rewound(message.id, parent, done.note, before, put, if (kept) 0 else done.files.size, done.undoTurn.takeIf { !kept }, along)) }
}

/** Everything as before: the chat, the message box and the files. */
fun undoRewind(app: Hub, thread: String) = app.act {
    val was = app.rewound.value[thread] ?: return@act
    val turn = was.undoTurn
    if (turn != null && app.sourceOf(thread)?.rewindFiles(thread, undoTurn = turn)?.files.isNullOrEmpty()) {
        throw IOException("The files have been modified since and are left unchanged.")
    }
    app.rewound.update { it - thread }
    app.draft(thread) { now -> if (now == was.put) was.before else now }
}

@Composable
private fun RewindSheet(layer: Layer, since: LookedBack, onPick: (kept: Boolean) -> Unit) {
    var always by remember { mutableStateOf(false) }
    val app = hub
    fun pick(kept: Boolean) {
        layer.close()
        if (always) app.set { it.copy(rewindFiles = if (kept) "keep" else "undo") }
        onPick(kept)
    }
    Sheet(layer, "Rewind to here") {
        Words("Returns this message to the message box and removes everything after it.", Modifier.padding(horizontal = 20.dp), Type.small, look.soft)
        Column(Modifier.padding(20.dp, 14.dp), Arrangement.spacedBy(4.dp)) {
            Words(if (since.files.size == 1) "One file was changed since then" else "${since.files.size} files were changed since then", style = Type.label)
            Names(since.files)
            if (since.stuck.isNotEmpty()) {
                Words("Also changed outside this chat, left unchanged", Modifier.padding(top = 8.dp), Type.label)
                Names(since.stuck)
            }
        }
        Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
            Line("Undo the file changes", detail = "Restores their state from before this message", icon = Icons.Rewind, value = "", onClick = { pick(kept = false) })
            Line("Keep the file changes", detail = "Rewinds the chat only and informs the model", icon = Icons.Files, value = "", onClick = { pick(kept = true) })
        }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(SmallBox).toggleable(always, role = Role.Checkbox) { always = it }
                .heightIn(min = 48.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChosenBox(always)
            Words("Don't ask again", Modifier.padding(start = 12.dp), Type.small)
        }
        SheetEnd()
    }
}

@Composable
private fun Names(files: List<String>) {
    files.take(SHOWN).forEach { Words(it, style = Type.code, color = look.soft, lines = 1) }
    if (files.size > SHOWN) Words("and ${files.size - SHOWN} more", style = Type.note, color = look.soft)
}

private const val SHOWN = 5

/** Ends a chat that was taken back, until the next message goes on from there. */
@Composable
fun RewoundLine(app: Hub, thread: String, rewound: Rewound) = Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
    Sign(Icons.Rewind, color = look.soft, size = 17.dp)
    val files = when (rewound.files) {
        0 -> ""
        1 -> ", 1 file restored"
        else -> ", ${rewound.files} files restored"
    }
    Column(Modifier.weight(1f, fill = false).padding(start = 10.dp, end = 4.dp)) {
        Words("Rewound here$files", style = Type.small, color = look.soft)
        if (rewound.along.isNotEmpty()) Words("${rewound.along.joinToString(", ")} reattached", style = Type.note, color = look.soft, lines = 1)
    }
    Tap("Undo rewind") { undoRewind(app, thread) }
}
