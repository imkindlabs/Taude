// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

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
import app.bleep.Hub
import app.bleep.data.Draft
import app.bleep.data.LookedBack
import app.bleep.data.Message
import app.bleep.data.Part
import app.bleep.data.Remote
import app.bleep.data.Rewound
import app.bleep.data.lookBack
import app.bleep.data.rewindFiles
import app.bleep.nav.Place
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Takes the chat back to before [message]. Asks about the files changed since, unless there is nothing to choose. */
fun rewind(app: Hub, place: Place, message: Message, parent: String) {
    val remote = app.remote.value ?: return
    if (remote.talk(place.id).value.run != null) return app.stage.say("Wait for the answer first, or stop it.")
    app.act {
        val since = remote.lookBack(place.id, message.id)
        val usual = app.settings.value.rewindFiles
        when {
            since.files.isEmpty() || usual == "keep" -> goBack(app, remote, place, message, parent, since, kept = true)
            !since.mayUndo -> {
                goBack(app, remote, place, message, parent, since, kept = true)
                app.stage.say("The files stay as they are. This phone may not change them.")
            }
            usual == "undo" -> goBack(app, remote, place, message, parent, since, kept = false)
            else -> app.stage.open { RewindSheet(it, since) { kept -> app.act { goBack(app, remote, place, message, parent, since, kept) } } }
        }
    }
}

private suspend fun goBack(app: Hub, remote: Remote, place: Place, message: Message, parent: String, since: LookedBack, kept: Boolean) {
    val done = if (kept) since else remote.rewindFiles(place.id, message = message.id)
    if (!kept && done.files.isEmpty()) throw IOException("The files could not be put back, so nothing was changed.")
    val pictures = message.parts.filter { it.t == Part.IMAGE }.mapNotNull { part ->
        try {
            withContext(Dispatchers.IO) {
                val raw = Seen.bytes(app, remote, part.src)
                BitmapFactory.decodeByteArray(raw, 0, raw.size)?.let { app.keepPicture(it, "Picture") }
            }
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            null
        }
    }
    if (pictures.size < message.parts.count { it.t == Part.IMAGE }) app.stage.say("Its picture could not be brought back into the box.")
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
    if (turn != null && app.remote.value?.rewindFiles(thread, undoTurn = turn)?.files.isNullOrEmpty()) {
        throw IOException("The files were changed again since then, so they stay as they are now.")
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
        Words("This message comes back into the box, and what came after it goes.", Modifier.padding(horizontal = 20.dp), Type.small, look.soft)
        Column(Modifier.padding(20.dp, 14.dp), Arrangement.spacedBy(4.dp)) {
            Words(if (since.files.size == 1) "One file was changed since then" else "${since.files.size} files were changed since then", style = Type.label)
            Names(since.files)
            if (since.stuck.isNotEmpty()) {
                Words("Changed outside this chat too, so they stay as they are", Modifier.padding(top = 8.dp), Type.label)
                Names(since.stuck)
            }
        }
        Column(Modifier.padding(horizontal = 12.dp).clip(Box14), Arrangement.spacedBy(2.dp)) {
            Line("Undo the file changes", detail = "They go back to how they were then", icon = Icons.Rewind, value = "", onClick = { pick(kept = false) })
            Line("Keep the file changes", detail = "Only the chat goes back, and the model is told", icon = Icons.Files, value = "", onClick = { pick(kept = true) })
        }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(SmallBox).toggleable(always, role = Role.Checkbox) { always = it }
                .heightIn(min = 48.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChosenBox(always)
            Words("Don't ask me again", Modifier.padding(start = 12.dp), Type.small)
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
        1 -> ", one file put back"
        else -> ", ${rewound.files} files put back"
    }
    Column(Modifier.weight(1f, fill = false).padding(start = 10.dp, end = 4.dp)) {
        Words("Rewound here$files", style = Type.small, color = look.soft)
        if (rewound.along.isNotEmpty()) Words("${rewound.along.joinToString(", ")} goes along again", style = Type.note, color = look.soft, lines = 1)
    }
    Tap("Undo rewind") { undoRewind(app, thread) }
}
