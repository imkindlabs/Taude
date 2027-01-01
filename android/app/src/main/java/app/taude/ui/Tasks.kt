// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taude.Hub
import app.taude.data.Remote
import app.taude.data.Tabs
import app.taude.data.Task
import app.taude.data.TaskDraft
import app.taude.data.TaskRun
import app.taude.data.When
import app.taude.data.Whens
import app.taude.data.addTask
import app.taude.data.asJson
import app.taude.data.changeTask
import app.taude.data.dropTask
import app.taude.data.runTask
import app.taude.data.tasks
import app.taude.nav.Place
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Work the computer begins by itself. What is known of it stays while the person looks elsewhere. */
private object Planned {
    var tasks by mutableStateOf<List<Task>?>(null)
    /** How far the computer's clock is ahead of this phone's. */
    var ahead by mutableStateOf(0L)
    var of: Remote? = null
    var problem by mutableStateOf<String?>(null)
    var asked by mutableIntStateOf(0)

    // A new task that is not saved yet is still there when the sheet opens again.
    val prompt = TextFieldState()
    val title = TextFieldState()

    fun put(task: Task) {
        val all = tasks.orEmpty()
        tasks = if (all.any { it.id == task.id }) all.map { if (it.id == task.id) task else it } else listOf(task) + all
    }
}

@Composable
private fun clock(): (String) -> String {
    val whole = DateFormat.is24HourFormat(LocalContext.current)
    return remember(whole) {
        { time ->
            val (hour, minute) = time.split(':').map { it.toIntOrNull() ?: 0 }.let { it[0] to it.getOrElse(1) { 0 } }
            if (whole) Whens.clock(hour, minute) else "${(hour + 11) % 12 + 1}:${minute.toString().padStart(2, '0')} ${if (hour < 12) "AM" else "PM"}"
        }
    }
}

@Composable
fun TasksActions(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    if (remote?.mayAll == true) IconButton(Icons.Plus, "New task", { app.stage.open { TaskSheet(app, it, null) } }, fill = look.knob, shape = joined(first = false, last = false), size = KEY, iconSize = 22.dp)
}

@Composable
fun TasksPage(app: Hub) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = remote ?: return
    val life = LocalLifecycleOwner.current
    val under = with(LocalDensity.current) { LocalFrame.current.covered.toDp() }
    val may = source.mayAll
    LaunchedEffect(source, Planned.asked) {
        if (Planned.of !== source) {
            Planned.of = source
            Planned.tasks = null
        }
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val told = source.tasks()
                    Planned.tasks = told.tasks
                    Planned.ahead = told.now - System.currentTimeMillis()
                    Planned.problem = null
                } catch (no: java.io.IOException) {
                    Planned.problem = no.message ?: "${app.worker(true)} can't be reached."
                }
                // While one runs its end is worth knowing soon.
                delay(if (Planned.tasks.orEmpty().any { it.running }) 3_000 else 15_000)
            }
        }
    }
    val all = Planned.tasks
    if (all == null) return Box(Modifier.fillMaxSize().padding(bottom = under), Alignment.Center) {
        if (Planned.problem != null) Empty(Icons.Alert, "Not loaded", Planned.problem.orEmpty()) { WideButton("Try again", { Planned.asked++ }) }
    }
    if (all.isEmpty()) return if (may) Explained(
        "Scheduled tasks", "For example, a news summary every morning or a code review every Monday. Runs on ${app.worker()} at the time you choose.",
        "Schedule a task", { app.stage.open { TaskSheet(app, it, null) } },
    ) { DayScene() }
    else Explained("Nothing is scheduled", "This phone can view tasks but not create them. You can change this on your computer.", { DayScene() }) {}
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = under + 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item("away") { AwayNote(app) }
        itemsIndexed(all, { _, task -> task.id }) { i, task ->
            TaskRow(app, source, task, may, Modifier.animateItem().clip(joinedDown(i == 0, i == all.lastIndex)))
        }
        item("note") {
            Words(if (app.remote.value?.way != null) "Tasks run on ${app.worker()}, also while this phone is off." else "Tasks run on your computer while Taude is open there.", Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp), Type.note, look.soft)
        }
    }
}

