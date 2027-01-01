// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Guard
import app.taude.data.Lock
import app.taude.data.Lock.Kind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardTest {
    private val store = Memory()
    private var now = 1_000_000L
    private var boot = 7
    private fun start(before: Boolean = false) = Guard(store, before, { now }) { boot }
    private fun locked(kind: Kind = Kind.PIN, code: String = "4711") = start().also { runBlocking { it.set(kind, code, finger = false) } }

    private fun away(guard: Guard, seconds: Int) {
        guard.leave()
        now += seconds * 1000L
        guard.back()
    }

    @Test
    fun `without a lock nothing ever closes`() {
        val guard = start()
        assertNull(guard.lock.value)
        away(guard, 9_999)
        guard.shut()
        assertFalse(guard.locked)
        assertTrue(store.all.isEmpty())
    }

    @Test
    fun `whoever sets a code is already in, and it is kept sealed and never as it is`() {
        val guard = locked()
        assertFalse(guard.locked)
        assertTrue("lock" in store.sealed)
        assertFalse(store.all.values.any { "4711" in it })
        assertEquals(4, guard.lock.value?.digits)
    }

    @Test
    fun `only the right code opens`() = runBlocking {
        val guard = locked()
        assertFalse(guard.isRight("4712"))
        assertEquals(1, guard.lock.value?.wrong)
        assertTrue(guard.isRight("4711"))
        assertEquals(0, guard.lock.value?.wrong)
        // The same after a new start, which begins locked.
        val again = start()
        assertTrue(again.locked)
        assertFalse(again.isRight("1234"))
        assertTrue(again.isRight("4711"))
        again.open()
        assertFalse(again.locked)
    }

    @Test
    fun `a password is the same however its letters are put together`() = runBlocking {
        assertTrue(locked(Kind.PASSWORD, "caf\u00e9-noir").isRight("cafe\u0301-noir"))
        assertFalse(start().isRight("cafe-noir"))
    }

    @Test
    fun `it locks after the time that was chosen`() {
        val guard = locked()
        away(guard, 59)
        assertFalse(guard.locked)
        away(guard, 60)
        assertTrue(guard.locked)
        guard.open()
        guard.change { it.copy(after = 0) }
        away(guard, 0)
        assertTrue(guard.locked)
        guard.open()
        guard.change { it.copy(after = Lock.NEVER) }
        away(guard, 999_999)
        assertFalse(guard.locked)
        guard.shut()
        assertTrue(guard.locked)
    }

    @Test
    fun `choosing a picture does not lock, unless it takes long`() {
        val guard = locked()
        guard.change { it.copy(after = 0) }
        guard.errand = true
        away(guard, 50)
        assertFalse(guard.locked)
        guard.errand = true
        away(guard, 61)
        assertTrue(guard.locked)
        // Only that once.
        guard.open()
        away(guard, 1)
        assertTrue(guard.locked)
    }

    @Test
    fun `an app the phone closed in the background keeps to the same time`() {
        locked().leave()
        now += 30_000
        assertFalse(start().locked)
        now += 31_000
        assertTrue(start().locked)
        // One that was closed in front did not leave, and is locked.
        val guard = locked()
        guard.leave()
        guard.back()
        assertTrue(start().locked)
    }

    @Test
    fun `a phone that was started anew is locked`() {
        val guard = locked()
        guard.change { it.copy(after = Lock.NEVER) }
        guard.leave()
        boot++
        now = 5_000
        assertTrue(start().locked)
    }

    @Test
    fun `leaving while it is locked never opens it`() {
        val guard = locked()
        guard.shut()
        away(guard, 1)
        assertTrue(guard.locked)
        guard.leave()
        assertTrue(start().locked)
    }

    @Test
    fun `after five wrong codes even the right one has to wait`() = runBlocking {
        val guard = locked()
        repeat(5) { assertEquals(0L, guard.waitMs()); assertFalse(guard.isRight("0000")) }
        assertEquals(30_000L, guard.waitMs())
        assertFalse(guard.isRight("4711"))
        // Closing the app or starting the phone again does not shorten it.
        assertEquals(30_000L, start().waitMs())
        boot++
        now = 4_000
        assertEquals(26_000L, start().waitMs())
        now = 30_000
        val later = start()
        assertEquals(0L, later.waitMs())
        assertFalse(later.isRight("0000"))
        assertEquals(60_000L, later.waitMs())
        repeat(9) { now += 3_600_000; assertFalse(later.isRight("0000")) }
        assertEquals(3_600_000L, later.waitMs())
        now += 3_600_000
        assertTrue(later.isRight("4711"))
        assertEquals(0L, later.waitMs())
    }

    @Test
    fun `the lock from before goes on with the phone's own`() {
        val guard = start(before = true)
        assertTrue(guard.locked)
        assertEquals(Kind.SCREEN, guard.lock.value?.kind)
    }

    @Test
    fun `another code keeps the rest, and taking it away leaves nothing`() = runBlocking {
        val guard = locked()
        guard.change { it.copy(after = 300, hide = false) }
        guard.set(Kind.PASSWORD, "correct horse", finger = true)
        assertEquals(listOf(300, false, true, 0), guard.lock.value?.let { listOf(it.after, it.hide, it.finger, it.digits) })
        assertFalse(guard.isRight("4711"))
        guard.setScreen()
        assertEquals(listOf(300, false, false, ""), guard.lock.value?.let { listOf(it.after, it.hide, it.finger, it.proof) })
        guard.remove()
        assertFalse(start().locked)
        assertNull(start().lock.value)
    }
}
