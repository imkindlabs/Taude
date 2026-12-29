// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Remote
import app.bleep.data.Told
import app.bleep.data.forget
import app.bleep.data.remember
import app.bleep.data.tell
import app.bleep.data.told
import java.io.IOException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce

/** What the model is told before every chat, and what it has learned about the person. Both live on the computer. */
@OptIn(FlowPreview::class)
@Composable
fun YouPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = remote?.takeIf { it.computer.collectAsStateWithLifecycle().value.level == "full" }
    if (source != null) ToComputer(app, source)
    if (source == null || app.here.models.collectAsStateWithLifecycle().value.models.isNotEmpty()) ToPhone(app)
}

/** What the models of this phone are told, those behind its keys too. */
@Composable
private fun ToPhone(app: Hub) {
    val words = remember { TextFieldState(app.settings.value.told) }
    LaunchedEffect(Unit) { snapshotFlow { words.text.toString() }.collect { text -> if (text != app.settings.value.told) app.set { it.copy(told = text) } } }
    Group(title = "Instructions on this phone", note = "Every chat with a model on this phone, or behind one of its keys, begins with this.") {
        Field(words, "For example: keep answers short. I work in a bakery and know little about computers.", Modifier.fillMaxWidth(), style = Type.body, single = false, minLines = 3, maxLines = 14, fill = look.card)
    }
}

@Composable
private fun ToComputer(app: Hub, source: Remote) {
    val words = remember(source) { TextFieldState() }
    var told by remember(source) { mutableStateOf<Told?>(null) }
    var kept by remember(source) { mutableStateOf("") }
    var problem by remember(source) { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(source, tries) {
        try {
            problem = null
            source.told().let {
                told = it
                kept = it.text
                words.setTextAndPlaceCursorAtEnd(it.text)
            }
            snapshotFlow { words.text.toString() }.debounce(900).collect { text ->
                if (text.trim() == kept) return@collect
                try {
                    source.tell(text)
                    kept = text.trim()
                    problem = null
                } catch (no: IOException) {
                    problem = no.message ?: "${app.worker(true)} can't be reached."
                }
            }
        } catch (no: IOException) {
            problem = no.message ?: "${app.worker(true)} can't be reached."
        }
    }
    // Leaving right after the last letter must not lose it.
    DisposableEffect(source) {
        onDispose {
            val text = words.text.toString()
            if (told != null && text.trim() != kept) app.act { source.tell(text) }
        }
    }
    val now = told
    if (now == null) {
        if (problem != null) Empty(Icons.Alert, "Not loaded", problem.orEmpty(), Modifier.padding(top = 60.dp)) { WideButton("Try again", { tries++ }) }
        return
    }
    val changed = words.text.toString().trim() != kept
    Group(title = "Instructions", note = problem ?: if (changed) "Saving" else "Every chat on ${app.worker()} and your phones begins with this.") {
        Field(words, "For example: keep answers short. I work in a bakery and know little about computers.", Modifier.fillMaxWidth(), style = Type.body, single = false, minLines = 3, maxLines = 14, fill = look.card)
    }
    Group(title = "Memory", note = if (now.memory.on && now.memory.facts.isEmpty()) "Nothing yet. It notes things as you talk, and you can take each one away here." else null) {
        SwitchLine("Remember things about me", now.memory.on, { on ->
            told = now.copy(memory = now.memory.copy(on = on))
            app.act {
                try {
                    told = source.remember(on)
                } catch (no: IOException) {
                    told = now
                    throw no
                }
            }
        }, "Lets the model note what you tell it, for later chats", Icons.Brain)
        now.memory.facts.forEach { fact ->
            Line(fact.text, end = {
                IconButton(Icons.Cross, "Forget: ${fact.text}", { app.act { told = source.forget(fact.key, now.memory.revision) } }, color = look.soft, size = 36.dp)
            })
        }
        if (now.memory.facts.size > 1) Line("Forget everything", icon = Icons.Bin, color = look.warn, onClick = {
            app.stage.open { ask ->
                Question(ask, "Forget everything?", "${now.memory.facts.size} things about you are deleted. Your chats stay.", "Forget", { app.act { told = source.forget("*", now.memory.revision) } }, warn = true)
            }
        })
    }
}