@Composable
private fun TaskRow(app: Hub, source: Remote, task: Task, may: Boolean, modifier: Modifier) {
    val feel = touch
    val clock = clock()
    val now = System.currentTimeMillis() + Planned.ahead
    val on = task.enabled && task.status != "completed"
    Row(modifier.fillMaxWidth().background(look.card), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Open") { app.stage.open { TaskSheet(app, it, task) } }
                .heightIn(min = 72.dp).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            Arrangement.Center,
        ) {
            Words(task.title, style = Type.row, color = if (on || task.running) look.ink else look.soft, lines = 2)
            Words(Whens.words(task.schedule, clock), style = Type.note, color = look.soft)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val next = task.nextRunAt
                when {
                    task.running -> {
                        StateSquare(look.ink, breathing = true)
                        Words("Running now", Modifier.padding(start = 8.dp), Type.note, look.ink)
                    }
                    task.lastRun?.failed == true -> Words("Last run failed", style = Type.note, color = look.warn)
                    task.status == "completed" -> Words("Done", style = Type.note, color = look.soft)
                    on && next != null -> Words("Next ${Whens.until(next, now)}", style = Type.note, color = look.blue)
                }
            }
        }
        if (task.status != "completed") Box(
            Modifier.toggleable(on, enabled = may, role = Role.Switch) { next ->
                feel.tick()
                Planned.put(task.copy(enabled = next))
                app.act {
                    try {
                        Planned.put(source.changeTask(task.id, buildJsonObject { put("enabled", next) }))
                    } catch (no: java.io.IOException) {
                        Planned.put(task)
                        throw no
                    }
                }
            }.semantics { contentDescription = "${task.title} is scheduled" }.padding(horizontal = 16.dp, vertical = 22.dp),
        ) { Switch(on, enabled = may) }
    }
}

// --- One task ----------------------------------------------------------------------------------------

private val REPEATS = listOf("once" to "Once", "hourly" to "Every few hours", "daily" to "Every day", "weekdays" to "Weekdays", "weekly" to "Every week", "monthly" to "Every month")

private fun repeatOf(rule: When) = when {
    rule.special -> "special"
    rule.kind == "weekly" && rule.days?.sorted() == Whens.WORKDAYS -> "weekdays"
    else -> rule.kind
}

/** What the wheels stand on, whichever of them are in sight. */
private class Turned(rule: When) {
    var repeat by mutableStateOf(repeatOf(rule))
    private val clock = (rule.time ?: rule.at?.substringAfter('T') ?: "09:00").split(':').map { it.toIntOrNull() ?: 0 }
    var hour by mutableIntStateOf(clock[0])
    var minute by mutableIntStateOf(clock.getOrElse(1) { 0 })
    val today: Calendar = Calendar.getInstance()
    /** Days from today, for a task that runs once. */
    var ahead by mutableIntStateOf(rule.at?.substringBefore('T')?.let { at -> (0 until DAYS).firstOrNull { day(it) == at } } ?: 1)
    var hours by mutableIntStateOf(rule.hours ?: 1)
    var days by mutableStateOf(rule.days?.toSet() ?: setOf(today.get(Calendar.DAY_OF_WEEK).let { (it + 5) % 7 + 1 }))
    var date by mutableIntStateOf(rule.day ?: today.get(Calendar.DAY_OF_MONTH))

    fun day(ahead: Int) = Whens.key((today.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, ahead) })

    fun rule(kept: When?): When {
        val time = Whens.clock(hour, minute)
        return when (repeat) {
            "once" -> When("once", at = "${day(ahead)}T$time")
            "hourly" -> When("hourly", hours = hours)
            "weekdays" -> When("weekly", time = time, days = Whens.WORKDAYS)
            "weekly" -> When("weekly", time = time, days = days.sorted())
            "monthly" -> When("monthly", time = time, day = date)
            "special" -> kept ?: When("daily", time = time)
            else -> When("daily", time = time)
        }
    }

    companion object { const val DAYS = 366 }
}

