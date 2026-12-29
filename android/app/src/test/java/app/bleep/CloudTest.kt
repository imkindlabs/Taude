// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.cloud.Berth
import app.bleep.cloud.Cloud
import app.bleep.cloud.Found
import app.bleep.cloud.Pack
import app.bleep.cloud.Shell
import app.bleep.cloud.Snag
import app.bleep.cloud.Stage
import app.bleep.cloud.Way
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val DEBIAN = """
Welcome to Debian
@bleep-system=Linux
@bleep-machine=x86_64
@bleep-label=Debian GNU/Linux 13 (trixie)
@bleep-libc=glibc 2.41
@bleep-home=/home/ada/.bleep/studio
@bleep-free=9000000
@bleep-memory=2000000
@bleep-git=yes
@bleep-admin=yes
"""

class CloudTest {
    private val open = mutableListOf<AutoCloseable>()
    private val data = ByteArray(100_000) { (it * 31).toByte() }
    private val cloud = Cloud({ File("src/main/assets/cloud/$it").readText() }) { Pack("unsloth-1.whl.xz", data.size.toLong()) { data.inputStream() } }

    @After
    fun done() = open.forEach { it.close() }

    private suspend fun shell(does: (String, ByteArray, (String) -> Unit) -> Int): Shell {
        val box = Machine(does = does).also { open += it }
        return Shell.open(box.met(), null, "sea otter")
    }

    @Test
    fun `what a machine says about itself is read`() {
        val debian = Found.read(DEBIAN)
        assertEquals("Debian GNU/Linux 13 (trixie)", debian.label)
        assertTrue(debian.git && debian.admin && !debian.lock && !debian.busy && !debian.ready)
        assertNull(debian.whyNot())
        assertEquals("old_system", debian.copy(libc = "glibc 2.17").whyNot())
        assertEquals("Alpine has another library", "other_system", debian.copy(libc = "").whyNot())
        assertEquals("other_system", debian.copy(system = "Darwin").whyNot())
        assertEquals("other_system", debian.copy(machine = "armv7l").whyNot())
        assertEquals("no_room", debian.copy(freeKb = 500_000).whyNot())
        val had = Found.read("$DEBIAN@bleep-python=/p\n@bleep-version=0.3.1\n")
        assertFalse("too old for phones", had.ready)
        assertTrue(Found.read("$DEBIAN@bleep-python=/p\n@bleep-phones=yes\n").ready)
        try { Found.read("This account is currently not available."); fail() } catch (no: Snag) { assertEquals("no_shell", no.why) }
    }

    @Test
    fun `what came over before the line broke is not sent again`() = runBlocking {
        var there = data.copyOf(60_000)
        var began = ""
        val shell = shell { command, input, say ->
            val text = input.decodeToString()
            when {
                "wc -c < " in command && "whl.xz" in command -> { assertTrue(command, "cat >>" in command); there += input }
                "set-up.sh.part" in command -> Unit
                "echo 0" in text -> say("60000")
                "echo whole" in text -> Unit
                "nohup" in text -> { began = text; say("begun") }
            }
            0
        }
        val stages = CopyOnWriteArrayList<Stage>()
        cloud.begin(shell, Found.read(DEBIAN)) { stages += it }
        assertTrue(data.contentEquals(there))
        assertTrue("starts where it was: ${stages[1]}", stages[1].part!! > 0.6f)
        assertTrue(began, "'/home/ada/.bleep/studio/cache/unsloth-1.whl.xz' '${Pack("", 0) { data.inputStream() }.sum}' ''" in began)
        shell.close()
    }

    @Test
    fun `a set-up is followed over a broken line, to its end`() = runBlocking {
        val log = mutableListOf("@step tools", "@note no_lock", "Reading package lists")
        var asked = 0
        val shell = shell { _, input, say ->
            val from = Regex("tail -n \\+(\\d+)").find(input.decodeToString())!!.groupValues[1].toInt() - 1
            say("@on")
            log.drop(from).forEach(say)
            if (++asked == 1) log += listOf("@step parts", "Installed 88 packages") else if (asked == 2) log += "@done"
            0
        }
        val stages = mutableListOf<Stage>()
        var reached = 0
        assertEquals(listOf("no_lock"), cloud.follow("/h", { reached++; shell }) { stages += it })
        assertEquals(listOf(Stage("tools"), Stage("tools", "Reading package lists"), Stage("parts"), Stage("parts", "Installed 88 packages")), stages)
        assertEquals(3, reached)
        shell.close()
    }

    @Test
    fun `why a set-up ended is said in a word`() = runBlocking {
        suspend fun ends(vararg lines: String): String {
            val shell = shell { _, _, say -> lines.forEach(say); 0 }
            return try { cloud.follow("/h", { shell }) {}; "done" } catch (no: Snag) { no.why } finally { shell.close() }
        }
        assertEquals("done", ends("@off", "@done"))
        assertEquals("damaged", ends("@off", "@fail damaged"))
        assertEquals("no_internet", ends("@off", "error: dns error: failed to lookup address information", "@fail failed"))
        assertEquals("no_room", ends("@off", "OSError: [Errno 28] No space left on device", "@fail failed"))
        assertEquals("the machine was switched off", "stopped", ends("@off", "@step parts"))
    }

    @Test
    fun `nothing starts Bleep again while this phone leaves`() = runBlocking {
        val signer = TestKey()
        val done = CopyOnWriteArrayList<String>()
        val box = Machine(null, signer) { command, input, say ->
            val text = input.decodeToString()
            when {
                "open" in command -> { done += "open"; say("@bleep {\"port\": 1}") }
                "close" in command -> { Thread.sleep(300); done += "close"; say("@bleep {\"closed\": true}") }
                "authorized_keys" in text -> done += "key"
            }
            0
        }.also { open += it }
        val way = Way("0011", Berth(box.met(), "/h", "/p"), signer, cloud)
        coroutineScope {
            val leaving = launch(Dispatchers.IO) { way.leave { shell -> cloud.takeKey(shell, signer); cloud.door(shell, "/h", "/p", "close", "--id", "0011") } }
            while (done.isEmpty()) delay(10)
            // The chats notice that the line is cut, and try to get back.
            assertNull(way.open { true })
            leaving.join()
        }
        assertNull(way.open { true })
        assertEquals(listOf("key", "close"), done.toList())
    }

    @Test
    fun `the door is asked without a secret on its command line`() = runBlocking {
        var given = ""
        val shell = shell { command, input, say ->
            assertTrue(command, "studio.door" in command && "sk-1" !in command)
            given = input.decodeToString()
            say("some noise")
            say("@bleep {\"step\": \"start\"}")
            say("@bleep {\"port\": 4711, \"id\": \"0011\"}")
            0
        }
        val steps = mutableListOf<String>()
        val told = cloud.door(shell, "/h", "/h/python", "give", input = "{\"key\":\"sk-1\"}") { steps += it }
        assertEquals("4711", told["port"].toString())
        assertEquals("{\"key\":\"sk-1\"}", given)
        assertEquals(listOf("start"), steps)
        shell.close()
        val broken = shell { _, _, say -> say("@bleep {\"error\": \"no way\"}"); 1 }
        try { cloud.door(broken, "/h", "/p", "had"); fail() } catch (no: Snag) { assertEquals("not_started" to "no way", no.why to no.said) }
        broken.close()
    }
}
