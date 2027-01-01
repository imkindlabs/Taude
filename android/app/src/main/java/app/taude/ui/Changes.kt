// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Change
import app.taude.data.Changes
import app.taude.data.Commit
import app.taude.data.GitState
import app.taude.data.Log
import app.taude.data.YOURS
import app.taude.data.body
import app.taude.data.branches
import app.taude.data.changes
import app.taude.data.commitDiff
import app.taude.data.commitFiles
import app.taude.data.commitWords
import app.taude.data.diff
import app.taude.data.fileText
import app.taude.data.git
import app.taude.data.gitDo
import app.taude.data.gitName
import app.taude.data.log
import app.taude.line.Line
import app.taude.data.sendsWork
import app.taude.line.Refused
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

fun openChanges(app: Hub, place: app.taude.nav.Place) {
    val project = app.remote.value?.talk(place.id)?.value?.head?.project ?: return
    if (project.code) app.stage.open { ChangesSheet(app, it, project.id, project.name) }
}

fun refusal(no: Refused, at: String = YOURS): String = when (no.code) {
    "replying" -> "Wait until the model finishes in this project."
    "busy" -> "Another process is using this folder. Try again in a moment."
    "changed" -> "The files have changed in the meantime. Review them first."
    "github" -> no.message ?: "GitHub rejected the request."
    "identity" -> "Git requires a name and a valid email address."
    "auth" -> "GitHub rejected the sign-in on $at."
    "rejected", "behind" -> "GitHub has newer changes. Pull them first."
    "conflicts" -> "The local and GitHub versions conflict. Ask the model to resolve the conflict in this project, or resolve it on $at."
    "no_model", "not_loaded" -> "No model is loaded on $at."
    else -> no.message ?: "Something went wrong."
}

private sealed interface Look2 {
    data object All : Look2
    data class File(val change: Change, val sha: String?) : Look2
    data class One(val commit: Commit) : Look2
    data object Branches : Look2
}

/** What changed in a project: not saved yet, and every saved step before. */
@Composable
fun ChangesSheet(app: Hub, layer: Layer, project: String, name: String) {
    val remote by app.remote.collectAsStateWithLifecycle()
    var tries by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf<GitState?>(null) }
    var now by remember { mutableStateOf<Changes?>(null) }
    var log by remember { mutableStateOf<Log?>(null) }
    var past by remember { mutableStateOf(false) }
    val trail = remember { mutableListOf<Look2>() }
    var at by remember { mutableStateOf<Look2>(Look2.All) }
    // The files whose tick somebody changed. Until then a secret stays here and the rest is saved.
    val turned = remember { mutableStateSetOf<String>() }
    fun taken(change: Change) = (state?.aside(change.path) == null) != (change.path in turned)
    fun open(next: Look2) { trail += at; at = next }
    fun back(): Boolean { at = trail.removeLastOrNull() ?: return false; return true }
    layer.onBack = { back() }
    LaunchedEffect(remote, tries) {
        val source = remote ?: return@LaunchedEffect
        try {
            now = source.changes(project)
            state = source.git(project)
            log = if (now?.repo == true) source.log(project) else null
            problem = null
        } catch (gone: CancellationException) {
            throw gone
        } catch (no: java.io.IOException) {
            problem = if (no is Refused) refusal(no, app.worker()) else "${app.worker(true)} can't be reached."
        }
    }
    val goBack: (() -> Unit)? = if (at == Look2.All) null else ({ back() })
    when (val shown = at) {
        is Look2.File -> Sheet(layer, shown.change.path.substringAfterLast('/'), full = true, onBack = goBack) { FileView(app, project, shown.change, shown.sha) }
        is Look2.One -> Sheet(layer, shown.commit.subject, full = true, onBack = goBack) { CommitView(app, project, shown.commit) { open(Look2.File(it, shown.commit.sha)) } }
        Look2.Branches -> Sheet(layer, "Branches", full = true, onBack = goBack) { BranchList(app, project) { back(); tries++ } }
        Look2.All -> Sheet(layer, name, full = true, actions = {
            val branch = state?.branch ?: now?.branch
            if (branch != null) Chip(Icons.Branch, branch, if (state?.writable == true) ({ open(Look2.Branches) }) else null, Modifier.padding(end = 4.dp))
        }) {
            val changes = now
            if (changes?.repo == true) TwoWay("Uncommitted (${changes.changes.size})", "History", past, { past = it }, Modifier.padding(horizontal = 16.dp))
            if (changes != null && !past && changes.changes.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Words(if (changes.changes.size == 1) "1 file" else "${changes.changes.size} files", style = Type.small, color = look.soft)
                Counts(changes.changes.sumOf { it.added ?: 0 }, changes.changes.sumOf { it.removed ?: 0 })
                Spacer(Modifier.weight(1f))
                Tap("View all") { app.stage.open { DiffSheet(app, it, project, branch = false) } }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
                when {
                    problem != null -> item { Empty(Icons.Alert, "Not loaded", problem.orEmpty(), Modifier.padding(top = 60.dp)) { WideButton("Try again", { tries++ }) } }
                    changes == null -> item { Words("Loading", Modifier.padding(12.dp), Type.small, look.soft) }
                    !changes.repo -> item { Empty(Icons.Branch, "Not a Git repository", "Git isn't set up for this folder. You can turn it on in Taude on your computer.", Modifier.padding(top = 60.dp)) }
                    past -> {
                        val commits = log?.commits ?: emptyList()
                        if (commits.isEmpty()) item { Words("No commits yet.", Modifier.padding(12.dp), Type.small, look.soft) }
                        items(commits, { it.sha }) { commit -> CommitRow(commit) { open(Look2.One(commit)) } }
                    }
                    changes.changes.isEmpty() -> item { Empty(Icons.Tick, "No uncommitted changes", "File changes appear here as they happen.", Modifier.padding(top = 60.dp)) }
                    else -> items(changes.changes, { it.path }) { change ->
                        ChangeRow(change, if (state?.writable == true && remote?.mayAll == true) taken(change) else null, state?.aside(change.path), { if (change.path in turned) turned -= change.path else turned += change.path }) { open(Look2.File(change, null)) }
                    }
                }
            }
            if (!past && state?.writable == true && remote?.mayAll == true && changes != null) SaveBox(app, project, state!!, changes.changes.filter(::taken)) { turned.clear(); tries++; lookAtWorkAgain() }
            SheetEnd()
        }
    }
}

