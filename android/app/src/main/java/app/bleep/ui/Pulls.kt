// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Pull
import app.bleep.data.Reach
import app.bleep.data.ThreadProject
import app.bleep.data.Work
import app.bleep.data.mergePull
import app.bleep.data.openPull
import app.bleep.data.work
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Goes up when something was saved, sent or merged, so a chat looks again at what its work comes to. */
private var workLooks by mutableIntStateOf(0)

fun lookAtWorkAgain() { workLooks++ }

/** What the chat's work comes to. It is asked for when an answer ends, not while files are still changing. */
@Composable
fun workOf(app: Hub, thread: String, project: ThreadProject?, working: Boolean): Work? {
    val remote by app.remote.collectAsStateWithLifecycle()
    var work by remember(thread, project?.id) { mutableStateOf<Work?>(null) }
    val reach = reachNow()
    // Its work may be saved and sent after the answer, by the computer itself.
    val tip = homeNow().projects.firstOrNull { it.id == project?.id }?.tip
    LaunchedEffect(remote, thread, project?.id, working, workLooks, reach, tip) {
        val source = remote ?: return@LaunchedEffect
        if (project?.code != true || working || reach != Reach.HERE) return@LaunchedEffect
        try {
            work = source.work(project.id, thread)
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            // It is an extra: the chat is complete without it.
        }
    }
    return work.takeIf { !working }
}

/** How it stands, as GitHub draws it. One that cannot be merged says so first. */
fun pullSign(pull: Pull): ImageVector = when {
    pull.conflicts -> Icons.Conflict
    pull.state == Pull.MERGED -> Icons.Merge
    pull.state == Pull.CLOSED -> Icons.PullClosed
    pull.state == Pull.DRAFT -> Icons.PullDraft
    else -> Icons.PullRequest
}

fun pullColor(pull: Pull, colors: Colors): Color = if (pull.conflicts) colors.amber else pullColor(pull.state, colors)

private fun pullColor(state: String, colors: Colors): Color = when (state) {
    Pull.MERGED -> colors.purple
    Pull.CLOSED -> colors.warn
    Pull.DRAFT -> colors.soft
    else -> colors.green
}

private fun pullWord(state: String) = when (state) {
    Pull.MERGED -> "Merged"
    Pull.CLOSED -> "Closed"
    Pull.DRAFT -> "Draft"
    else -> "Open"
}

/** Under the last answer: the pull request, the way to open one, or simply what changed. */
@Composable
fun WorkChip(app: Hub, thread: String, project: ThreadProject, work: Work) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val may = remote?.mayAll == true
    val pull = work.pull
    val new = work.ready != null && may
    // Without a link there is nothing left to do with it.
    if (reachNow() == Reach.UNLINKED) return
    if (pull == null && !new && work.files == 0) return
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        if (pull != null) {
            val color = pullColor(pull, look)
            WorkBox({ app.stage.open { PullSheet(app, it, thread, project, pull) } }, pull.added, pull.removed) {
                if (pull.failed) {
                    Sign(Icons.Failed, Modifier.semantics { contentDescription = "Checks failed" }, look.warn, 18.dp)
                    Spacer(Modifier.width(7.dp))
                }
                Sign(pullSign(pull), color = color, size = 18.dp)
                Words("#${pull.number}", Modifier.padding(start = 8.dp), Type.button, look.soft)
                if (pull.state != Pull.OPEN) Words(pullWord(pull.state), Modifier.padding(start = 7.dp), Type.button, color)
            }
        }
        if (new) WorkBox({ app.stage.open { NewPullSheet(app, it, thread, project, work) } }, work.added, work.removed) { Words("Create PR", style = Type.button) }
        else if (pull == null) WorkBox({ app.stage.open { DiffSheet(app, it, project.id, branch = work.base != null) } }, work.added, work.removed) { Words(if (work.files == 1) "1 file changed" else "${work.files} files changed", style = Type.button) }
    }
}

@Composable
private fun WorkBox(onClick: () -> Unit, added: Int?, removed: Int?, content: @Composable () -> Unit) = Row(
    Modifier.height(42.dp).boxed(look.card, look.pressed, SmallBox).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    content()
    if ((added ?: 0) + (removed ?: 0) > 0) {
        Box(Modifier.padding(start = 12.dp, end = 4.dp).width(1.dp).height(20.dp).background(look.pressed))
        Counts(added, removed)
    }
}

/** From which branch into which. */
@Composable
private fun FromTo(from: String, to: String, repository: String?) = Column(Modifier.fillMaxWidth().boxed(look.card, look.line).padding(horizontal = 16.dp, vertical = 12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Words(from, Modifier.weight(1f, fill = false), Type.label, look.blue, 1)
        Sign(Icons.ArrowRight, Modifier.padding(horizontal = 8.dp), look.soft, 16.dp)
        Words(to, style = Type.label, lines = 1)
    }
    if (repository != null) Words(repository, Modifier.padding(top = 3.dp), Type.note, look.soft)
}

