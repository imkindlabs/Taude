// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.data

import androidx.compose.runtime.Immutable
import app.bleep.line.Line
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

/** When a task runs, in the shape the computer keeps it. Only what belongs to its [kind] is set. */
@Immutable
@Serializable
data class When(
    val kind: String,
    /** once: 2027-01-31T09:00 */
    val at: String? = null,
    val hours: Int? = null,
    val between: List<String>? = null,
    /** 1 is Monday. */
    val days: List<Int>? = null,
    val until: String? = null,
    val time: String? = null,
    val every: Int? = null,
    val start: String? = null,
    val day: Int? = null,
) {
    /** Made on the desktop with more than this phone's page can show; it is left alone unless replaced. */
    val special get() = between != null || until != null || (every ?: 1) > 1 || (kind == "hourly" && days != null)
}

@Immutable
@Serializable
data class TaskRun(val status: String = "", val source: String = "", val startedAt: Long? = null, val finishedAt: Long? = null, val createdAt: Long = 0, val threadId: String? = null, val errorCode: String? = null, val error: String? = null) {
    val failed get() = status == "failed"
}

@Immutable
@Serializable
data class Task(
    val id: String,
    val title: String = "",
    val prompt: String = "",
    val schedule: When = When("daily", time = "09:00"),
    val timezone: String = "",
    val enabled: Boolean = true,
    val model: String? = null,
    val allowModelLoad: Boolean = false,
    val tools: List<String> = emptyList(),
    val projectId: String? = null,
    val status: String = "",
    val nextRunAt: Long? = null,
    val lastRun: TaskRun? = null,
) {
    val running get() = lastRun?.status == "running" || lastRun?.status == "queued"
}

@Immutable
@Serializable
data class TaskList(val tasks: List<Task> = emptyList(), val now: Long = 0)

/** What the phone's page can set. Everything else of a task stays as the desktop made it. */
@Serializable
data class TaskDraft(
    val title: String,
    val prompt: String,
    val schedule: When,
    val timezone: String,
    /** Whether its model may be started for it. Nobody is there to ask, so it is said here. */
    val allowModelLoad: Boolean,
    val tools: List<String>,
    val model: String? = null,
    val projectId: String? = null,
)

suspend fun Remote.tasks(): TaskList = ask("GET", "/api/scheduled-tasks")
suspend fun Remote.addTask(draft: TaskDraft): Task = ask("POST", "/api/scheduled-tasks", Line.json.encodeToString(draft))
suspend fun Remote.changeTask(id: String, change: JsonObject): Task = ask("PATCH", "/api/scheduled-tasks/${id.inPath()}", change.toString())
suspend fun Remote.dropTask(id: String) = call("DELETE", "/api/scheduled-tasks/${id.inPath()}")
suspend fun Remote.runTask(id: String) = call("POST", "/api/scheduled-tasks/${id.inPath()}/run", """{"loadModel":true}""")

fun When.asJson() = Line.json.encodeToJsonElement(this)

/** Schedules in words, and the small sums around them. */
object Whens {
    val WORKDAYS = listOf(1, 2, 3, 4, 5)

    /** A name for the task when nobody gave one: its first few words. */
    fun titleFrom(prompt: String): String {
        val line = prompt.trim().lineSequence().firstOrNull().orEmpty().trim()
        val first = line.split(Regex("(?<=[.!?])\\s")).first().trimEnd('.', ' ')
        if (first.length <= 48) return first
        return first.take(48).substringBeforeLast(' ').trimEnd(',', ' ') + "…"
    }