fun signOf(change: Change): Pair<String, (Colors) -> Color> = when (change.status) {
    "added", "untracked" -> "New" to { it.green }
    "deleted" -> "Deleted" to { it.warn }
    "renamed" -> "Renamed" to { it.blue }
    "conflicted" -> "Conflict" to { it.warn }
    else -> "" to { it.soft }
}

@Composable
private fun ChangeRow(change: Change, taken: Boolean?, aside: String?, onTake: () -> Unit, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(SmallBox).clickable(onClick = onClick).heightIn(min = 52.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (taken != null) Box(Modifier.size(44.dp).clickable(role = Role.Checkbox, onClick = onTake).semantics { contentDescription = "Include ${change.path}"; toggleableState = androidx.compose.ui.state.ToggleableState(taken) }, Alignment.Center) {
        Box(Modifier.size(20.dp).boxed(if (taken) look.blueFill else look.raised, if (taken) look.blueFill else look.faint, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)), Alignment.Center) { if (taken) Sign(Icons.Tick, color = Color.White, size = 14.dp) }
    } else Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Words(change.path.substringAfterLast('/'), style = Type.label, lines = 1)
        val folder = change.path.substringBeforeLast('/', "")
        if (folder.isNotEmpty()) Words(folder, style = Type.tiny, color = look.soft, lines = 1)
        if (aside != null) Words(aside, style = Type.tiny, color = look.amber, lines = 1)
    }
    val (word, color) = signOf(change)
    if (word.isNotEmpty()) Words(word, Modifier.padding(start = 8.dp), Type.note, color(look))
    Counts(change.added, change.removed)
}

@Composable
fun Counts(added: Int?, removed: Int?) {
    if ((added ?: 0) > 0) Words("+$added", Modifier.padding(start = 8.dp), Type.small.copy(fontFeatureSettings = "tnum"), look.green)
    if ((removed ?: 0) > 0) Words("−$removed", Modifier.padding(start = 6.dp), Type.small.copy(fontFeatureSettings = "tnum"), look.warn)
}

@Composable
private fun CommitRow(commit: Commit, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clip(SmallBox).clickable(onClick = onClick).heightIn(min = 56.dp).padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Sign(Icons.Commit, color = if (commit.local) look.blue else look.soft, size = 18.dp)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Words(commit.subject, style = Type.label, lines = 2)
        Words(listOfNotNull(commit.author, if (commit.local) "not pushed" else null).joinToString(" · "), style = Type.note, color = look.soft, lines = 1)
    }
    Words("(${ago(commit.date * 1000)})", style = Type.tiny, color = look.soft)
}

