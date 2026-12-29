// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bleep.Hub
import app.bleep.cloud.Snag
import app.bleep.data.CodeAsked
import app.bleep.data.GitHubNow
import app.bleep.data.Remote
import app.bleep.data.Repository
import app.bleep.data.Tabs
import app.bleep.data.copyProject
import app.bleep.data.github
import app.bleep.data.githubCode
import app.bleep.data.repositories
import app.bleep.data.workerOf
import app.bleep.line.NotReached
import app.bleep.line.Refused
import app.bleep.nav.Place
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// The repositories somebody has on GitHub, and the way there. Who is signed in is the computer that works with them:
// this phone only asks, and brings a cloud machine its sign-in.

fun troubleWith(no: IOException, source: Remote): String = when {
    no is Refused && no.code == "not_allowed" -> "The Bleep on ${source.computer.value.name} is older and can't do this yet. Update it there first."
    no is Refused -> refusal(no, workerOf(source))
    no is Snag -> no.said.ifBlank { no.message ?: "That didn't work." }
    no is NotReached -> "${source.computer.value.name} can't be reached."
    else -> no.message ?: "That didn't work."
}

// --- Signing in ----------------------------------------------------------------------------------------

/** Connects the GitHub account of the person to the computer that works. [then] gets the name it goes by. */
@Composable
fun GitHubSheet(app: Hub, layer: Layer, source: Remote, now: GitHubNow, then: (String) -> Unit) {
    val cloud = source.way != null
    var asked by remember { mutableStateOf<CodeAsked?>(null) }
    var token by remember { mutableStateOf(!now.code) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val feel = touch
    fun done(login: String) {
        feel.catch()
        layer.close()
        app.stage.say("Connected as $login")
        then(login)
    }
    fun attempt(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        app.scope.launch {
            try {
                work()
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                feel.no()
                problem = troubleWith(no, source)
            } finally {
                busy = false
            }
        }
    }
    val back: (() -> Unit)? = if (asked != null) ({ asked = null }) else if (token && now.code) ({ token = false }) else null
    layer.onBack = { if (back != null) { back(); true } else false }
    Sheet(layer, "GitHub", onBack = back) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val code = asked
                when {
                    code != null -> CodePage(source, code, { asked = null; problem = it }, ::done)
                    !cloud && !now.code -> Head("Connect it on your computer", "In Bleep there, open + in the message box and choose GitHub. Your repositories are here after that.")
                    token -> TokenPage(now, busy, problem) { typed -> attempt { done(app.handGitHub(source, typed) ?: "you") } }
                    else -> {
                        Head("Connect GitHub", "GitHub asks you in the browser whether Bleep may work with your repositories. The sign-in stays on ${source.computer.value.name}.")
                        Trouble(problem)
                        WideButton(if (busy) "One moment" else "Connect", { attempt { asked = source.githubCode() } }, Modifier.padding(top = 20.dp).fillMaxWidth(), Look3.MAIN, !busy)
                        if (cloud) WideButton("Use a token instead", { problem = null; token = true }, Modifier.padding(top = 8.dp).fillMaxWidth(), enabled = !busy)
                    }
                }
            }
        }
        SheetEnd()
    }
}

@Composable
private fun Head(title: String, note: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Mascot("plug", 72.dp, Modifier.padding(top = 12.dp))
    Words(title, Modifier.padding(top = 18.dp).semantics { heading() }, Type.head, align = TextAlign.Center)
    Words(note, Modifier.padding(top = 8.dp).widthIn(max = 350.dp), Type.small, look.soft, align = TextAlign.Center)
}

