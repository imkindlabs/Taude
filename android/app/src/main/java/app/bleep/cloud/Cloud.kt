// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.cloud

import android.content.Context
import android.content.res.AssetManager
import androidx.compose.runtime.Immutable
import app.bleep.line.Line
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Something there went wrong, in a word the app knows. [said] is what the machine said itself. */
class Snag(val why: String, val said: String = "") : IOException(why)

/** What stands there, as `assets/cloud/look.sh` tells it. */
@Immutable
data class Found(
    val system: String = "",
    val machine: String = "",
    val label: String = "",
    val libc: String = "",
    val home: String = "",
    /** Bleep's Python there; empty without Bleep. */
    val python: String = "",
    val version: String = "",
    /** The Bleep there can let a phone in this way. */
    val phones: Boolean = false,
    val gpu: String = "",
    val freeKb: Long = 0,
    val memoryKb: Long = 0,
    val git: Boolean = false,
    val lock: Boolean = false,
    /** Something may be installed there for everybody. */
    val admin: Boolean = false,
    /** Being set up right now. */
    val busy: Boolean = false,
) {
    val ready get() = python.isNotEmpty() && phones && !busy

    /** A short word when Bleep can't be set up there. */
    fun whyNot(): String? {
        if (system != "Linux" || machine !in setOf("x86_64", "amd64", "aarch64", "arm64")) return "other_system"
        // "glibc 2.36". Others, such as Alpine's, have no ready parts.
        val (major, minor) = Regex("glibc (\\d+)\\.(\\d+)").find(libc)?.destructured?.let { (a, b) -> a.toInt() to b.toInt() } ?: return "other_system"
        if (major < 2 || major == 2 && minor < 28) return "old_system"
        if (freeKb in 1 until NEEDS_KB) return "no_room"
        return null
    }

    companion object {
        const val NEEDS_KB = 3L * 1024 * 1024

        fun read(said: String): Found {
            val told = Regex("(?m)^@bleep-([a-z]+)=(.*)$").findAll(said).associate { it.groupValues[1] to it.groupValues[2].trim() }
            if (told["system"].isNullOrEmpty()) throw Snag("no_shell", said.takeLast(600))
            fun yes(name: String) = told[name] == "yes"
            fun size(name: String) = told[name]?.toLongOrNull() ?: 0
            return Found(
                told.getValue("system"), told["machine"].orEmpty(), told["label"].orEmpty(), told["libc"].orEmpty(), told["home"].orEmpty(), told["python"].orEmpty(),
                told["version"].orEmpty(), yes("phones"), told["gpu"].orEmpty(), size("free"), size("memory"), yes("git"), yes("lock"), yes("admin"), yes("busy"),
            )
        }
    }
}

/** Bleep's server as this app brings it along. */
class Pack(val name: String, val size: Long, val open: () -> InputStream) {
    val sum: String by lazy {
        val hash = MessageDigest.getInstance("SHA-256")
        open().use { from ->
            val buffer = ByteArray(64 * 1024)
            while (true) hash.update(buffer, 0, from.read(buffer).takeIf { it >= 0 } ?: break)
        }
        hash.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Null when this build was made without one, see android/server/pack.py. */
        fun of(assets: AssetManager): Pack? {
            val name = assets.list("server")?.firstOrNull { it.endsWith(".whl.xz") } ?: return null
            return Pack(name, assets.openFd("server/$name").use { it.length }) { assets.open("server/$name") }
        }
    }
}

/** How far a set-up is. [step] is one of [Cloud.STEPS]. */
@Immutable
data class Stage(val step: String, val detail: String = "", val part: Float? = null)

/** Bleep on a machine that has only SSH. Everything here can be done again after the line broke. */
class Cloud(private val text: (String) -> String, val pack: () -> Pack?) {
    constructor(context: Context) : this({ context.assets.open("cloud/$it").use { file -> file.readBytes().decodeToString() } }, { Pack.of(context.assets) })

    suspend fun look(shell: Shell): Found = Found.read(shell.script(text("look.sh")).said)

    /** Sends what is needed and starts the set-up there. From here on the machine goes on by itself. */
    suspend fun begin(shell: Shell, there: Found, tell: (Stage) -> Unit) {
        there.whyNot()?.let { throw Snag(it) }
        val pack = pack() ?: throw Snag("no_pack")
        tell(Stage("send"))
        val home = there.home
        val target = "$home/cache/${pack.name}"
        val script = text("set-up.sh").toByteArray()
        shell.send(script.inputStream(), script.size.toLong(), "$home/set-up.sh")
        // What came over before the line broke is not sent again. A phone's way up is the slow part of all this.
        val half = shell.script("wc -c < ${quoted("$target.part")} 2>/dev/null || wc -c < ${quoted(target)} 2>/dev/null || echo 0").said.trim().lines().last().trim().toLongOrNull() ?: 0
        if (half < pack.size || !shell.script("[ -s ${quoted(target)} ] && echo whole").said.contains("whole")) {
            pack.open().use { shell.send(it, pack.size, target, from = half.takeIf { it < pack.size } ?: 0) { part -> tell(Stage("send", part = part)) } }
        }
        val words = listOf("$home/set-up.sh", home, target, pack.sum, if (there.gpu.isEmpty()) "" else "gpu").joinToString(" ", transform = ::quoted)
        val said = shell.script("""
            cd ${quoted(home)} || exit 1
            if [ -r set-up.pid ] && grep -q set-up.sh "/proc/$(cat set-up.pid)/cmdline" 2>/dev/null; then echo begun; exit 0; fi
            apart=
            command -v setsid >/dev/null 2>&1 && apart=setsid
            : > set-up.log
            nohup ${'$'}apart sh $words > set-up.log 2>&1 < /dev/null &
            echo ${'$'}! > set-up.pid
            echo begun
        """.trimIndent())
        if ("begun" !in said.said) throw Snag("failed", said.said.takeLast(1200))
    }