/** Saves what is chosen as one step, and sends saved steps to GitHub. */
@Composable
private fun SaveBox(app: Hub, project: String, state: GitState, chosen: List<Change>, onDone: () -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val words = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    fun run(work: suspend () -> Unit) {
        busy = true
        app.launchSafely({ work(); onDone() }, { app.stage.say(it) }) { busy = false }
    }
    val paths = JsonArray(chosen.map { JsonPrimitive(it.path) })
    val sending = state.remote != null && state.remoteUrl != null && state.branch != null && state.head != null && state.ahead > 0
    val getting = state.remote != null && state.incoming > 0
    val note = when {
        state.replying.isNotEmpty() -> "The model is working in this project. You can commit when it finishes."
        chosen.isNotEmpty() || sending || getting -> null
        state.changed > 0 -> "Select what to commit."
        state.remote == null -> "Nothing to commit. This project isn't linked to GitHub."
        else -> "Nothing to commit or push."
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).boxed(look.card, look.line)) {
        if (note != null) Words(note, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Type.note, look.soft)
        if (chosen.isNotEmpty() || sending || getting) Column(Modifier.padding(start = 10.dp, end = 10.dp, top = if (note == null) 10.dp else 0.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            if (chosen.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Field(words, "Commit message", Modifier.weight(1f), Type.small, single = false, maxLines = 4)
                var thinking by remember { mutableStateOf(false) }
                IconButton(Icons.Spark, if (thinking) "Generating a message" else "Generate a message", {
                    thinking = true
                    app.launchSafely({ remote?.let { it.commitWords(project, chosen.map { one -> one.path }, app.modelForNew(it)) }?.takeIf { it.isNotBlank() }?.let(words::setTextAndPlaceCursorAtEnd) }, { app.stage.say(it) }) { thinking = false }
                }, Modifier.padding(start = 4.dp), color = if (thinking) look.blue else look.soft, enabled = !thinking)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                if (chosen.isNotEmpty()) WideButton(if (busy) "Committing" else if (chosen.size == 1) "Commit 1 file" else "Commit ${chosen.size} files", {
                    fun save() = run { remote?.gitDo(project, "commit", body { put("message", words.text.toString().trim()); put("paths", paths); state.head?.let { put("head", it) } }); words.setTextAndPlaceCursorAtEnd(""); app.stage.say("Committed") }
                    if (state.identity) save() else app.stage.open { NameSheet(app, it, project) { save() } }
                }, Modifier.weight(1f), Look3.MAIN, !busy && words.text.isNotBlank() && state.replying.isEmpty(), height = 44.dp)
                if (getting) WideButton("Pull ${state.incoming}", { run { remote?.gitDo(project, "pull", body { put("branch", state.branch) }); app.stage.say("Up to date") } }, Modifier.weight(1f), enabled = !busy && state.replying.isEmpty(), icon = Icons.ArrowDown, height = 44.dp)
                if (sending) WideButton(if (chosen.isEmpty()) "Push ${state.ahead} to GitHub" else "Push ${state.ahead}", {
                    app.stage.open {
                        Question(it, "Push to GitHub?", "${if (state.ahead == 1) "1 commit" else "${state.ahead} commits"} from ${state.branch} will be pushed to ${state.remoteUrl}.${if (state.mainBranch) " This is the main branch." else ""}", "Push", {
                            run { remote?.gitDo(project, "push", body { put("branch", state.branch); put("head", state.head); put("url", state.remoteUrl) }); app.stage.say("Pushed to GitHub") }
                        })
                    }
                }, Modifier.weight(1f), enabled = !busy, icon = Icons.ArrowUp, height = 44.dp)
            }
        }
        remote?.takeIf { state.remoteUrl.orEmpty().contains("github.com") }?.let { source ->
            val home by source.home.collectAsStateWithLifecycle()
            val sends = home.projects.firstOrNull { it.id == project }?.sends == true
            var turned by remember(sends) { mutableStateOf(sends) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
            SwitchLine("Push after every response", turned, { on ->
                turned = on
                app.launchSafely({ source.sendsWork(project, on) }, { app.stage.say(it); turned = sends }) {}
            }, if (turned) "Commits and pushes automatically, never to the main branch" else null)
        }
    }
}

/** Git puts a name on every saved step. It is asked once, at the moment it is needed, and then the saving goes on. */
@Composable
private fun NameSheet(app: Hub, layer: Layer, project: String, then: () -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val name = remember { TextFieldState() }
    val mail = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun ready() = name.text.isNotBlank() && MAIL.matches(mail.text.trim())
    fun keep() {
        if (!ready() || busy) return
        busy = true
        problem = null
        app.launchSafely({
            remote?.gitName(project, name.text.toString().trim(), mail.text.toString().trim())
            layer.close()
            then()
        }, { problem = it }) { busy = false }
    }
    Sheet(layer, "Commit author") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            Words("Every commit includes its author. Git on ${app.worker()} has no author set for this project.", Modifier.padding(horizontal = 4.dp), Type.small, look.soft)
            Field(name, "Name", Modifier.fillMaxWidth(), options = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next), fill = look.card)
            Field(mail, "E-mail", Modifier.fillMaxWidth(), options = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done), onDone = { keep() }, fill = look.card)
            Words("Visible to everyone with access to the project on GitHub. Applies to this project only.", Modifier.padding(horizontal = 4.dp), Type.note, look.soft)
            problem?.let { Words(it, Modifier.padding(horizontal = 4.dp), Type.small, look.warn) }
            WideButton(if (busy) "Saving" else "Save and commit", { keep() }, Modifier.fillMaxWidth(), Look3.MAIN, ready() && !busy)
        }
        SheetEnd()
    }
}