@Composable
private fun TaskSheet(app: Hub, layer: Layer, first: Task?) {
    val remote by app.remote.collectAsStateWithLifecycle()
    val source = remote ?: return
    val task = first?.let { one -> Planned.tasks?.firstOrNull { it.id == one.id } ?: one }
    val may = source.mayAll
    val home = homeNow()
    val clock = clock()
    val prompt = if (first == null) Planned.prompt else remember { TextFieldState(first.prompt) }
    val title = if (first == null) Planned.title else remember { TextFieldState(first.title) }
    val turned = remember { Turned(first?.schedule ?: When("daily", time = "09:00")) }
    // A named model is started when its time comes; "the one that runs" would come to nothing when none does.
    var model by remember { mutableStateOf(if (first == null) app.modelForNew(source) else first.model) }
    var search by remember { mutableStateOf(first == null || "web_search" in first.tools) }
    var project by remember { mutableStateOf(first?.projectId) }
    var busy by remember { mutableStateOf(false) }
    val models = source.models.collectAsStateWithLifecycle().value.models
    LaunchedEffect(source) { runCatching { source.refreshModels() } }

    val rule = turned.rule(first?.schedule)
    val said = prompt.text.toString().trim()
    val named = title.text.toString().trim().ifEmpty { Whens.titleFrom(said) }
    val late = rule.kind == "once" && (Whens.calendar(rule.at!!.substringBefore('T'))?.apply { set(Calendar.HOUR_OF_DAY, turned.hour); set(Calendar.MINUTE, turned.minute) }?.timeInMillis ?: 0) < System.currentTimeMillis()
    val tools = first?.tools.orEmpty().filter { it != "web_search" } + if (search) listOf("web_search") else emptyList()
    val changed = first == null || said != first.prompt || named != first.title || rule != first.schedule || model != first.model || tools.toSet() != first.tools.toSet() || project != first.projectId
    // Moving a time that has passed is asked for only when the time itself was touched.
    val ready = said.isNotEmpty() && changed && !busy && !(late && rule != first?.schedule)

    fun save() {
        if (busy) return
        busy = true
        app.act {
            try {
                if (first == null) {
                    Planned.put(source.addTask(TaskDraft(named, said, rule, TimeZone.getDefault().id, allowModelLoad = true, tools = tools, model = model, projectId = project)))
                    Planned.prompt.clearText()
                    Planned.title.clearText()
                } else Planned.put(source.changeTask(first.id, buildJsonObject {
                    if (named != first.title) put("title", named)
                    if (said != first.prompt) put("prompt", said)
                    if (rule != first.schedule) {
                        put("schedule", rule.asJson())
                        put("timezone", TimeZone.getDefault().id)
                        // A new time for something that is over means it should run again.
                        if (first.status == "completed") put("enabled", true)
                    }
                    if (model != first.model) put("model", model?.let(::JsonPrimitive) ?: JsonNull)
                    if (tools.toSet() != first.tools.toSet()) put("tools", JsonArray(tools.map(::JsonPrimitive)))
                    if (project != first.projectId) put("projectId", project?.let(::JsonPrimitive) ?: JsonNull)
                }))
                layer.close()
                Planned.asked++
            } finally {
                busy = false
            }
        }
    }

    Sheet(layer, if (first == null) "New task" else "Task", full = true, actions = {
        if (first != null && may) IconButton(Icons.Bin, "Delete this task", {
            app.stage.open { ask ->
                Question(ask, "Delete this task?", "It won't run again. Its chats are kept.", "Delete", {
                    app.act {
                        source.dropTask(first.id)
                        Planned.tasks = Planned.tasks?.filter { it.id != first.id }
                        layer.close()
                    }
                }, warn = true)
            }
        }, color = look.warn)
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(20.dp)) {
            if (task != null) LastRun(app, layer, source, task, may)
            Column(Modifier.dim(may), Arrangement.spacedBy(8.dp)) {
                Field(prompt, "What should the model do?", Modifier.fillMaxWidth(), style = Type.body, single = false, minLines = 3, maxLines = 9, fill = look.card)
                Field(title, if (said.isEmpty()) "Name" else named, Modifier.fillMaxWidth(), fill = look.card)
            }
            WhenGroup(app, turned, rule, clock, may)
            Group(title = "Options") {
                val at = rememberAnchor()
                val chosen = models.firstOrNull { it.id == model }
                Line("Model", Modifier.anchor(at), icon = Icons.Brain, value = if (model == null) "Currently loaded model" else modelName(chosen?.name?.ifBlank { null } ?: model.orEmpty()), enabled = may, onClick = {
                    app.stage.open { small ->
                        Window(small, at.bounds, 300.dp, "Model") {
                            WindowRow("Currently loaded model", { model = null; small.close() }, Icons.Brain, "Whichever model is loaded when the task runs", chosen = model == null)
                            models.forEach { one -> WindowRow(modelName(one.name.ifBlank { one.id }), { model = one.id; small.close() }, detail = one.from, chosen = one.id == model, start = { Logo(makerOf(one), modelName(one.name.ifBlank { one.id })) }) }
                        }
                    }
                })
                SwitchLine("Search the web", search, { search = it }, icon = Icons.Globe, enabled = may)
                val where = rememberAnchor()
                if (home.projects.isNotEmpty()) Line("Project", Modifier.anchor(where), icon = Icons.Folder, value = home.projects.firstOrNull { it.id == project }?.name ?: "None", enabled = may, onClick = {
                    app.stage.open { small ->
                        Window(small, where.bounds, 280.dp, "Project") {
                            WindowRow("None", { project = null; small.close() }, chosen = project == null)
                            home.projects.forEach { one -> WindowRow(one.name, { project = one.id; small.close() }, Icons.Folder, chosen = one.id == project) }
                        }
                    }
                })
            }
            Box(Modifier)
        }
        if (may) WideButton(
            if (late && rule != first?.schedule) "This time is in the past" else if (first == null) "Schedule" else "Save", { save() },
            Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth(), Look3.MAIN, ready,
        )
        SheetEnd()
    }
}

