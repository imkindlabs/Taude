// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.cloud.Changed
import app.taude.cloud.Cut
import app.taude.cloud.Denied
import app.taude.cloud.Ecdsa
import app.taude.cloud.KeyFile
import app.taude.cloud.Shell
import app.taude.cloud.Signer
import app.taude.cloud.Spot
import app.taude.cloud.Stranger
import app.taude.cloud.quoted
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.command.AbstractCommandSupport
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }

/** What the phone's key store does, with a key of the test's own. */
internal class TestKey(private val pair: KeyPair = pair()) : Signer {
    override val kind = Ecdsa.KIND
    override val blob = Ecdsa.blob(pair.public as ECPublicKey)
    override fun sign(data: ByteArray) = Ecdsa.sign(pair.private, data)
}

/** A machine with an SSH server, without a shell of its own: [does] says what a command answers and how it ends. */
internal class Machine(private val password: String? = "sea otter", vararg keys: Signer, private val does: (String, ByteArray, (String) -> Unit) -> Int) : AutoCloseable {
    val asked = CopyOnWriteArrayList<String>()
    val tried = CopyOnWriteArrayList<String>()
    private val server = SshServer.setUpDefaultServer()

    init {
        server.port = 0
        server.host = "127.0.0.1"
        turn()
        server.setPasswordAuthenticator { _, given, _ -> tried += given; given == password }
        val known = keys.map { it.line }
        server.setPublickeyAuthenticator { _, key, _ -> known.any { it == PublicKeyEntry.toString(key) } }
        server.forwardingFilter = AcceptAllForwardingFilter.INSTANCE
        server.setCommandFactory { _, command ->
            object : AbstractCommandSupport(command, null) {
                override fun run() {
                    asked += command
                    val code = runCatching { does(command, inputStream.readBytes()) { outputStream.write("$it\n".toByteArray()); outputStream.flush() } }.getOrDefault(255)
                    onExit(code)
                }
            }
        }
        server.start()
    }

    /** From here on it shows another key, as another machine at the same address would. */
    fun turn() { server.keyPairProvider = KeyPairProvider.wrap(pair()) }

    /** Asks in words, as machines with two steps do. */
    fun asks(question: String) {
        server.userAuthFactories = listOf(org.apache.sshd.server.auth.keyboard.UserAuthKeyboardInteractiveFactory.INSTANCE)
        server.keyboardInteractiveAuthenticator = object : org.apache.sshd.server.auth.keyboard.KeyboardInteractiveAuthenticator {
            override fun generateChallenge(session: org.apache.sshd.server.session.ServerSession?, user: String?, lang: String?, sub: String?) =
                org.apache.sshd.server.auth.keyboard.InteractiveChallenge().apply { interactionName = ""; interactionInstruction = ""; languageTag = ""; addPrompt(question, false) }
            override fun authenticate(session: org.apache.sshd.server.session.ServerSession?, user: String?, answers: MutableList<String>) = answers == listOf(password)
        }
    }

    fun onlyKeys() { server.userAuthFactories = listOf(org.apache.sshd.server.auth.pubkey.UserAuthPublicKeyFactory.INSTANCE) }

    val spot get() = Spot("127.0.0.1", server.port, "ada")
    suspend fun met(): Spot = try { Shell.open(spot, null); error("let in") } catch (new: Stranger) { spot.copy(mark = new.mark) }
    override fun close() = server.stop(true)
}

class ShellTest {
    private val open = mutableListOf<AutoCloseable>()
    private fun machine(password: String? = "sea otter", vararg keys: Signer, does: (String, ByteArray, (String) -> Unit) -> Int = { _, _, _ -> 0 }) = Machine(password, *keys, does = does).also { open += it }

    @After
    fun done() = open.forEach { it.close() }

    @Test
    fun `an address is understood however it was copied`() {
        fun said(text: String) = Spot.read(text)?.let { "${it.user}|${it.host}|${it.port}" }
        assertEquals("root|203.0.113.9|22", said(" 203.0.113.9 "))
        assertEquals("ubuntu|box.example.com|2222", said("ubuntu@box.example.com:2222"))
        assertEquals("root|203.0.113.9|2222", said("ssh -p 2222 root@203.0.113.9"))
        assertEquals("ada|203.0.113.9|22", said("ssh -i ~/.ssh/id_ed25519 -o Foo=bar ada@203.0.113.9"))
        assertEquals("ada|2001:db8::7|22", said("ada@2001:db8::7"))
        assertEquals("ada|2001:db8::7|2200", said("ssh://ada@[2001:db8::7]:2200/"))
        assertEquals("root|box|22", said("ssh box"))
        for (wrong in listOf("", "ssh", "two words", "root@", "a;b", "box:99999", "box:x", "-p 22", "\$(id)@box", "box/etc")) assertNull(wrong, said(wrong))
        assertEquals("ada@box", Spot("box", 22, "ada").shown)
        assertEquals("ada@box:2200", Spot("box", 2200, "ada").shown)
        assertEquals("'it'\\''s'", quoted("it's"))
    }

    @Test
    fun `a machine is looked at before anything is told to it`() = runBlocking {
        val box = machine()
        val met = box.met()
        assertTrue(Spot.print(met.mark).startsWith("SHA256:"))
        assertTrue("the password stayed here", box.tried.isEmpty())
        Shell.open(met, TestKey(), "sea otter").close()
        assertEquals(listOf("sea otter"), box.tried.toList())

        box.turn()
        try { Shell.open(met, TestKey(), "sea otter"); fail() } catch (other: Changed) { assertFalse(other.mark == met.mark) }
        assertEquals("another machine gets no password", 1, box.tried.size)
    }