private val MAIL = Regex("""[^\s@<>]+@[^\s@<>]+""")

private fun run2(app: Hub, work: suspend () -> Unit) = app.launchSafely(work, { app.stage.say(it) }) {}

fun Hub.launchSafely(work: suspend () -> Unit, told: (String) -> Unit, end: () -> Unit) = scope.launch {
    try {
        work()
    } catch (gone: CancellationException) {
        throw gone
    } catch (no: Refused) {
        told(refusal(no, worker()))
    } catch (_: java.io.IOException) {
        told("${worker(true)} can't be reached.")
    } finally {
        end()
    }
}

@Composable
private fun ColumnScope.CommitView(app: Hub, project: String, commit: Commit, onFile: (Change) -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val found by produceState<Changes?>(null, commit.sha) { value = runCatching { remote?.commitFiles(project, commit.sha) }.getOrNull() }
    Words("${commit.author} · ${ago(commit.date * 1000)} · ${commit.sha.take(7)}", Modifier.padding(start = 20.dp, bottom = 8.dp), Type.note, look.soft)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
        items(found?.changes ?: emptyList()) { ChangeRow(it, null, null, {}) { onFile(it) } }
    }
    SheetEnd()
}

@Composable
private fun ColumnScope.BranchList(app: Hub, project: String, onDone: () -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val found by produceState<List<app.taude.data.Branch>?>(null) { value = runCatching { remote?.branches(project)?.branches }.getOrNull() }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
        items(found ?: emptyList(), { it.name }) { branch ->
            Row(Modifier.fillMaxWidth().clip(SmallBox).clickable(enabled = !branch.current && remote?.mayAll == true) {
                run2(app) { remote?.gitDo(project, "switch", body { put("name", branch.name) }); app.stage.say("Switched to ${branch.name}"); onDone() }
            }.heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Sign(Icons.Branch, color = if (branch.current) look.blue else look.soft, size = 18.dp)
                Words(branch.name, Modifier.weight(1f).padding(horizontal = 12.dp), Type.label, if (branch.current) look.blue else look.ink, 1)
                if (branch.current) Sign(Icons.Tick, color = look.blue, size = 18.dp) else Words("(${ago(branch.date * 1000)})", style = Type.tiny, color = look.soft)
            }
        }
    }
    SheetEnd()
}

/** One file's change. */
@Composable
private fun ColumnScope.FileView(app: Hub, project: String, change: Change, sha: String?) {
    val remote by app.remote.collectAsStateWithLifecycle()
    DiffList(
        app, remember(change) { listOf(change) }, rememberLazyListState(),
        { path -> if (sha == null) remote?.diff(project, path) else remote?.commitDiff(project, sha, path) },
        // Of an older step only the change itself is at hand.
        if (sha == null) ({ path -> remote?.fileText(project, path)?.text.orEmpty() }) else null,
    )
    SheetEnd()
}
