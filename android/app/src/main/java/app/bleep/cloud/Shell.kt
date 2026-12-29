// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.cloud

import app.bleep.line.onLeaving
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.Identity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** Never been there. [mark] is the key it shows, to look at before anything is sent. */
class Stranger(val mark: String) : IOException("This machine is new here")

/** The machine shows another key than the first time. */
class Changed(val mark: String) : IOException("This machine shows another key than before")

/** It did not let us in. [password] is whether it would take one, [step] whether it asks for more than that, such as a code. */
class Denied(val password: Boolean, val step: Boolean = false) : IOException("The machine turned the sign-in down")

/** Nobody there, or the way was cut. */
class Cut(cause: Throwable? = null) : IOException("The machine can't be reached", cause)

/** Signs for this phone. The key itself stays where it was made. */
interface Signer {
    /** The kind of key as SSH calls it. */
    val kind: String

    /** The public half, as SSH writes it. */
    val blob: ByteArray

    /** A signature of [data], as SSH writes it. */
    fun sign(data: ByteArray): ByteArray

    /** The line that lets this phone in, as it stands in `authorized_keys`. */
    val line get() = "$kind ${Base64.getEncoder().encodeToString(blob)}"
}

/** The key file is no key, or its passphrase is another one. */
class KeyFileTrouble(cause: Throwable?) : IOException("That key file can't be used.", cause)

/** A key somebody got from the company as a file. Used once, never kept. */
class KeyFile(val text: ByteArray, val passphrase: String = "")

class Ran(val code: Int, val said: String)

/** One signed-in connection to a machine. */
class Shell private constructor(private val session: Session, val spot: Spot) {
    val alive get() = session.isConnected

    /** Runs [text] in a plain shell there. [hear] gets each line as it comes; the last lines are kept for the answer. */
    suspend fun script(text: String, patience: Long = 60_000, hear: (String) -> Unit = {}): Ran =
        run("exec sh -s", { it.write("exec 2>&1\n$text\n".toByteArray()) }, patience, hear)

    /** [input] writes what the command reads. [patience] is how long it may stay silent, in milliseconds. */
    suspend fun run(command: String, input: (OutputStream) -> Unit = {}, patience: Long = 60_000, hear: (String) -> Unit = {}): Ran = withContext(Dispatchers.IO) {
        val channel = try {
            session.openChannel("exec") as ChannelExec
        } catch (gone: JSchException) {
            throw Cut(gone)
        }
        // Reading waits for the next word from there; who leaves meanwhile does not wait for it.
        val leaves = currentCoroutineContext().job.onLeaving { channel.disconnect() }
        try {
            runInterruptible {
                channel.setCommand(command)
                val from = channel.inputStream
                val to = channel.outputStream
                channel.connect(CONNECT_MS)
                to.use(input)
                val kept = ArrayDeque<String>()
                lines(from, channel, patience) { line ->
                    kept += line
                    if (kept.size > 400) kept.removeFirst()
                    hear(line)
                }
                // The end of the words and the exit code come in two messages.
                val until = System.nanoTime() + 5_000_000_000
                while (!channel.isClosed && session.isConnected && System.nanoTime() < until) Thread.sleep(10)
                if (channel.exitStatus < 0 && !session.isConnected) throw Cut()
                Ran(channel.exitStatus, kept.joinToString("\n"))
            }
        } catch (gone: CancellationException) {
            throw gone
        } catch (gone: JSchException) {
            throw Cut(gone)
        } catch (gone: IOException) {
            currentCoroutineContext().ensureActive()
            throw gone as? Cut ?: Cut(gone)
        } finally {
            leaves.dispose()
            channel.disconnect()
        }
    }

    private fun lines(from: InputStream, channel: ChannelExec, patience: Long, hear: (String) -> Unit) {
        val held = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var heard = System.nanoTime()
        while (true) {
            val size = when {
                from.available() > 0 -> from.read(buffer)
                channel.isClosed || !session.isConnected -> -1
                else -> 0
            }
            if (size < 0) break
            if (size == 0) {
                if ((System.nanoTime() - heard) / 1_000_000 > patience) throw InterruptedIOException("silent")
                Thread.sleep(15)
                continue
            }
            heard = System.nanoTime()
            for (i in 0 until size) {
                if (buffer[i] == '\n'.code.toByte()) {
                    hear(held.toByteArray().decodeToString().trimEnd('\r'))
                    held.reset()
                } else held.write(buffer[i].toInt())
            }
        }
        if (held.size() > 0) hear(held.toByteArray().decodeToString().trimEnd('\r'))
    }