@Composable
private fun Trouble(words: String?) {
    if (words != null) Words(words, Modifier.padding(top = 12.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Type.small, look.warn)
}

@Composable
private fun CodePage(source: Remote, code: CodeAsked, onEnd: (String) -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var went by remember { mutableStateOf(false) }
    LaunchedEffect(code.id) {
        // Coming back from the browser asks at once, so nobody sits before a page that knows less than they do.
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val now = try {
                    source.githubCode(code.id)
                } catch (gone: CancellationException) {
                    throw gone
                } catch (no: Refused) {
                    onEnd(refusal(no, workerOf(source)))
                    return@repeatOnLifecycle
                } catch (_: IOException) {
                    null // The code is good for a quarter of an hour, a gap in the connection is not.
                }
                if (now?.pending == false) {
                    onDone(now.login ?: "you")
                    return@repeatOnLifecycle
                }
                delay((now?.wait ?: code.wait).coerceIn(2, 30) * 1000L)
            }
        }
    }
    Head("Your code for GitHub", "Paste it on the page that opens, then allow Bleep there.")
    Words(
        code.code, Modifier.padding(top = 18.dp).boxed(look.card, look.line).clickable(role = Role.Button) { copyText(context, code.code) }
            .padding(horizontal = 22.dp, vertical = 14.dp).semantics { contentDescription = "Code ${code.code.toList().joinToString(" ")}. Tap to copy" },
        Type.head.copy(fontFamily = Mono, fontSize = 26.sp, letterSpacing = 2.sp),
    )
    WideButton(if (went) "Open GitHub again" else "Copy it and open GitHub", {
        copyText(context, code.code)
        went = true
        openLink(context, code.url)
    }, Modifier.padding(top = 20.dp).fillMaxWidth(), Look3.MAIN)
    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Working(name = "")
        Words("Waiting for your yes on GitHub", Modifier.padding(start = 10.dp), Type.note, look.soft)
    }
}

@Composable
private fun TokenPage(now: GitHubNow, busy: Boolean, problem: String?, onToken: (String) -> Unit) {
    val context = LocalContext.current
    val typed = remember { TextFieldState() }
    val ready = typed.text.isNotBlank() && !busy
    Head("Connect GitHub with a token", "GitHub makes it on its own page. What Bleep needs is filled in there already: choose which repositories it may use, and copy the token.")
    WideButton("Make one on GitHub", { openLink(context, now.tokenUrl) }, Modifier.padding(top = 20.dp).fillMaxWidth(), if (typed.text.isBlank()) Look3.MAIN else Look3.PLAIN)
    Field(typed, "Paste the token here", Modifier.padding(top = 12.dp).fillMaxWidth(), icon = Icons.Key, secret = true, options = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go), onDone = { if (ready) onToken(typed.text.toString().trim()) })
    Trouble(problem)
    WideButton(if (busy) "Connecting" else "Connect", { onToken(typed.text.toString().trim()) }, Modifier.padding(top = 12.dp).fillMaxWidth(), if (typed.text.isBlank()) Look3.PLAIN else Look3.MAIN, ready)
}

/** Whether the computer is signed in to GitHub, as one row: it leads to the repositories, or to signing in. */
@Composable
fun GitHubLine(app: Hub, source: Remote, enabled: Boolean) {
    var tries by remember { mutableIntStateOf(0) }
    var now by remember(source) { mutableStateOf<GitHubNow?>(null) }
    // Somebody may have signed out on the page behind it.
    LaunchedEffect(source, tries, enabled, app.stage.layers.isEmpty()) {
        if (enabled) try {
            now = source.github()
        } catch (gone: CancellationException) {
            throw gone
        } catch (_: IOException) {
            // The row waits. Whoever is not reached shows that at the top of the page.
        }
    }
    val found = now
    val login = found?.login
    Line(
        if (login == null) "Connect GitHub" else "GitHub", detail = if (login == null) "To copy your repositories there and send the work back" else "Connected as $login", icon = Icons.GitHub,
        enabled = enabled && found != null, onClick = {
            if (found == null) Unit
            else if (login == null) app.stage.open { GitHubSheet(app, it, source, found) { tries++ } }
            else app.stage.open { RepositorySheet(app, it, source) }
        },
    )
}

// --- Choosing one --------------------------------------------------------------------------------------