/** What came of it last time, and a way to not wait for the next. */
@Composable
private fun LastRun(app: Hub, layer: Layer, source: Remote, task: Task, may: Boolean) = Group {
    val run = task.lastRun
    if (run != null) {
        val thread = run.threadId
        Line(
            when {
                task.running -> "Running now"
                run.failed -> "Last run failed"
                else -> "Last run"
            },
            detail = when {
                task.running -> null
                run.failed -> Whens.why(run) + " " + ago(run.finishedAt ?: run.createdAt).replaceFirstChar { it.uppercase() } + "."
                else -> ago(run.finishedAt ?: run.createdAt)
            },
            icon = if (run.failed) Icons.Alert else Icons.Chat, color = if (run.failed && !task.running) look.warn else look.ink,
            value = if (thread != null) "Open" else null,
            onClick = if (thread != null) ({
                layer.close()
                app.go(Place(Tabs.CHAT, Place.CHAT, thread, task.title))
            }) else null,
        )
    }
    if (may && !task.running) Line("Run now", icon = Icons.Play, onClick = {
        Planned.put(task.copy(lastRun = (run ?: TaskRun()).copy(status = "queued")))
        app.act {
            try {
                source.runTask(task.id)
            } finally {
                Planned.asked++
            }
        }
    })
}

@Composable
private fun WhenGroup(app: Hub, turned: Turned, rule: When, clock: (String) -> String, may: Boolean) {
    val at = rememberAnchor()
    val whole = DateFormat.is24HourFormat(LocalContext.current)
    Group(title = "When", note = Whens.words(rule, clock) + ".") {
        Line("Repeat", Modifier.anchor(at), icon = Icons.Clock, value = REPEATS.firstOrNull { it.first == turned.repeat }?.second ?: "As set on ${app.worker()}", enabled = may, onClick = {
            app.stage.open { small ->
                Window(small, at.bounds, 260.dp, "Repeat") {
                    REPEATS.forEach { (kind, name) -> WindowRow(name, { turned.repeat = kind; small.close() }, chosen = turned.repeat == kind) }
                }
            }
        })
        AnimatedVisibility(turned.repeat == "weekly", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().background(look.card).padding(12.dp), Arrangement.spacedBy(5.dp)) {
                val feel = touch
                (1..7).forEach { day ->
                    val on = day in turned.days
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(SmallBox).background(if (on) look.blueWash else look.raised)
                            .toggleable(on, enabled = may, role = Role.Checkbox) {
                                // One day always stays.
                                val next = if (it) turned.days + day else turned.days - day
                                if (next.isNotEmpty()) { feel.tick(); turned.days = next }
                            }.semantics { contentDescription = Whens.dayName(day, Calendar.LONG) },
                        Alignment.Center,
                    ) { Words(Whens.dayName(day, Calendar.SHORT).take(2), style = Type.small, color = if (on) look.blue else look.ink) }
                }
            }
        }
        if (turned.repeat != "special" && may) Row(Modifier.fillMaxWidth().background(look.card).padding(12.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            when (turned.repeat) {
                "hourly" -> Wheel(24, turned.hours - 1, "Interval in hours", Modifier.weight(1f), text = { if (it == 0) "every hour" else "every ${it + 1} hours" }) { turned.hours = it + 1 }
                "once" -> Wheel(Turned.DAYS, turned.ahead, "Day", Modifier.weight(1.7f), text = { Whens.dayWords(turned.day(it), turned.today) }) { turned.ahead = it }
                "monthly" -> Wheel(31, turned.date - 1, "Day of the month", Modifier.weight(1.2f), text = { "the ${Whens.nth(it + 1)}" }) { turned.date = it + 1 }
            }
            if (turned.repeat != "hourly") {
                Wheel(24, turned.hour, "Hour", Modifier.weight(1f), text = { if (whole) it.toString().padStart(2, '0') else "${(it + 11) % 12 + 1} ${if (it < 12) "AM" else "PM"}" }) { turned.hour = it }
                Wheel(60, turned.minute, "Minute", Modifier.weight(1f), text = { it.toString().padStart(2, '0') }) { turned.minute = it }
            }
        }
    }
}
