// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.bleep.Hub
import app.bleep.data.Part
import app.bleep.nav.Place
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** One question of the model. An option may say what picking it means. */
data class Asked(val question: String, val options: List<Option>, val multiple: Boolean) {
    data class Option(val label: String, val note: String?)

    companion object {
        /** Null while it is being written, and for one the computer did not show. */
        fun of(part: Part): Asked? {
            if (part.state != "done") return null
            val options = (part.args["options"] as? JsonArray)?.mapNotNull {
                when (it) {
                    is JsonPrimitive -> it.contentOrNull?.let { label -> Option(label, null) }
                    is JsonObject -> (it["label"] as? JsonPrimitive)?.contentOrNull?.let { label -> Option(label, (it["description"] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }) }
                    else -> null
                }
            }.orEmpty()
            return if (options.size > 1) Asked(part.arg("question").orEmpty(), options, (part.args["multiple"] as? JsonPrimitive)?.booleanOrNull == true) else null
        }
    }
}

/** What goes back to the model, in the same words as from the window on the computer. */
object Answers {
    const val SKIP = "Skip, you decide"
    private const val MARK = "→ "

    /** What was picked and what was written, side by side. */
    fun words(asked: Asked, picked: Collection<Int>, own: String): String =
        (picked.sorted().mapNotNull { asked.options.getOrNull(it)?.label } + tidy(own)).filter { it.isNotEmpty() }.joinToString(", ")

    /** One answer stands alone, several each under their question. */
    fun together(questions: List<Asked>, answers: List<String>): String = when {
        answers.all { it == SKIP } -> SKIP
        answers.size == 1 -> answers.single()
        else -> questions.zip(answers) { asked, answer -> "${tidy(asked.question)}\n$MARK$answer" }.joinToString("\n\n")
    }

    /** The answers in a message that answered several questions, or null for any other. */
    fun read(text: String): List<Pair<String, String>>? {
        val blocks = text.trim().split("\n\n")
        if (blocks.size < 2) return null
        return blocks.map { block ->
            val lines = block.split("\n")
            if (lines.size != 2 || lines[0].isEmpty() || !lines[1].startsWith(MARK)) return null
            lines[0] to lines[1].removePrefix(MARK)
        }
    }

    /** The options [answer] names. Those of a question that takes several stand side by side in it. */
    fun picked(asked: Asked, answer: String?): Set<Int> {
        if (answer == null) return emptySet()
        val one = asked.options.indexOfFirst { it.label == answer.trim() }
        if (one >= 0) return setOf(one)
        if (!asked.multiple) return emptySet()
        var rest = answer.trim()
        return asked.options.indices.filter {
            val label = asked.options[it].label
            (rest == label || rest.startsWith("$label, ")).also { named -> if (named) rest = rest.drop(label.length + 2) }
        }.toSet()
    }

