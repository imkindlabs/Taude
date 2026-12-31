// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taude.Hub
import app.taude.data.Behind
import app.taude.data.Part
import app.taude.data.Talk
import app.taude.data.behind
import app.taude.data.stopBehind
import java.io.IOException
import kotlinx.coroutines.delay

/** What still runs, or ran, behind the answers of a chat: servers, long tests, downloads. */
@Composable
private fun behindOf(app: Hub, thread: String): Pair<List<Behind>?, String?> {
    var all by remember(thread) { mutableStateOf<List<Behind>?>(null) }
    var problem by remember(thread) { mutableStateOf<String?>(null) }
    val life = LocalLifecycleOwner.current
    LaunchedEffect(thread) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    all = app.remote.value?.behind(thread)
                    problem = null
                } catch (no: IOException) {
                    problem = no.message ?: "${app.worker(true)} can't be reached."
                }
                delay(if (all.orEmpty().any { it.running }) 2_000 else 8_000)
            }
        }
    }
    return all to problem
}

/** What the model called it when it started it, or else its first line. */
private fun nameOf(task: Behind, talk: Talk): String = talk.messages.asReversed().firstNotNullOfOrNull { message ->
    message.parts.lastOrNull { it.t == Part.TOOL && (it.arg("command") ?: it.arg("code"))?.take(2000) == task.command }?.arg("description")
}?.ifBlank { null } ?: task.command.trim().lineSequence().first().take(200)

@Composable
fun BehindSheet(app: Hub, layer: Layer, thread: String) = Sheet(layer, "Background tasks") {
    val remote by app.remote.collectAsStateWithLifecycle()
    val talk = talkOf(app, thread)
    val (all, problem) = behindOf(app, thread)
    when {
        all == null -> if (problem != null) Empty(Icons.Alert, "Not loaded", problem, Modifier.padding(vertical = 40.dp))
        all.isEmpty() -> Empty(Icons.Terminal, "Nothing runs in the background", "When a command takes long, the answer can go on without it. It then shows up here.", Modifier.padding(vertical = 40.dp))
        else -> LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val (now, over) = all.partition { it.running }
            listOf("Running" to now, "Finished ${over.size}" to over).filter { it.second.isNotEmpty() }.forEach { (name, tasks) ->
                item(name) { Words(name, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp), Type.section, look.soft) }
                itemsIndexed(tasks, { _, task -> task.id }) { i, task ->
                    Line(
                        nameOf(task, talk), Modifier.animateItem().clip(joinedDown(i == 0, i == tasks.lastIndex)), detail = howItStands(task), icon = Icons.Terminal,
                        onClick = { app.stage.open { OneBehind(app, it, thread, task, nameOf(task, talk)) } },
                    )
                }
            }
        }
    }
    SheetEnd()
}

private fun howItStands(task: Behind) = listOfNotNull(
    if (task.kind == "python") "Python" else "Shell", lasted(task.ms),
    when {
        task.running -> null
        task.by == "user" -> "stopped by you"
        task.state == "stopped" -> "stopped"
        (task.code ?: 0) != 0 -> "ended with error ${task.code}"
        else -> null
    },
).joinToString(" · ")

@Composable
private fun OneBehind(app: Hub, layer: Layer, thread: String, first: Behind, name: String) {
    val task = behindOf(app, thread).first?.firstOrNull { it.id == first.id } ?: first
    Sheet(layer, name, full = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateSquare(if (task.running) look.ink else look.faint, breathing = task.running)
                Words((if (task.running) "Running · " else "Finished · ") + howItStands(task), Modifier.padding(start = 9.dp), Type.small, look.soft)
            }
            CodeBox(task.command, if (task.kind == "python") "python" else "bash")
            val tail = task.tail
            if (!tail.isNullOrBlank()) {
                Words(if (task.lines > tail.count { it == '\n' } + 1) "The end of what it wrote" else "What it wrote", Modifier.padding(top = 6.dp), Type.section, look.soft)
                CodeBox(tail, "")
            }
        }
        if (task.running && app.remote.value?.mayWrite == true) WideButton("Stop it", { app.act { app.remote.value?.stopBehind(thread, task.id) } }, Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth(), Look3.WARN)
        SheetEnd()
    }
}
