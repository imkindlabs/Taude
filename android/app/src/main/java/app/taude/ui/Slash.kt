// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Skill
import app.taude.data.Tabs
import app.taude.data.Talk
import app.taude.data.skills
import app.taude.data.websites
import app.taude.nav.Place
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Something to do right away, called by its [name] after a slash. */
class Command(val name: String, val about: String, val act: () -> Unit)

/** The word being typed that asks for the list: [sign] is `/` or `@`, and [word] what follows it so far. */
data class Asking(val sign: Char, val word: String, val start: Int, val end: Int) {
    companion object {
        /** A command stands at the very beginning; a skill may be called anywhere. */
        fun of(text: CharSequence, cursor: Int): Asking? {
            if (cursor !in 1..text.length) return null
            val start = text.subSequence(0, cursor).indexOfLast { it.isWhitespace() } + 1
            val sign = text.getOrNull(start) ?: return null
            if (cursor == start || (sign != '@' && (sign != '/' || start != 0))) return null
            val end = (cursor..text.length).first { it == text.length || text[it].isWhitespace() }
            val word = text.substring(start + 1, cursor).lowercase()
            // A path or an address is not a call.
            return if (word.all { it.isLetterOrDigit() || it == '-' }) Asking(sign, word, start, end) else null
        }
    }
}

/** What begins with the word comes before what only holds it. */
fun <T> List<T>.askedFor(word: String, name: (T) -> String): List<T> =
    filter { name(it).startsWith(word) } + filter { !name(it).startsWith(word) && word.length > 1 && word in name(it) }

/** What can be done from here with a slash. Only what works right now is in it. */
@Composable
fun commandsFor(app: Hub, place: Place, talk: Talk, box: Anchor, project: String?): List<Command> {
    val context = LocalContext.current
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = sourceNow(place)
    // A model on this phone or behind a key only talks: it has no tools, no files and no skills.
    val tools = source !== app.here
    val settings by app.settings.collectAsStateWithLifecycle()
    val open = place.kind == Place.CHAT
    val head = talk.head
    val may = source?.mayWrite == true
    val planning = (if (open) head?.mode else settings.mode) == "plan"
    val searching = if (open) head?.search == true else settings.search
    val full = fullnessOf(app, place, talk)
    val here = head?.project?.takeIf { open }
    fun change(name: String, value: Any) {
        if (open) app.act { app.sourceOf(place.id)?.change(place.id, buildJsonObject { if (value is Boolean) put(name, value) else put(name, value.toString()) }) }
        else app.set { if (value is Boolean) it.copy(search = value) else it.copy(mode = value.toString()) }
    }
    return buildList {
        fun has(name: String, about: String, act: () -> Unit) = add(Command(name, about, act))
        val run = talk.run
        if (open && run != null && may) has("stop", "Stop the answer") { app.act { app.sourceOf(place.id)?.stop(place.id, run) } }
        if (open) has("new", if (place.tab == Tabs.CODE) "Start a new session" else "Start a new chat") { app.go(Place(place.tab)) }
        has("model", "Choose the model and how hard it thinks") { app.stage.open { ModelWindow(app, it, box, place) } }
        if (may && tools && place.tab == Tabs.CODE) {
            has("plan", if (planning) "Plan is on. Go back to working" else "Only look around and make a plan") {
                change("mode", if (planning) "auto" else "plan")
                app.stage.say(if (planning) "It works again" else "It only plans now")
            }
        }
        if (may) has("search", if (searching) "Stop searching the web" else "Search the web") {
            change("search", !searching)
            app.stage.say(if (searching) "Web search is off" else "Web search is on")
        }
        if (open) {
            talk.messages.lastOrNull { !it.mine && it.text.isNotBlank() && !it.running }?.let { last ->
                has("copy", "Copy the last answer") { copyText(context, last.text); app.stage.say("Copied") }
            }
            if (here != null) {
                if (here.code) has("diff", "See the changed files") { app.stage.open { ChangesSheet(app, it, here.id, here.name) } }
                has("files", "Look through the files of the project") { app.stage.open { ProjectFilesSheet(app, it, here.id, here.name) } }
                if (remote?.mayAll == true) has("site", "Open the website you are building") {
                    app.act {
                        val own = remote?.websites().orEmpty().filter { it.page && it.thread == place.id }
                        if (own.size == 1) openSite(app, LocalPage(own[0].port)) else app.stage.open { SitesSheet(app, it, place.id) }
                    }
                }
                has("tasks", "See what runs in the background") { app.stage.open { BehindSheet(app, it, place.id) } }
            }
            if (full != null) has("context", "See how full this chat is") { app.stage.open { ContextSheet(it, full.first, full.second, !tools) } }
            if (!place.private) {
                val title = head?.title ?: place.title
                if (may && head != null) has("rename", "Give it another name") { app.stage.open { RenameChat(app, it, place.id, title) } }
                if (talk.messages.isNotEmpty()) has("share", "Hand it on as text") { shareText(context, asText(title, talk.messages)) }
            }
        }
        if (may && tools) has("skills", "See all skills") {
            app.stage.open { SkillsSheet(app, it, project) { name -> app.draft(app.draftKey(place)) { draft -> draft.copy(text = withSkill(draft.text, name)) } } }
        }
    }
}