    fun words(rule: When, clock: (String) -> String = ::plainClock, now: Calendar = Calendar.getInstance()): String {
        val step = rule.every ?: 1
        val time = rule.time?.let(clock)
        val base = when (rule.kind) {
            "once" -> rule.at?.let { at -> "${dayWords(at.substringBefore('T'), now)} at ${clock(at.substringAfter('T'))}" } ?: "Once"
            "hourly" -> {
                val hours = rule.hours ?: 1
                val often = if (hours == 1) "Every hour" else "Every $hours hours"
                listOfNotNull(often, rule.between?.let { "from ${clock(it.first())} to ${clock(it.last())}" }, rule.days?.let { "on ${days(it)}" }).joinToString(" ")
            }
            "daily" -> if (step > 1) "Every $step days at $time" else "Every day at $time"
            "weekly" -> {
                val on = rule.days.orEmpty()
                if (step > 1) "Every $step weeks on ${days(on)} at $time"
                else if (on.size == 7) "Every day at $time"
                else if (on.sorted() == WORKDAYS) "Weekdays at $time"
                else "Every ${days(on)} at $time"
            }
            "monthly" -> {
                val day = "the ${nth(rule.day ?: 1)}"
                if (step > 1) "Every $step months on $day at $time" else "Every month on $day at $time"
            }
            else -> "Set on your computer"
        }
        return rule.until?.let { "$base, until ${dayWords(it, now)}" } ?: base
    }

    fun days(list: List<Int>): String {
        val names = list.sorted().map { dayName(it, if (list.size > 1) Calendar.SHORT else Calendar.LONG) }
        return if (names.size < 2) names.firstOrNull().orEmpty() else names.dropLast(1).joinToString(", ") + " and " + names.last()
    }

    fun dayName(day: Int, style: Int): String = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, day % 7 + 1) }.getDisplayName(Calendar.DAY_OF_WEEK, style, Locale.ENGLISH).orEmpty()

    fun nth(day: Int) = "$day" + when {
        day in 11..13 -> "th"
        day % 10 == 1 -> "st"
        day % 10 == 2 -> "nd"
        day % 10 == 3 -> "rd"
        else -> "th"
    }

    /** Why it came to nothing, and what helps, when something does. */
    fun why(run: TaskRun): String = when (run.errorCode) {
        "no_model" -> "No model was running. Choose one below and it is started for the task."
        "model_not_loaded" -> "Its model wasn't running. Start it on your computer, or run the task from here."
        "model_load_failed" -> "Its model didn't start."
        "model_busy" -> "The model was busy with something else the whole time."
        "connection_unavailable" -> "The company of this model couldn't be reached, or its key is no longer good."
        "timeout" -> "The model took too long to answer."
        "time_limit" -> "It took longer than the task may."
        "cancelled" -> "It was stopped."
        "interrupted" -> "Bleep was closed on your computer while it ran."
        "empty" -> "The model gave no answer."
        "tools_disabled" -> "This model can't use the tools the task needs."
        "computer_busy" -> "Something else was using the computer."
        else -> run.error?.trim()?.ifEmpty { null } ?: "It stopped with an error."
    }

    fun plainClock(time: String) = time

    /** 2027-01-31 as Today, Tomorrow or Sun 31 Jan. */
    fun dayWords(day: String, now: Calendar = Calendar.getInstance()): String {
        val that = calendar(day) ?: return day
        val apart = apart(now, that)
        val month = that.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.ENGLISH)
        val year = that.get(Calendar.YEAR)
        return when {
            apart == 0 -> "Today"
            apart == 1 -> "Tomorrow"
            else -> "${that.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.ENGLISH)} ${that.get(Calendar.DAY_OF_MONTH)} $month" + if (year != now.get(Calendar.YEAR)) " $year" else ""
        }
    }

    fun key(day: Calendar) = String.format(Locale.ROOT, "%04d-%02d-%02d", day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH))
    fun clock(hour: Int, minute: Int) = String.format(Locale.ROOT, "%02d:%02d", hour, minute)

    fun calendar(day: String): Calendar? {
        val (y, m, d) = day.split('-').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: return null
        return Calendar.getInstance().apply { clear(); set(y, m - 1, d) }
    }

    /** Whole days between two days, whatever the clocks did in between. */
    private fun apart(a: Calendar, b: Calendar): Int {
        val utc = TimeZone.getTimeZone("UTC")
        fun flat(c: Calendar) = Calendar.getInstance(utc).apply { clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
        return ((flat(b) - flat(a)) / 86_400_000L).toInt()
    }

    /** "in 3 hours", for the next run. */
    fun until(at: Long, now: Long): String {
        val minutes = (at - now + 30_000) / 60_000
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "in $minutes min"
            minutes < 48 * 60 -> "in ${(minutes + 30) / 60} h"
            else -> "in ${(minutes + 720) / 1440} days"
        }
    }
}
