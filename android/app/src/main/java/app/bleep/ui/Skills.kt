// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bleep.Hub
import app.bleep.data.Skill
import app.bleep.data.SkillText
import app.bleep.data.skill
import app.bleep.data.skills
import app.bleep.data.switchSkill
import app.bleep.text.Markdown

/** The words of the box with a skill called in them. It goes first, where it reads as "do this with it". */
fun withSkill(text: String, name: String): String {
    if (Regex("(^|\\s)@${Regex.escape(name)}(?![a-z0-9-])").containsMatchIn(text)) return text
    return if (text.isBlank()) "@$name " else "@$name ${text.trimStart()}"
}

/** What the model has learned to do on this computer. A tap puts it into the message; the sign at the right tells what it does. */
@Composable
fun SkillsSheet(app: Hub, layer: Layer, project: String?, onPick: (String) -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val words = remember { TextFieldState() }
    var tries by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    val all by produceState<List<Skill>?>(null, remote, tries) {
        problem = null
        try {
            value = remote?.skills(project)
        } catch (no: java.io.IOException) {
            problem = no.message ?: "${app.worker(true)} can't be reached."
        }
    }
    val may = remote?.mayAll == true
    fun pick(skill: Skill) {
        if (skill.on) {
            layer.close()
            return onPick(skill.name)
        }
        if (!may || skill.source == "project") return app.stage.say("${skill.name} is off on ${app.worker()}")
        app.act {
            remote?.switchSkill(skill.name, true)
            layer.close()
            onPick(skill.name)
            app.stage.say("${skill.name} is on now, for every chat")
        }
    }
    Sheet(layer, "Skills", full = true) {
        SearchField(words, "Search skills", Modifier.padding(horizontal = 16.dp))
        val listed = all
        val asked = words.text.toString().trim().lowercase()
        when {
            problem != null -> Empty(Icons.Alert, "Not loaded", problem.orEmpty(), Modifier.padding(top = 60.dp)) { WideButton("Try again", { tries++ }) }
            listed == null -> {}
            listed.isEmpty() -> Empty(Icons.Book, "No skills yet", "A skill is a set of instructions the model follows when you call it. " + (if (app.remote.value?.way != null) "A project brings its own in the folder .agents/skills." else "Add one on your computer, under Settings and Skills."), Modifier.padding(top = 60.dp))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
                val shown = listed.filter { asked in it.name || asked in it.about.lowercase() }
                val (on, off) = shown.partition { it.on }
                items(on, { it.name }) { SkillRow(it, { pick(it) }) { app.stage.open { small -> SkillSheet(app, small, it, project) { tries++ } } } }
                if (off.isNotEmpty()) item { Words("Off", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp), Type.section, look.soft) }
                items(off, { it.name }) { SkillRow(it, { pick(it) }) { app.stage.open { small -> SkillSheet(app, small, it, project) { tries++ } } } }
                if (shown.isEmpty()) item { Words("Nothing is called that.", Modifier.padding(20.dp), Type.small, look.soft) }
                item { SheetEnd() }
            }
        }
    }
}

@Composable
private fun SkillRow(skill: Skill, onPick: () -> Unit, onAbout: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Use it", onClick = onPick).heightIn(min = 68.dp).padding(start = 20.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Words("@${skill.name}", style = Type.row, color = if (skill.on) look.ink else look.soft, lines = 1)
        Words(skill.about, Modifier.padding(top = 1.dp), Type.small, look.soft, lines = 2)
    }
    IconButton(Icons.Info, "What ${skill.name} does", onAbout, Modifier.padding(start = 8.dp), look.soft)
}

@Composable
private fun SkillSheet(app: Hub, layer: Layer, skill: Skill, project: String?, onChanged: () -> Unit) {
    val remote by app.remote.collectAsStateWithLifecycle()
    var on by remember { mutableStateOf(skill.on) }
    var problem by remember { mutableStateOf<String?>(null) }
    val text by produceState<SkillText?>(null, remote) {
        try {
            value = remote?.skill(skill.name, project)
        } catch (no: java.io.IOException) {
            problem = no.message ?: "${app.worker(true)} can't be reached."
        }
    }
    Sheet(layer, "@${skill.name}", full = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) {
            Words(skill.about, Modifier.padding(horizontal = 4.dp), Type.small, look.soft)
            // A project's own skills are switched in the project, on the computer.
            if (remote?.mayAll == true && skill.source != "project") Group {
                SwitchLine("The model may use it", on, { next ->
                    on = next
                    app.act {
                        try {
                            remote?.switchSkill(skill.name, next)
                            onChanged()
                        } catch (no: java.io.IOException) {
                            on = !next
                            throw no
                        }
                    }
                }, "In every chat on ${app.worker()}", Icons.Book)
            }
            problem?.let { Words(it, Modifier.padding(horizontal = 4.dp), Type.small, look.warn) }
            val blocks = remember(text) { text?.text?.let(Markdown::read) ?: emptyList() }
            Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp)) { blocks.forEach { BlockView(it, Modifier.fillMaxWidth(), style = Type.small) } }
            SheetEnd()
        }
    }
}