/** The person's repositories, those worked on last on top. One of them becomes a project. */
@Composable
fun RepositorySheet(app: Hub, layer: Layer, source: Remote) {
    var tries by remember { mutableIntStateOf(0) }
    var github by remember { mutableStateOf<GitHubNow?>(null) }
    var all by remember { mutableStateOf<List<Repository>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val words = remember { TextFieldState() }
    val typed = words.text.toString().trim()
    LaunchedEffect(tries, typed) {
        // The list has the newest sixty. Whatever is older is found by its name, on the other side.
        if (typed.isNotEmpty()) delay(250)
        try {
            val now = github?.takeIf { it.login != null } ?: source.github().also { github = it }
            if (now.login != null) all = source.repositories(typed)
            problem = null
        } catch (gone: CancellationException) {
            throw gone
        } catch (no: IOException) {
            problem = troubleWith(no, source)
        }
    }
    val at = rememberAnchor()
    Sheet(layer, "From GitHub", full = true, actions = {
        val login = github?.login
        if (login != null) Chip(null, login, if (source.way == null) null else ({
            app.stage.open { small ->
                Window(small, at.bounds, 240.dp, "GitHub") {
                    WindowRow("Sign out of GitHub", {
                        small.close()
                        app.stage.open {
                            Question(it, "Sign ${source.computer.value.name} out of GitHub?", "The projects there stay. New work can't be sent until you connect it again.", "Sign out", { app.act { app.handGitHub(source, ""); layer.close() } }, warn = true)
                        }
                    }, warn = true)
                }
            }
        }), Modifier.anchor(at).padding(end = 4.dp))
    }) {
        val now = github
        val found = all
        when {
            problem != null -> Middle { Empty(Icons.Alert, "Not loaded", problem.orEmpty()) { WideButton("Try again", { tries++ }, Modifier.padding(top = 16.dp)) } }
            now == null || now.login != null && found == null -> Middle { Working() }
            now.login == null -> Middle {
                Head("Your repositories, on ${source.computer.value.name}", "Connect GitHub once. Then pick a repository here, and the work on it goes back there.")
                WideButton("Connect GitHub", { app.stage.open { GitHubSheet(app, it, source, now) { tries++ } } }, Modifier.padding(top = 22.dp), Look3.MAIN)
            }
            else -> {
                SearchField(words, "Search your repositories", Modifier.padding(horizontal = 16.dp))
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp)) {
                    items(found.orEmpty(), { it.name }) { one -> RepositoryRow(one) { app.stage.open { CopySheet(app, it, source, one) } } }
                    if (found.orEmpty().isEmpty()) item {
                        Words(if (typed.isEmpty()) "This sign-in sees no repositories. If you connected with a token, it may only see those you chose for it." else "None of your repositories goes by that name.", Modifier.padding(16.dp), Type.small, look.soft)
                    }
                }
            }
        }
        SheetEnd()
    }
}

@Composable
private fun ColumnScope.Middle(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), Arrangement.Center, Alignment.CenterHorizontally, content)

@Composable
private fun RepositoryRow(one: Repository, onClick: () -> Unit) = WindowRow(
    one.name.substringAfter('/'), onClick, if (one.private) Icons.Lock else Icons.Globe, detailLines = 2,
    detail = listOfNotNull(one.name.substringBefore('/'), one.description.ifBlank { null }).joinToString(" · "),
    end = { one.at?.let { Words("(${ago(it)})", Modifier.padding(start = 10.dp), Type.tiny, look.soft) } },
)

/** The last question before a copy is made: whether the work goes back by itself. */
@Composable
private fun CopySheet(app: Hub, layer: Layer, source: Remote, one: Repository) {
    val name = source.computer.value.name
    val short = one.name.substringAfter('/')
    val frame = LocalFrame.current
    // A rented machine can be gone tomorrow, a computer at home hardly.
    var sends by remember { mutableStateOf(source.way != null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun copy() {
        busy = true
        problem = null
        app.scope.launch {
            try {
                val made = source.copyProject(one.name, sends)
                withTimeoutOrNull(6_000) { source.home.first { home -> home.projects.any { it.id == made.id } } }
                app.set { it.copy(project = made.id) }
                app.stage.closeAll()
                app.go(Place(Tabs.CODE))
                app.stage.say("${made.name.ifBlank { short }} is on $name")
                // What it should work on there comes next.
                frame.write++
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                problem = if (no is NotReached) "The connection broke, but the copying goes on there. The project is in your list when it is done." else troubleWith(no, source)
            } finally {
                busy = false
            }
        }
    }
    Sheet(layer, short) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) {
            Words("A full copy goes into a new folder on $name.", Modifier.padding(horizontal = 4.dp), Type.small, look.soft)
            Group(note = "It goes to a branch named after the chat. ${one.branch} is never changed by itself.") {
                SwitchLine("Send the work to GitHub", sends, { sends = it }, "After every answer, so nothing is only on $name", Icons.ArrowUp, !busy)
            }
            problem?.let { Words(it, Modifier.padding(horizontal = 4.dp), Type.small, look.warn) }
            WideButton(if (busy) "Copying. A big one takes minutes." else "Copy it", { copy() }, Modifier.fillMaxWidth(), Look3.MAIN, !busy)
        }
        SheetEnd()
    }
}
