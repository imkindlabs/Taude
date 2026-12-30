// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.phone

import androidx.compose.runtime.Immutable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

/** What the engine has to run. */
@Immutable
data class Load(
    /** The id of the model on the shelf. */
    val id: String,
    val model: File,
    val context: Int,
    /** The part that looks at pictures. It takes memory of its own, so it is only there when a chat has some. */
    val eyes: File? = null,
    /** How many tokens a picture may take. */
    val detail: Int = Sight.QUICK,
)

/** What it does now. [ready] is false while it still starts. */
@Immutable
data class Now(val id: String, val context: Int, val ready: Boolean)

/** The engine could not start or was stopped. The message says why and what helps. */
class Broken(message: String, val memory: Boolean = false) : IOException(message)

/**
 * Runs a model on this phone: llama.cpp's server as a program of its own, reachable from this app alone.
 *
 * Being its own program keeps the app alive when a model is too big: then Android stops only the engine. It
 * starts with the first message, stays for the next ones, and lets go of the memory when nobody talks to it.
 */
class Engine(
    private val program: File?,
    /** The designs of models it knows, as it lists them itself. */
    private val designs: Set<String>,
    private val home: File,
    net: OkHttpClient,
    private val scope: CoroutineScope,
    private val cores: Int = 4,
    private val inFront: () -> Boolean = { true },
    private val launcher: Launcher = Launcher.Real,
) {
    private val net = net.newBuilder().connectTimeout(5, TimeUnit.SECONDS).build()

    /** False in a build that was made without the engine. */
    val able = program?.exists() == true

    /** Whether it can run a model of this design. When its own list is missing it is worth a try. */
    fun knows(design: String) = designs.isEmpty() || design in designs

    private val shown = MutableStateFlow<Now?>(null)
    val now = shown.asStateFlow()

    /** One chat at a time: two would halve the speed and need twice the memory. */
    private val turn = Mutex()

    /** It answers somebody right now. */
    val busy get() = turn.isLocked

    private class Running(val load: Load, val process: Process, val base: String, val key: String, val log: Tail)

    @Volatile private var running: Running? = null
    private var rest: Job? = null

    /** Runs [work] with the model ready to answer. Waits while another chat is being answered; [mine] is told when that is over. */
    suspend fun <T> use(load: Load, mine: suspend () -> Unit = {}, work: suspend (Wire) -> T): T = turn.withLock {
        rest?.cancel()
        mine()
        try {
            val engine = ready(load)
            try {
                work(ChatWire(net, engine.base, engine.key, "The model"))
            } catch (no: IOException) {
                currentCoroutineContext().ensureActive()
                // The connection breaks a moment before the end of the program is known.
                if (withContext(Dispatchers.IO) { engine.process.waitFor(600, TimeUnit.MILLISECONDS) }) {
                    stop()
                    throw reason(engine, began = true)
                }
                throw no
            }
        } finally {
            rest = scope.launch {
                delay(if (inFront()) RESTS_IN_FRONT_MS else RESTS_MS)
                if (turn.tryLock()) try { stop() } finally { turn.unlock() }
            }
        }
    }

    private suspend fun ready(load: Load): Running {
        running?.let { engine ->
            val fits = engine.load.model == load.model && engine.load.context == load.context &&
                (load.eyes == null || engine.load.eyes == load.eyes && engine.load.detail == load.detail)
            if (fits && engine.process.isAlive) return engine
            stop()
        }
        if (!able) throw Broken("This build of Bleep can't run models on the phone.")
        shown.value = Now(load.id, load.context, ready = false)
        try {
            return withContext(Dispatchers.IO) { start(load) }.also {
                running = it
                shown.value = Now(load.id, load.context, ready = true)
            }
        } catch (no: Throwable) {
            shown.value = null
            throw no
        }
    }

    private suspend fun start(load: Load): Running {
        home.mkdirs()
        sweep()
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val command = buildList {
            add(program!!.path)
            add("-m"); add(load.model.path)
            load.eyes?.let {
                add("--mmproj"); add(it.path)
                // Both ends, as a model whose own least is above the most would not start.
                add("--image-min-tokens"); add("${Sight.LEAST}")
                add("--image-max-tokens"); add("${load.detail}")
            }
            add("--host"); add("127.0.0.1")
            add("--port"); add("$port")
            add("-c"); add("${load.context}")
            add("-t"); add("$cores")
            add("-np"); add("1")
            add("-b"); add("512")
            add("-ub"); add("256")
            // Its extra copies of older chats are made for computers with a lot of memory.
            add("--cache-ram"); add("0")
            add("--ctx-checkpoints"); add("2")
            add("-fit"); add("off")
            add("--jinja")
            add("--no-warmup")
            add("--no-webui")
            add("--offline")
        }
        // Other programs can see what a program was started with, but not what is in its surroundings.
        val process = launcher.start(command, mapOf("LLAMA_API_KEY" to key, "LD_LIBRARY_PATH" to program!!.parent.orEmpty()), home)
        val log = Tail(process)
        val engine = Running(load, process, "http://127.0.0.1:$port/v1", key, log)
        try {
            launcher.pid(process)?.let { File(home, PID).writeText("$it") }
            val health = Request.Builder().url("http://127.0.0.1:$port/health").build()
            val until = System.nanoTime() + LONGEST_START_S * 1_000_000_000
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!process.isAlive) throw reason(engine, began = false)
                val ok = try {
                    net.open(health) { it.code == 200 }
                } catch (_: IOException) {
                    false
                }
                if (ok) return engine
                if (System.nanoTime() > until) throw Broken("The model takes too long to start. A smaller one will be quicker.")
                delay(120)
            }
        } catch (no: Throwable) {
            end(process)
            throw no
        }
    }

    /** Ends the engine and gives the memory back. The next message starts it again. */
    fun stop() {
        val engine = running
        running = null
        shown.value = null
        if (engine != null) end(engine.process)
    }

    /** Lets go of the memory if nobody is waiting for an answer right now. */
    fun ease() {
        if (turn.tryLock()) try { stop() } finally { turn.unlock() }
    }

    private fun end(process: Process) {
        // It holds nothing that has to be written down.
        process.destroyForcibly()
        File(home, PID).delete()
    }

    /** An engine that was left behind when Android closed the app in the middle of something. */
    private fun sweep() {
        val file = File(home, PID)
        val pid = runCatching { file.readText().trim().toInt() }.getOrNull() ?: return
        if (launcher.isOurs(pid, program!!.name)) launcher.kill(pid)
        file.delete()
    }

    private fun reason(engine: Running, began: Boolean): Broken {
        val log = engine.log.text()
        val code = runCatching { engine.process.exitValue() }.getOrNull()
        val design = Regex("unknown model architecture: '([^']*)'").find(log)?.groupValues?.get(1)
        return when {
            design != null -> Broken("This model is of a newer kind ($design) than this Bleep knows. A newer Bleep may run it.")
            // Android ends whoever takes too much without a word: 128 and the number of the signal.
            code == 137 || code == 9 || Regex("failed to allocate|unable to allocate|out of memory|bad_alloc|Cannot allocate", RegexOption.IGNORE_CASE).containsMatchIn(log) ->
                Broken("The phone ran out of memory for this model. Close other apps, or take a smaller size or a shorter chat.", memory = true)
            Regex("not within the file bounds|invalid magic|corrupted|failed to read|unexpectedly reached end of file", RegexOption.IGNORE_CASE).containsMatchIn(log) ->
                Broken("The file of this model is damaged. Delete it and download it again.")
            began -> Broken("The model stopped by itself. Send the message again to start it anew.")
            else -> Broken(listOfNotNull("The model could not be started.", log.lines().lastOrNull { "error" in it.lowercase() }?.trim()?.take(200)?.let { "It says: $it" }).joinToString(" "))
        }
    }

    /** The last lines the engine wrote. They only ever say how it started or why it ended, and stay in memory. */
    private class Tail(process: Process) {
        private val lines = ArrayDeque<String>()

        init {
            Thread({
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(lines) {
                            lines.addLast(line.take(400))
                            if (lines.size > 80) lines.removeFirst()
                        }
                    }
                }
            }, "engine-log").apply { isDaemon = true }.start()
        }

        fun text(): String {
            // The last words may still be on their way.
            Thread.sleep(60)
            return synchronized(lines) { lines.joinToString("\n") }
        }
    }

    /** How a program is started on this system. */
    interface Launcher {
        fun start(command: List<String>, surroundings: Map<String, String>, home: File): Process
        fun pid(process: Process): Int? = null
        fun isOurs(pid: Int, name: String): Boolean = false
        fun kill(pid: Int) {}

        object Real : Launcher {
            override fun start(command: List<String>, surroundings: Map<String, String>, home: File): Process =
                ProcessBuilder(command).directory(home).redirectErrorStream(true).apply { environment().putAll(surroundings) }.start()

            // Android's own class knows the number but only tells it in its description.
            override fun pid(process: Process): Int? = Regex("""pid=(\d+)""").find(process.toString())?.groupValues?.get(1)?.toIntOrNull()
            override fun isOurs(pid: Int, name: String) = runCatching { name in File("/proc/$pid/cmdline").readText() }.getOrDefault(false)
            override fun kill(pid: Int) = android.os.Process.killProcess(pid)
        }
    }

    companion object {
        private const val PID = "engine.pid"
        private const val LONGEST_START_S = 240L
        private const val RESTS_IN_FRONT_MS = 20 * 60_000L
        private const val RESTS_MS = 4 * 60_000L

        /** What only this engine understands: how far it has read, and whether to think and for how long. [tps] is how fast the model writes here. */
        fun extra(head: Gguf, effort: String?, tps: Double? = null): JsonObject = buildJsonObject {
            put("return_progress", true)
            if (!head.thinks || effort == null) return@buildJsonObject
            put("chat_template_kwargs", buildJsonObject {
                put("enable_thinking", effort != "off")
                if (head.levels && effort != "off") put("reasoning_effort", effort)
            })
            // Small models often go round in circles and never come to an end by themselves, with the whole processor at work.
            put("thinking_budget_tokens", budget(effort, tps))
            if (effort != "off") put("reasoning_budget_message", "\n\nI have thought about this long enough. I will answer now with what I have.\n")
        }

        /** The stops of the effort bar for a model on the phone. */
        fun efforts(head: Gguf): List<String> = if (head.thinks) listOf("off", "low", "medium", "high") else emptyList()

        /** How long a model on the phone may think before it has to answer. It is a time, as that is what a person waits and what the battery pays. */
        fun seconds(effort: String): Int = when (effort) {
            "off" -> 0
            "low" -> 15
            "medium" -> 30
            else -> 60
        }

        /** The same in tokens. Until the model has answered once here nobody knows how fast it is. */
        internal fun budget(effort: String, tps: Double?): Int =
            if (effort == "off") 0 else ((tps ?: UNKNOWN_TPS) * seconds(effort)).toInt().coerceIn(32, 4096)

        private const val UNKNOWN_TPS = 8.0

        /**
         * How many of the processor's cores to use. The small ones only make the big ones wait, and a phone whose
         * cores are all alike keeps two for itself.
         */
        fun cores(speeds: List<Long>): Int {
            if (speeds.isEmpty()) return 4
            val fast = speeds.count { it >= speeds.max() * 0.65 }
            return (if (fast == speeds.size) fast - 2 else fast).coerceIn(1, 6)
        }

        fun speeds(from: File = File("/sys/devices/system/cpu")): List<Long> = runCatching {
            from.listFiles { file -> file.name.matches(Regex("cpu\\d+")) }.orEmpty().mapNotNull { core ->
                runCatching { File(core, "cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }
}