    /**
     * Follows a set-up to its end, over as many connections as it takes: [reach] gives one that works. Returns what the
     * machine wants its owner to know, such as "no_git".
     */
    suspend fun follow(home: String, reach: suspend () -> Shell, tell: (Stage) -> Unit): List<String> {
        val notes = mutableListOf<String>()
        val words = ArrayDeque<String>()
        var step = STEPS[1]
        var seen = 0
        while (true) {
            val said = mutableListOf<String>()
            // Only whole lines: the last one may still be written.
            reach().script("""
                cd ${quoted(home)} || exit 1
                grep -q set-up.sh "/proc/$(cat set-up.pid 2>/dev/null)/cmdline" 2>/dev/null && echo @on || echo @off
                head -n "$(wc -l < set-up.log)" set-up.log | tail -n +${seen + 1}
            """.trimIndent()) { said += it }
            for (line in said.drop(1)) {
                seen++
                when {
                    line.startsWith("@step ") -> step = line.removePrefix("@step ").trim().also { tell(Stage(it)) }
                    line.startsWith("@note ") -> notes += line.removePrefix("@note ").trim()
                    line.startsWith("@done") -> return notes
                    line.startsWith("@fail ") -> throw Snag(reason(line.removePrefix("@fail ").trim(), words), words.joinToString("\n"))
                    line.isNotBlank() -> {
                        words += line.trim().take(300)
                        if (words.size > 14) words.removeFirst()
                        tell(Stage(step, line.trim().take(120)))
                    }
                }
            }
            // It ended without a word: the machine was switched off, or it ran out of memory.
            if (said.firstOrNull() != "@on") throw Snag("stopped", words.joinToString("\n"))
            delay(1_200)
        }
    }

    private fun reason(word: String, said: Collection<String>): String {
        val all = said.joinToString("\n").lowercase()
        return when {
            word != "failed" -> word
            listOf("dns error", "could not resolve", "failed to lookup", "network is unreachable").any { it in all } -> "no_internet"
            "no space left" in all -> "no_room"
            else -> word
        }
    }

    /** Runs `studio.door` there, see `core/computers/door.py`, and returns the last thing it said. [input] never stands on its command line. */
    suspend fun door(shell: Shell, home: String, python: String, vararg words: String, input: String = "", hear: (String) -> Unit = {}): JsonObject {
        val told = mutableListOf<JsonObject>()
        val command = "UNSLOTH_STUDIO_HOME=${quoted(home)} PYTHONUTF8=1 exec ${quoted(python)} -m studio.door ${words.joinToString(" ", transform = ::quoted)} 2>&1"
        val ran = shell.run("exec sh -c " + quoted("cd \"\$HOME\"; export UNSLOTH_STUDIO_HOME PYTHONUTF8; $command"), { it.write(input.toByteArray()) }, DOOR_MS) { line ->
            if (!line.startsWith(MARK)) return@run
            val one = runCatching { Line.json.decodeFromString<JsonObject>(line.removePrefix(MARK)) }.getOrNull() ?: return@run
            told += one
            one["step"]?.jsonPrimitive?.contentOrNull?.let(hear)
        }
        val last = told.lastOrNull()
        val wrong = last?.get("error")?.jsonPrimitive?.contentOrNull
        if (wrong != null || ran.code != 0 || last == null) throw Snag("not_started", (wrong ?: ran.said).takeLast(1200))
        return last
    }

    /** From here on this phone gets in with its own key. True when that worked. */
    suspend fun leaveKey(shell: Shell, signer: Signer): Boolean = shell.script("""
        set -e
        umask 077
        mkdir -p "${'$'}HOME/.ssh"
        file="${'$'}HOME/.ssh/authorized_keys"
        touch "${'$'}file"
        grep -qF ${quoted(signer.line)} "${'$'}file" && { echo bleep-kept; exit 0; }
        [ ! -s "${'$'}file" ] || [ -z "$(tail -c 1 "${'$'}file")" ] || echo >> "${'$'}file"
        echo ${quoted("$OPTIONS ${signer.line} bleep-phone")} >> "${'$'}file"
        echo bleep-kept
    """.trimIndent()).said.contains("bleep-kept")

    /** Takes exactly this phone's line away again and leaves the others as they are. */
    suspend fun takeKey(shell: Shell, signer: Signer) {
        shell.script("""
            file="${'$'}HOME/.ssh/authorized_keys"
            grep -qF ${quoted(signer.line)} "${'$'}file" || exit 0
            umask 077
            grep -vF ${quoted(signer.line)} "${'$'}file" > "${'$'}file.bleep"
            cat "${'$'}file.bleep" > "${'$'}file"
            rm -f "${'$'}file.bleep"
        """.trimIndent())
    }

    companion object {
        val STEPS = listOf("send", "tools", "python", "bleep", "parts", "engine", "start")
        private const val MARK = "@bleep "
        private const val DOOR_MS = 260_000L
        private const val OPTIONS = "no-agent-forwarding,no-X11-forwarding,no-pty"
    }
}

/** What is kept of a cloud machine, with the computer it belongs to. */
@Immutable
@Serializable
data class Berth(val spot: Spot, val home: String, val python: String, /** Where its server listened last. */ val port: Int = 0)