    /**
     * Puts [data], [size] bytes long, into the file [target] there. Through a plain `cat`: not every server takes files in
     * another way. The first [from] bytes are there already, from a time when the line broke.
     */
    suspend fun send(data: InputStream, size: Long, target: String, from: Long = 0, tell: (Float) -> Unit = {}) {
        val part = "$target.part"
        val into = "mkdir -p \"\$(dirname ${quoted(target)})\" && cat ${if (from > 0) ">>" else ">"} ${quoted(part)}"
        val ran = run("exec sh -c " + quoted("$into && [ \"\$(wc -c < ${quoted(part)})\" -eq $size ] && mv ${quoted(part)} ${quoted(target)}"), { to ->
            var sent = data.skip(from)
            if (sent != from) throw IOException("The file is not whole.")
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = data.read(buffer)
                if (read < 0) break
                to.write(buffer, 0, read)
                sent += read
                tell((sent.toFloat() / size).coerceAtMost(1f))
            }
        }, 120_000)
        if (ran.code != 0) throw Snag("failed", ran.said.ifBlank { "$target could not be written." })
    }

    /** A door on this phone's own loopback that leads to [port] of the machine's. Returns where it is. */
    fun lead(port: Int): Int = try {
        session.setPortForwardingL("127.0.0.1", 0, "127.0.0.1", port)
    } catch (gone: JSchException) {
        throw Cut(gone)
    }

    fun close() = session.disconnect()

    companion object {
        private const val CONNECT_MS = 15_000

        /**
         * Signs in at [spot], with [signer] first. A machine that was never seen or that changed is not told anything:
         * it ends with a [Stranger] or [Changed] before the sign-in.
         */
        suspend fun open(spot: Spot, signer: Signer?, password: String? = null, file: KeyFile? = null): Shell = withContext(Dispatchers.IO) {
            val seen = Marks(spot)
            val answers = Answers(password)
            val jsch = JSch()
            jsch.hostKeyRepository = seen
            val session = try {
                if (file != null) jsch.addIdentity("file", file.text, null, file.passphrase.toByteArray())
                if (signer != null) jsch.addIdentity(Own(signer), null)
                jsch.getSession(spot.user, spot.host, spot.port)
            } catch (wrong: JSchException) {
                throw KeyFileTrouble(wrong)
            }
            session.userInfo = answers
            session.setConfig("StrictHostKeyChecking", "yes")
            // Without a password nothing is asked for that needs one: an empty answer counts as a wrong one there.
            session.setConfig("PreferredAuthentications", if (password == null) "publickey" else "publickey,password,keyboard-interactive")
            // The kind of key it had the first time, or another of its keys would look like another machine.
            if (spot.mark.isNotEmpty()) session.setConfig("server_host_key", kinds(spot.mark.substringBefore(' ')))
            session.serverAliveInterval = 45_000
            session.serverAliveCountMax = 2
            val leaves = currentCoroutineContext().job.onLeaving { session.disconnect() }
            try {
                runInterruptible { session.connect(CONNECT_MS) }
                Shell(session, spot)
            } catch (problem: JSchException) {
                session.disconnect()
                currentCoroutineContext().ensureActive()
                val shown = seen.shown
                throw when {
                    shown != null && spot.mark.isEmpty() -> Stranger(shown)
                    shown != null && shown != spot.mark -> Changed(shown)
                    // "Auth fail for methods 'publickey,password'": what the machine would take.
                    problem.message.orEmpty().startsWith("Auth ") -> Denied(Regex("password|keyboard-interactive|Auth cancel").containsMatchIn(problem.message.orEmpty()))
                    else -> Cut(problem)
                }
            } catch (no: Enough) {
                session.disconnect()
                throw Denied(password = true, step = no.step)
            } finally {
                leaves.dispose()
            }
        }

        private fun kinds(kind: String) = if (kind == "ssh-rsa") "rsa-sha2-512,rsa-sha2-256" else kind
    }

    /** Knows one machine by the key it showed. */
    private class Marks(private val spot: Spot) : HostKeyRepository {
        @Volatile
        var shown: String? = null
            private set

        override fun check(host: String, key: ByteArray): Int {
            val size = java.nio.ByteBuffer.wrap(key).getInt()
            val mark = String(key, 4, size, Charsets.US_ASCII) + " " + Base64.getEncoder().encodeToString(key)
            shown = mark
            return when (spot.mark) {
                mark -> HostKeyRepository.OK
                "" -> HostKeyRepository.NOT_INCLUDED
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "bleep"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    /** Ends a sign-in that has nothing more to say. */
    private class Enough(val step: Boolean) : RuntimeException()

    /** The password for whichever way the machine asks for it. Said once: a wrong one does not get better. */
    private class Answers(private val password: String?) : UserInfo, UIKeyboardInteractive {
        private var said = false

        private fun once(): Boolean = (password != null && !said).also { said = true }

        override fun getPassword() = password
        override fun promptPassword(message: String?) = once()
        override fun promptKeyboardInteractive(destination: String?, name: String?, instruction: String?, prompt: Array<String>, echo: BooleanArray): Array<String>? {
            if (prompt.isEmpty()) return emptyArray()
            // One hidden question is the password. Anything else is a second step that this can't answer.
            if (prompt.size > 1 || echo[0] || CODE.containsMatchIn(prompt[0])) throw Enough(step = true)
            return if (once()) arrayOf(password!!) else throw Enough(step = false)
        }

        override fun getPassphrase(): String? = null
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = false
        override fun showMessage(message: String?) = Unit

        private companion object {
            val CODE = Regex("code|token|otp|one.time|verif|factor", RegexOption.IGNORE_CASE)
        }
    }

    private class Own(private val signer: Signer) : Identity {
        override fun setPassphrase(passphrase: ByteArray?) = true
        override fun getPublicKeyBlob() = signer.blob
        override fun getSignature(data: ByteArray): ByteArray = signer.sign(data)
        override fun getSignature(data: ByteArray, alg: String?): ByteArray = signer.sign(data)
        override fun getAlgName() = signer.kind
        override fun getName() = "bleep"
        override fun isEncrypted() = false
        override fun clear() = Unit
    }
}
