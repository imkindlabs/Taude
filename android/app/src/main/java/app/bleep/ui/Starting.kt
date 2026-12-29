// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Project
import app.bleep.data.Tabs
import app.bleep.data.files
import app.bleep.data.newProject
import app.bleep.data.workerOf
import app.bleep.nav.Place
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One thing to start with. [text] goes in the message box; what is missing in it is for the person to write. */
class Starter(val icon: ImageVector, val says: String, val text: String = says)

private val EMPTY = listOf(
    Starter(Icons.Globe, "Build a website for…", "Build a website for "),
    Starter(Icons.Play, "Make a small game for the browser", "Make a small game I can play in the browser: "),
    Starter(Icons.Terminal, "Write a script that…", "Write a script that "),
)

private val FULL = listOf(
    Starter(Icons.Book, "Explain how this project works"),
    Starter(Icons.Search, "Look for bugs and fix them"),
    Starter(Icons.Checklist, "Write tests for what changed last"),
)

/** Whether there is nothing of somebody's own in a folder. Hidden files are the tools' business. */
fun nothingIn(names: List<String>) = names.all { it.startsWith(".") }

/** A project nobody has worked in from here yet: what could be done, one tap away from being written. */
@Composable
fun CodeStart(app: Hub, place: Place, project: Project) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val frame = LocalFrame.current
    val empty by produceState<Boolean?>(null, remote, project.id) {
        value = null
        value = remote?.let { source -> runCatching { nothingIn(source.files(project.id, "").entries.map { it.name }) }.getOrDefault(false) }
    }
    val may = remote?.mayWrite == true
    Explained(
        if (may) "What should I work on?" else "Nothing here yet",
        if (may) "The work happens on ${workerOf(remote)}, in ${project.name}. It goes on when you put the phone away."
        else "What is worked on shows up here. This phone may look but not start anything. You can change that on your computer.",
        { CodeScene() },
    ) {
        // The place for them is kept while the folder is being looked at, so nothing jumps.
        if (may) Group(Modifier.padding(top = 22.dp).widthIn(max = 420.dp).dim(empty != null, 0f)) {
            (if (empty == true) EMPTY else FULL).forEach { one ->
                Line(one.says, icon = one.icon, enabled = empty != null, onClick = {
                    app.draft(app.draftKey(place)) { it.copy(text = one.text) }
                    frame.write()
                }, end = {})
            }
        }
    }
}

/** No project on the computer yet. A phone with every right makes one, any other one says where that is done. */
@Composable
fun FirstProject(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = remote
    val fresh = { app.stage.open { NewProjectSheet(app, it) }; Unit }
    val copy = { if (source != null) app.stage.open { RepositorySheet(app, it, source) }; Unit }
    // Nothing of the person's is on a rented machine, so there it begins with what they have on GitHub.
    if (source?.mayAll == true && source.way != null) Explained(
        "Start a project", "Take one of your repositories on GitHub, or begin with an empty folder. The work happens on ${workerOf(source)}, also while this phone is off.",
        "From GitHub", copy, "Empty project" to fresh,
    ) { CodeScene() }
    else if (source?.mayAll == true) Explained(
        "Start a project", "Your computer makes a new folder for it and keeps its history. To work in a folder you have already, open it in Bleep over there.",
        "New project", fresh, "From GitHub" to copy,
    ) { CodeScene() }
    else Explained("No project yet", "Open a folder in Bleep on your computer. Then you can start work in it from here.", { CodeScene() }) {}
}

/** The name is all the phone says. Where the folder goes is the computer's choice. */
@Composable
fun NewProjectSheet(app: Hub, layer: Layer) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val name = remember { TextFieldState() }
    val focus = remember { FocusRequester() }
    val frame = LocalFrame.current
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun make() {
        val source = remote ?: return
        if (name.text.isBlank() || busy) return
        busy = true
        problem = null
        app.launchSafely({
            val made = source.newProject(name.text.toString().trim())
            // The box only takes a project it can see.
            withTimeoutOrNull(6_000) { source.home.first { home -> home.projects.any { it.id == made.id } } }
            app.set { it.copy(project = made.id) }
            app.stage.say("It is in ${made.folder}")
            layer.close()
            if (app.places.value.now == Place(Tabs.CODE)) frame.write()
        }, { problem = it }) { busy = false }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Sheet(layer, "New project") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Field(name, "Name, like Flower shop", Modifier.fillMaxWidth().focusRequester(focus), options = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), onDone = { make() }, fill = look.card)
            Words("${app.worker(true)} makes a new, empty folder with this name.", Modifier.padding(horizontal = 4.dp), Type.note, look.soft)
            problem?.let { Words(it, Modifier.padding(horizontal = 4.dp), Type.small, look.warn) }
            WideButton(if (busy) "Making it" else "Make it", { make() }, Modifier.fillMaxWidth(), Look3.MAIN, name.text.isNotBlank() && !busy)
            remote?.let { source ->
                Group(Modifier.padding(top = 6.dp)) { Line("Take one from GitHub instead", detail = "A copy of one of your repositories", icon = Icons.GitHub, enabled = !busy, onClick = { layer.close(); app.stage.open { RepositorySheet(app, it, source) } }) }
            }
        }
        SheetEnd()
    }
}
