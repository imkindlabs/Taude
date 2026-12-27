// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.data.TaskDraft
import app.bleep.data.TaskList
import app.bleep.data.When
import app.bleep.data.Whens
import app.bleep.line.Line
import java.util.Calendar
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TasksTest {
    /** Wednesday, 30 December 2026. */
    private val now = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 30, 22, 10) }
    private fun said(rule: When) = Whens.words(rule, now = now)

    @Test
    fun `schedules read like a person would say them`() {
        assertEquals("Every day at 09:00", said(When("daily", time = "09:00")))
        assertEquals("Weekdays at 08:30", said(When("weekly", time = "08:30", days = listOf(1, 2, 3, 4, 5))))
        assertEquals("Every Monday at 08:30", said(When("weekly", time = "08:30", days = listOf(1))))
        assertEquals("Every Mon, Wed and Sun at 08:30", said(When("weekly", time = "08:30", days = listOf(7, 1, 3))))
        assertEquals("Every day at 08:30", said(When("weekly", time = "08:30", days = (1..7).toList())))
        assertEquals("Every month on the 22nd at 07:05", said(When("monthly", time = "07:05", day = 22)))
        assertEquals("Every hour", said(When("hourly", hours = 1)))
        assertEquals("Every 3 hours from 09:00 to 17:00 on Mon and Tue", said(When("hourly", hours = 3, between = listOf("09:00", "17:00"), days = listOf(1, 2))))
        assertEquals("Every 2 weeks on Friday at 09:00, until Sun 31 Jan 2027", said(When("weekly", time = "09:00", days = listOf(5), every = 2, start = "2026-12-28", until = "2027-01-31")))
        assertEquals("Tomorrow at 09:00", said(When("once", at = "2026-12-31T09:00")))
        assertEquals("Today at 23:00", said(When("once", at = "2026-12-30T23:00")))
        assertEquals("Fri 1 Jan 2027 at 00:00", said(When("once", at = "2027-01-01T00:00")))
        assertEquals("Set on your computer", said(When("yearly")))
    }

    @Test
    fun `the endings of numbers`() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "23rd", "31st"), listOf(1, 2, 3, 4, 11, 12, 13, 21, 23, 31).map(Whens::nth))
    }

    @Test
    fun `what the desktop set finer than this phone can is known as such`() {
        assertFalse(When("daily", time = "09:00").special)
        assertFalse(When("daily", time = "09:00", every = 1).special)
        assertTrue(When("daily", time = "09:00", every = 2, start = "2026-12-30").special)
        assertTrue(When("hourly", hours = 2, days = listOf(1)).special)
        assertTrue(When("daily", time = "09:00", until = "2027-01-01").special)
    }

    @Test
    fun `only what is set is sent, because the computer refuses anything else`() {
        assertEquals(
            """{"title":"News","prompt":"Read the news.","schedule":{"kind":"daily","time":"09:00"},"timezone":"Asia/Kolkata","allowModelLoad":true,"tools":["web_search"]}""",
            Line.json.encodeToString(TaskDraft("News", "Read the news.", When("daily", time = "09:00"), "Asia/Kolkata", allowModelLoad = true, tools = listOf("web_search"))),
        )
    }

    @Test
    fun `a task as the computer tells it`() {
        val told = Line.json.decodeFromString<TaskList>(
            """{"tasks":[{"id":"a","title":"News","prompt":"p","schedule":{"kind":"weekly","time":"09:00","days":[1]},"timezone":"UTC","enabled":true,"notify":"all","named":true,"model":null,"skills":"*","access":"sandboxed","status":"active","nextRunAt":5,"createdAt":1,"updatedAt":1,"lastRun":{"id":"r","taskId":"a","source":"manual","status":"queued","createdAt":2}}],"now":7,"computerUseUnavailable":null}""",
        )
        assertEquals(7L, told.now)
        assertTrue(told.tasks.single().running)
        assertEquals(listOf(1), told.tasks.single().schedule.days)
    }

    @Test
    fun `a task without a name gets one from its words`() {
        assertEquals("Read the news", Whens.titleFrom("  Read the news. Then tell me the three that matter.\nThanks"))
        assertEquals("Look through all the changes of this week and…", Whens.titleFrom("Look through all the changes of this week and write a short report about them"))
        assertEquals("", Whens.titleFrom("  "))
    }

    @Test
    fun `how long until it runs`() {
        assertEquals(listOf("now", "in 5 min", "in 1 h", "in 26 h", "in 3 days"), listOf(10_000L, 300_000L, 3_700_000L, 26 * 3_600_000L, 72 * 3_600_000L).map { Whens.until(it, 0) })
    }
}