    @Test
    fun `the phone's own key opens the door, and only a known one`() = runBlocking {
        val mine = TestKey()
        val box = machine(null, mine)
        val met = box.met()
        Shell.open(met, mine).also { assertTrue(it.alive) }.close()
        assertTrue(box.tried.isEmpty())
        try { Shell.open(met, TestKey()); fail() } catch (no: Denied) { assertTrue(no.password) }
        try { Shell.open(met, TestKey(), "wrong"); fail() } catch (no: Denied) { assertTrue(no.password) }
        assertEquals("a wrong password is said once", listOf("wrong"), box.tried.toList())
        val keysOnly = machine(null, mine) { _, _, _ -> 0 }.also { it.onlyKeys() }
        try { Shell.open(keysOnly.met(), TestKey(), "sea otter"); fail() } catch (no: Denied) { assertFalse(no.password) }
    }

    @Test
    fun `a machine that wants a code as well says so`() = runBlocking {
        val box = machine().also { it.asks("Verification code: ") }
        try { Shell.open(box.met(), null, "sea otter"); fail() } catch (no: Denied) { assertTrue(no.step) }
        val plain = machine().also { it.asks("Password: ") }
        Shell.open(plain.met(), null, "sea otter").close()
    }

    @Test
    fun `signatures are right whatever the numbers in them look like`() {
        val pair = pair()
        val key = TestKey(pair)
        repeat(300) { round ->
            val data = "round $round".toByteArray()
            val raw = okio.Buffer().write(key.sign(data))
            assertEquals(Ecdsa.KIND, raw.readUtf8(raw.readInt().toLong()))
            assertEquals(raw.readInt().toLong(), raw.size)
            val numbers = List(2) { java.math.BigInteger(raw.readByteArray(raw.readInt().toLong())).toByteArray() }
            val der = numbers.map { byteArrayOf(2, it.size.toByte()) + it }.reduce(ByteArray::plus)
            assertTrue(java.security.Signature.getInstance("SHA256withECDSA").run { initVerify(pair.public); update(data); verify(byteArrayOf(0x30, der.size.toByte()) + der) })
        }
    }

    @Test
    fun `a script's words arrive as they are said, with how it ended`() = runBlocking {
        val box = machine { command, input, say ->
            assertEquals("exec sh -s", command)
            say("got ${input.decodeToString().trim().lines().last()}")
            say("größer")
            7
        }
        val shell = Shell.open(box.met(), null, "sea otter")
        val heard = mutableListOf<String>()
        val ran = shell.script("echo hello") { heard += it }
        assertEquals(7, ran.code)
        assertEquals(listOf("got echo hello", "größer"), heard)
        assertEquals("got echo hello\ngrößer", ran.said)
        assertEquals("the same connection does it again", 7, shell.script("x").code)
        shell.close()
    }

    @Test
    fun `a file arrives whole`() = runBlocking {
        var got = ByteArray(0)
        val box = machine { command, input, _ -> assertTrue(command, "/tmp/it.part" in command); got = input; 0 }
        val shell = Shell.open(box.met(), null, "sea otter")
        val data = ByteArray(700_001) { (it * 7).toByte() }
        val told = mutableListOf<Float>()
        shell.send(ByteArrayInputStream(data), data.size.toLong(), "/tmp/it") { told += it }
        assertArrayEquals(data, got)
        assertEquals(1f, told.last())
        assertEquals(told.sorted(), told)
        shell.close()
    }

    @Test
    fun `a port of the machine is there on the phone`() = runBlocking {
        val there = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).also { open += it }
        Thread { runCatching { while (true) there.accept().use { it.getOutputStream().write("hi from there".toByteArray()) } } }.start()
        val shell = Shell.open(machine().met(), null, "sea otter")
        val port = shell.lead(there.localPort)
        assertEquals("hi from there", Socket("127.0.0.1", port).use { it.getInputStream().readBytes().decodeToString() })
        shell.close()
        // Linux lets go of a port a moment after it was closed.
        withTimeout(5_000) { while (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) delay(20) }
    }

    @Test
    fun `who leaves does not wait for a silent machine`() = runBlocking {
        val box = machine { _, _, _ -> Thread.sleep(20_000); 0 }
        val shell = Shell.open(box.met(), null, "sea otter")
        val waiting = async(Dispatchers.Default) { shell.script("sleep") }
        delay(500)
        withTimeout(3_000) { waiting.cancel(); waiting.join() }
        assertTrue(shell.alive)
        shell.close()
    }

    @Test
    fun `nobody there is said as that`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        try { Shell.open(Spot("127.0.0.1", port), null); fail() } catch (_: Cut) {}
        // Something is there, but no SSH server.
        val other = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).also { open += it }
        Thread { runCatching { while (true) other.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) } } }.start()
        try { Shell.open(Spot("127.0.0.1", other.localPort), null); fail() } catch (_: Cut) {}
    }

    @Test
    fun `a key file opens the door as well`() = runBlocking {
        val pair = KeyPairGenerator.getInstance("RSA").run { initialize(2048); generateKeyPair() }
        val box = machine(null, object : Signer {
            override val kind = "ssh-rsa"
            override val blob = Base64.getDecoder().decode(PublicKeyEntry.toString(pair.public).substringAfter(' '))
            override fun sign(data: ByteArray) = error("the file does")
        })
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        Shell.open(box.met(), TestKey(), file = KeyFile(pem.toByteArray())).close()
        try { Shell.open(box.met(), null, file = KeyFile("not a key".toByteArray())); fail() } catch (no: java.io.IOException) { assertEquals("That key file can't be used.", no.message) }
    }
}