    private fun tidy(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}

@Composable
fun ChoiceView(app: Hub, place: Place, bit: Bit.Choice) {
    var sent by rememberSaveable(bit.key) { mutableStateOf(false) }
    if (bit.answer != null || sent) AskedLine(app, bit) else ChoiceCard(sourceNow(place)?.mayWrite == true, bit.questions) { words ->
        sent = true
        say(app, place, words)
    }
}

/** Behind the person: a line like any other step. */
@Composable
private fun AskedLine(app: Hub, bit: Bit.Choice) {
    val one = bit.questions.singleOrNull()
    val title = if (one != null) "Asked you: ${one.question}" else "Asked you ${bit.questions.size} questions"
    Row(
        Modifier.fillMaxWidth().clip(SmallBox).clickable(role = Role.Button, onClickLabel = "Show the choices") {
            app.stage.open { layer ->
                Sheet(layer, if (one != null) "Question" else "${bit.questions.size} questions") {
                    val answers = if (one != null) null else bit.answer?.let { Answers.read(it) }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(18.dp)) {
                        bit.questions.forEachIndexed { i, asked ->
                            val picked = Answers.picked(asked, if (one != null) bit.answer else answers?.getOrNull(i)?.second)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Words(asked.question, style = Type.title)
                                asked.options.forEachIndexed { at, option ->
                                    Row {
                                        Box(Modifier.padding(top = 2.dp, end = 10.dp).size(18.dp), Alignment.Center) {
                                            if (at in picked) Sign(Icons.Tick, color = look.blue, size = 18.dp) else Words("${at + 1}", style = Type.note, color = look.faint)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Words(option.label, style = Type.label, color = if (at in picked) look.ink else look.soft)
                                            option.note?.let { Words(it, Modifier.padding(top = 1.dp), Type.note, look.soft) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    SheetEnd()
                }
            }
        }.heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Sign(Icons.Question, Modifier.padding(end = 9.dp), look.soft, 18.dp)
        Words(title, Modifier.weight(1f, fill = false), Type.small.copy(fontSize = Type.label.fontSize), look.soft, 1)
        Sign(Icons.ChevronRight, Modifier.padding(start = 3.dp), look.soft, 16.dp)
    }
}

/** One question at a time. [may] is false on a phone that only watches. */
@Composable
private fun ChoiceCard(may: Boolean, questions: List<Asked>, answer: (String) -> Unit) {
    val feel = touch
    val calm = still
    var at by rememberSaveable { mutableStateOf(0) }
    var picks by rememberSaveable { mutableStateOf(questions.map { "" }) }
    val own = questions.indices.map { key(it) { rememberTextFieldState() } }
    val several = questions.size > 1

    fun picked(i: Int) = picks[i].split(",").mapNotNull { it.toIntOrNull() }.toSet()
    fun words(i: Int) = if (picks[i] == "skip") Answers.SKIP else Answers.words(questions[i], picked(i), own[i].text.toString())
    fun put(i: Int, value: String) { picks = picks.mapIndexed { other, now -> if (other == i) value else now } }
    fun go() {
        if (at < questions.lastIndex) at++ else answer(Answers.together(questions, questions.indices.map(::words)))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).boxed(look.card, look.line)) {
        AnimatedContent(
            at,
            transitionSpec = {
                val from = if (targetState > initialState) 1 else -1
                if (calm) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (fadeIn(tween(160, 40)) + slideInHorizontally(spring(1f, 700f, IntOffset.VisibilityThreshold)) { from * it / 10 } togetherWith fadeOut(tween(80))).using(SizeTransform { _, _ -> spring(0.95f, 700f) })
            },
            label = "question",
        ) { shown ->
            val asked = questions[shown]
            val mine = picked(shown)
            Column {
                Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 11.dp)) {
                    Sign(Icons.Question, Modifier.padding(top = 1.dp), look.soft, 20.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Words(asked.question, style = Type.label)
                        if (asked.multiple) Words("Pick one or more", Modifier.padding(top = 2.dp), Type.note, look.soft)
                    }
                    if (several) Words("${shown + 1}/${questions.size}", style = Type.note.copy(fontFeatureSettings = "tnum"), color = look.soft)
                }
                asked.options.forEachIndexed { i, option ->
                    val on = i in mine
                    Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
                    Row(
                        Modifier.fillMaxWidth().background(if (on) look.blueWash else Color.Transparent)
                            .clickable(may && shown == at, role = if (asked.multiple) Role.Checkbox else Role.Button) {
                                feel.tick()
                                if (asked.multiple) put(shown, (if (on) mine - i else mine + i).sorted().joinToString(","))
                                else {
                                    put(shown, "$i")
                                    own[shown].edit { replace(0, length, "") }
                                    // The last of several waits for Send, so that all of them can be looked over.
                                    if (!several || shown < questions.lastIndex) go()
                                }
                            }.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (asked.multiple) Box(Modifier.padding(end = 12.dp).size(20.dp).boxed(if (on) look.blueFill else Color.Transparent, if (on) look.blueFill else look.faint, RoundedCornerShape(5.dp)), Alignment.Center) {
                            if (on) Sign(Icons.Tick, color = Color.White, size = 15.dp)
                        }
                        Column(Modifier.weight(1f)) {
                            Words(option.label, style = Type.label)
                            option.note?.let { Words(it, Modifier.padding(top = 2.dp), Type.note, look.soft) }
                        }
                        if (on && !asked.multiple) Sign(Icons.Tick, Modifier.padding(start = 10.dp), look.blue, 18.dp)
                    }
                }
                if (may && (several || asked.multiple)) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
                    Field(own[shown], "Or write your own answer", Modifier.fillMaxWidth().padding(horizontal = 0.dp), Type.label, fill = Color.Transparent, onDone = { if (words(shown).isNotEmpty()) go() })
                }
            }
        }
        if (may) {
            val asked = questions[at]
            Box(Modifier.fillMaxWidth().height(1.dp).background(look.line))
            Row(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (at > 0) Quiet("Back") { at-- }
                if (!several && !asked.multiple) Words("Or write something else below", Modifier.weight(1f).padding(start = 6.dp), Type.note, look.soft) else Spacer(Modifier.weight(1f))
                Quiet("Skip") {
                    feel.tick()
                    own[at].edit { replace(0, length, "") }
                    put(at, "skip")
                    go()
                }
                if (several || asked.multiple) WideButton(if (at < questions.lastIndex) "Next" else "Send", { feel.tick(); go() }, kind = Look3.MAIN, enabled = words(at).isNotEmpty(), height = 42.dp)
            }
        }
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 42.dp).clip(SmallBox).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) {
    Words(text, style = Type.button, color = look.soft)
}

/** What the person answered, each under its question. */
@Composable
fun AnswerRows(answers: List<Pair<String, String>>) = Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    answers.forEach { (question, answer) ->
        Column {
            Words(question, style = Type.note, color = look.soft)
            Words(answer, Modifier.padding(top = 1.dp), Type.body)
        }
    }
}