@Composable
private fun NewPullSheet(app: Hub, layer: Layer, thread: String, project: ThreadProject, work: Work) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val ready = work.ready ?: return
    val title = remember { TextFieldState(ready.title) }
    val text = remember { TextFieldState(ready.text) }
    var draft by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Sheet(layer, "New pull request") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            FromTo(work.branch.orEmpty(), work.base.orEmpty(), work.repository)
            Field(title, "What it is called", Modifier.fillMaxWidth(), single = false, maxLines = 3, fill = look.card)
            Field(text, "What it does and why (you can leave this out)", Modifier.fillMaxWidth(), Type.small, single = false, minLines = 3, maxLines = 10, fill = look.card)
            Group {
                SwitchLine("Draft", draft, { draft = it }, "It says that the work is not finished yet")
                Line("See the changes", icon = Icons.Commit, onClick = { app.stage.open { DiffSheet(app, it, project.id, branch = true) } })
            }
            if (work.changed > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                Words(if (work.changed == 1) "1 file is not saved yet and stays on ${app.worker()}." else "${work.changed} files are not saved yet and stay on ${app.worker()}.", Modifier.weight(1f).padding(start = 4.dp), Type.note, look.soft)
                Tap("Save") { layer.close(); app.stage.open { ChangesSheet(app, it, project.id, project.name) } }
            }
            problem?.let { Words(it, Modifier.padding(horizontal = 4.dp), Type.small, look.warn) }
            WideButton(if (busy) "Creating" else if (ready.sends) "Send and create" else "Create", {
                busy = true
                problem = null
                app.launchSafely({
                    val made = remote?.openPull(project.id, thread, work, title.text.toString().trim(), text.text.toString().trim(), draft)
                    lookAtWorkAgain()
                    layer.close()
                    if (made != null) app.stage.say("Pull request #${made.number} is open")
                }, { problem = it }) { busy = false }
            }, Modifier.fillMaxWidth(), Look3.MAIN, !busy && title.text.isNotBlank())
            if (ready.sends) Words("Your saved steps on ${work.branch} go to GitHub first.", Modifier.padding(horizontal = 4.dp), Type.note, look.soft)
        }
        SheetEnd()
    }
}

@Composable
private fun PullSheet(app: Hub, layer: Layer, thread: String, project: ThreadProject, first: Pull) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pull by remember { mutableStateOf(first) }
    Sheet(layer, "Pull request #${pull.number}") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Words(pull.title, style = Type.head)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sign(pullSign(pull), color = pullColor(pull, look), size = 18.dp)
                    Words(pullWord(pull.state), Modifier.padding(start = 7.dp), Type.label, pullColor(pull.state, look))
                    Spacer(Modifier.width(6.dp))
                    Counts(pull.added, pull.removed)
                }
                PullHealth(pull)
            }
            val fix = pullFix(pull)
            if (fix != null && remote?.mayWrite == true) WideButton("Let the model fix it", {
                app.draft(thread) { it.copy(text = if (it.text.isBlank()) fix else "${it.text}\n\n$fix") }
                layer.close()
            }, Modifier.fillMaxWidth(), Look3.PLAIN)
            FromTo(pull.head.orEmpty(), pull.base.orEmpty(), pull.repository)
            Group {
                if (pull.state != Pull.MERGED) Line("See the changes", icon = Icons.Commit, onClick = { app.stage.open { DiffSheet(app, it, project.id, branch = true) } })
                Line("Open on GitHub", detail = "Checks and comments are there", icon = Icons.Globe, onClick = { openLink(context, pull.url) })
                Line("Share the link", icon = Icons.Share, value = "", onClick = { shareText(context, pull.url) })
            }
            if (pull.state == Pull.OPEN && pull.sha != null && !pull.conflicts && remote?.mayAll == true) WideButton("Merge", { app.stage.open { MergeQuestion(app, it, project, pull) { done -> pull = done } } }, Modifier.fillMaxWidth(), Look3.MAIN, icon = Icons.Merge)
        }
        SheetEnd()
    }
}

/** Its automatic checks and conflicts in words; nothing when there is nothing to say. */
@Composable
private fun PullHealth(pull: Pull) {
    val lines = listOfNotNull(
        if (pull.conflicts) Triple(Icons.Conflict, look.amber, "Conflicts with ${pull.base ?: "main"}") else null,
        when (pull.checks) {
            "failed" -> Triple(Icons.Failed, look.warn, "Checks failed")
            "running" -> Triple(Icons.Loading, look.soft, "Checks are running")
            "passed" -> Triple(Icons.Tick, look.green, "Checks passed")
            else -> null
        },
    )
    for ((sign, color, words) in lines) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Sign(sign, color = color, size = 18.dp)
        Words(words, Modifier.padding(start = 7.dp), Type.label, color)
    }
}

/** What the model is asked to do about it; it is read in the message box before it is sent. */
fun pullFix(pull: Pull): String? {
    val name = "pull request #${pull.number} in ${pull.repository}"
    return when {
        !pull.live -> null
        pull.conflicts -> "Fix the merge conflicts of $name. Bring ${pull.base ?: "the main branch"} into this branch, keep what both sides meant, run the tests, then commit and push."
        pull.failed -> "The checks of $name failed. Look at why, fix the cause, run the same checks here, then commit and push."
        else -> null
    }
}

@Composable
private fun MergeQuestion(app: Hub, layer: Layer, project: ThreadProject, pull: Pull, onDone: (Pull) -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    var how by remember { mutableStateOf("merge") }
    Question(
        layer, "Merge #${pull.number} into ${pull.base}?", "It goes into ${pull.repository} on GitHub, for everyone who uses it.", "Merge", {
            app.launchSafely({
                remote?.mergePull(project.id, pull, how)?.let(onDone)
                lookAtWorkAgain()
                app.stage.say("Merged")
            }, { app.stage.say(it) }) {}
        },
    ) {
        Column(Modifier.padding(top = 14.dp).heightIn(min = 44.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                WideButton("Every step", { how = "merge" }, Modifier.weight(1f), if (how == "merge") Look3.BLUE else Look3.PLAIN, height = 44.dp)
                WideButton("As one step", { how = "squash" }, Modifier.weight(1f), if (how == "squash") Look3.BLUE else Look3.PLAIN, height = 44.dp)
            }
        }
    }
}