/** The list over the message box while a word with a slash or an @ is typed. It takes no room, so nothing jumps. */
@Composable
fun SlashList(app: Hub, text: TextFieldState, on: Boolean, commands: List<Command>, box: Anchor, project: String?, onRun: (Command) -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val asking = if (on) Asking.of(text.text, text.selection.end.takeIf { text.selection.collapsed } ?: -1) else null
    var known by remember(remote, project) { mutableStateOf<List<Skill>>(emptyList()) }
    LaunchedEffect(asking != null, remote, project) { if (asking != null) runCatching { remote?.skills(project) }.getOrNull()?.let { known = it } }
    val called = if (asking?.sign == '/') commands.askedFor(asking.word) { it.name } else emptyList()
    val skills = if (asking == null) emptyList() else known.filter { it.on }.askedFor(asking.word) { it.name }
    // What was there last stays while it fades.
    var last by remember { mutableStateOf<Pair<List<Command>, List<Skill>>>(emptyList<Command>() to emptyList()) }
    val some = called.isNotEmpty() || skills.isNotEmpty()
    if (some) last = called to skills
    val shown = if (some) called to skills else last
    val room = with(LocalDensity.current) { (box.bounds.top.toDp() - 108.dp).coerceIn(112.dp, 340.dp) }
    AnimatedVisibility(
        some,
        Modifier.layout { list, limits ->
            val placed = list.measure(limits.copy(minHeight = 0))
            layout(placed.width, 0) { placed.place(0, -placed.height - 8.dp.roundToPx()) }
        },
        enter = fadeIn(tween(110)) + slideInVertically(spring(0.9f, 700f)) { it / 12 }, exit = fadeOut(tween(90)),
    ) {
        val list = rememberLazyListState()
        LaunchedEffect(asking?.word) { list.scrollToItem(0) }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = room).boxed(look.raised, look.pressed, SlashBox).semantics { paneTitle = "Commands" },
            list, PaddingValues(vertical = 6.dp),
        ) {
            items(shown.first, { "/" + it.name }) { one -> SlashRow("/${one.name}", one.about) { onRun(one) } }
            items(shown.second, { "@" + it.name }) { one ->
                SlashRow("@${one.name}", one.about) {
                    val at = Asking.of(text.text, text.selection.end) ?: return@SlashRow
                    text.edit {
                        replace(at.start, at.end, "@${one.name} ")
                        placeCursorBeforeCharAt(at.start + one.name.length + 2)
                    }
                }
            }
        }
    }
}

private val SlashBox = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)

@Composable
private fun SlashRow(name: String, about: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(SmallBox).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
) {
    Words(name, style = Type.row, color = look.blue, lines = 1)
    if (about.isNotBlank()) Words(about, Modifier.padding(top = 1.dp), Type.note, look.soft, 1)
}

/** Whether the box holds nothing but a command: then sending runs it, and the model never sees it. */
fun List<Command>.calledBy(text: CharSequence): Command? = text.toString().trim().takeIf { it.startsWith("/") }?.let { said -> firstOrNull { said.drop(1).equals(it.name, true) } }

/** Clears the box and does it. */
fun TextFieldState.run(command: Command) {
    clearText()
    command.act()
}
