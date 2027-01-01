// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.cloud

import androidx.compose.runtime.Immutable
import app.taude.data.Computer
import app.taude.data.Store
import app.taude.data.get
import app.taude.data.put
import app.taude.line.NotReached
import app.taude.line.Refused
import java.io.IOException
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Where adding a cloud machine stands. */
@Immutable
sealed interface Join {
    /** Asking where it is. [problem] is a word for what went wrong with the last answer. */
    data class Where(val text: String = "", val problem: String? = null, val said: String = "") : Join

    /** Knocking there. */
    data class Knocking(val spot: Spot) : Join

    /** It does not know this phone yet. [first] is whether this phone sees it for the first time. */
    data class Who(val spot: Spot, val first: Boolean, val problem: String? = null, val busy: Boolean = false) : Join

    /** Signed in, and Taude is not there yet, or an old one. */
    data class Ready(val spot: Spot, val there: Found) : Join

    /** Being set up. From [Stage.step] "tools" on, the machine goes on without this phone. */
    data class Working(val spot: Spot, val there: Found, val now: Stage, val waiting: Boolean = false) : Join

    data class Broken(val spot: Spot, val there: Found?, val why: String, val said: String) : Join

    data class Done(val computer: Computer, val notes: List<String>, val made: Boolean, /** It had an older Taude before. */ val renewed: Boolean = false) : Join
}

/**
 * Adding a cloud machine, from its address to its place among the computers. It lives longer than the page that shows
 * it: the page can be closed, and a set-up that began goes on there whatever happens to this app.
 */
class Joining(
    private val cloud: Cloud,
    private val signer: Signer,
    private val files: Store,
    private val scope: CoroutineScope,
    /** The machine at this place, when it is linked already. */
    private val known: (Spot) -> Computer?,
    /** What the machine's list of devices calls this phone: `--name`, `--model` and `--platform`. */
    private val self: () -> List<String>,
    private val keep: suspend (Berth, JsonObject) -> Computer,
) {
    private val shown = MutableStateFlow<Join>(Join.Where())
    val now = shown.asStateFlow()

    /** Whether the page that shows all this is open. */
    @Volatile
    var watched = false
    private var shell: Shell? = null
    private var work: Job? = null

    /** What opens the page: the machine that was begun last time, or the question where one is. */
    fun begin() {
        if (work?.isActive == true || shown.value !is Join.Where && shown.value !is Join.Done) return
        // One that is linked goes on by itself, also when the app was closed in the middle of its update.
        val left = files.get<Spot>(LEFT, secret = true)?.takeIf { known(it) == null }
        if (left == null) shown.value = Join.Where() else go(left)
    }

    /** Nothing goes on at a machine that was removed. */
    fun drop(spot: Spot) {
        if (files.get<Spot>(LEFT, secret = true) == spot) files.delete(LEFT)
    }

    fun where(text: String) {
        val spot = Spot.read(text)
        if (spot == null) shown.value = Join.Where(text, "address") else go(spot)
    }

    /** Offers this app's own Taude to a machine that has an older one. */
    fun renew(spot: Spot) {
        if (work?.isActive != true || shown.value !is Join.Working) go(spot, renew = true)
    }

    private fun go(spot: Spot, renew: Boolean = false) = start(Join.Knocking(spot)) {
        var there = spot
        val open = try {
            try {
                Shell.open(there, signer)
            } catch (new: Stranger) {
                there = spot.copy(mark = new.mark)
                Shell.open(there, signer)
            }
        } catch (_: Denied) {
            shown.value = Join.Who(there, first = spot.mark.isEmpty())
            return@start
        }
        arrived(there, open, renew)
    }

    fun password(word: String) = signIn { Shell.open(it, signer, password = word) }
    fun file(key: KeyFile) = signIn { Shell.open(it, null, file = key) }

    /** After this phone's key was put there by hand. */
    fun again() = signIn { Shell.open(it, signer) }

    private fun signIn(open: suspend (Spot) -> Shell) {
        val who = shown.value as? Join.Who ?: return
        start(who.copy(problem = null, busy = true)) {
            val shell = try {
                open(who.spot)
            } catch (no: Denied) {
                shown.value = who.copy(problem = if (no.step) "second_step" else if (no.password) "denied" else "keys_only", busy = false)
                return@start
            } catch (no: KeyFileTrouble) {
                shown.value = who.copy(problem = "key_file", busy = false)
                return@start
            }
            // From now on without the password, which is kept nowhere.
            if (!cloud.leaveKey(shell, signer)) throw Snag("no_key")
            arrived(who.spot, shell)
        }
    }

    private suspend fun arrived(spot: Spot, open: Shell, renew: Boolean = false) {
        shell = open
        val there = cloud.look(open)
        when {
            there.busy -> follow(spot, there)
            there.ready && !renew -> link(spot, there, emptyList(), made = false)
            there.whyNot() != null -> throw Snag(there.whyNot()!!)
            else -> shown.value = Join.Ready(spot, there)
        }
    }

    /** The owner said yes to what [Join.Ready] or [Join.Broken] shows. */
    fun setUp() {
        val (spot, there) = when (val at = shown.value) {
            is Join.Ready -> at.spot to at.there
            is Join.Broken -> at.spot to at.there
            else -> return
        }
        if (there == null) return go(spot)
        start(Join.Working(spot, there, Stage("send"))) {
            files.put(LEFT, spot, secret = true)
            // The way up is what breaks first on the road. It goes on where it was.
            persist(spot, there) { cloud.begin(it, there) { at -> shown.value = Join.Working(spot, there, at) } }
            follow(spot, there)
        }
    }

    private suspend fun follow(spot: Spot, there: Found) {
        files.put(LEFT, spot, secret = true)
        shown.value = Join.Working(spot, there, Stage("tools"))
        val notes = cloud.follow(there.home, { reach(spot, there) }) { shown.value = Join.Working(spot, there, it) }
        shown.value = Join.Working(spot, there, Stage("start"))
        link(spot, persist(spot, there) { cloud.look(it) }, notes, made = true, had = there.python.isNotEmpty())
    }

    private suspend fun link(spot: Spot, there: Found, notes: List<String>, made: Boolean, had: Boolean = false) {
        if (!there.ready) throw Snag("failed", "Taude isn't installed there.")
        // What it has by now is no sign of an update.
        shown.value = Join.Working(spot, if (had) there else there.copy(python = ""), Stage("start"))
        // One that knows this phone goes on with the same link. It may have been removed there.
        val before = known(spot)
        val again = before?.let { persist(spot, there) { shell -> cloud.door(shell, there.home, there.python, "open", "--id", it.id) } }?.takeIf { "id" in it }
        val told = if (before != null && again != null) JsonObject(again + mapOf("key" to JsonPrimitive(before.key), "level" to JsonPrimitive(before.level)))
        else persist(spot, there) { cloud.door(it, there.home, there.python, "open", "--level", "full", *self().toTypedArray()) }
        val berth = Berth(spot, there.home, there.python, told["port"]?.jsonPrimitive?.intOrNull ?: 0)
        val name = told["computer"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { spot.host }
        val computer = keep(berth, JsonObject(told + ("computer" to JsonPrimitive(name))))
        files.delete(LEFT)
        shell?.close()
        shell = null
        shown.value = Join.Done(computer, notes, made, made && had)
    }

    /** Does [what] again after a broken line. What is asked there may all be asked twice. */
    private suspend fun <T> persist(spot: Spot, there: Found, what: suspend (Shell) -> T): T {
        while (true) {
            try {
                return what(reach(spot, there))
            } catch (_: Cut) {
                delay(500)
            }
        }
    }

    /** A connection that works, however long the phone is without one. */
    private suspend fun reach(spot: Spot, there: Found): Shell {
        var wait = 1_000L
        while (true) {
            shell?.takeIf { it.alive }?.let { return it }
            try {
                return Shell.open(spot, signer).also { shell = it }
            } catch (_: Cut) {
                (shown.value as? Join.Working)?.let { shown.value = it.copy(waiting = true) }
                delay(wait)
                wait = min(wait * 2, 15_000)
            }
        }
    }

    fun back() {
        work?.cancel()
        val spot = when (val at = shown.value) {
            is Join.Knocking -> at.spot
            is Join.Who -> at.spot
            is Join.Ready -> at.spot
            is Join.Broken -> at.spot
            else -> null
        }
        leave()
        shown.value = Join.Where(spot?.shown.orEmpty())
    }

    /** The page was closed. What goes on over there is still followed. */
    fun close() {
        if (shown.value is Join.Working) return
        work?.cancel()
        leave()
        shown.value = Join.Where()
    }

    private fun leave() {
        shell?.close()
        shell = null
    }

    private fun start(at: Join, act: suspend () -> Unit) {
        val before = work
        before?.cancel()
        val spot = when (at) {
            is Join.Knocking -> at.spot
            is Join.Who -> at.spot
            is Join.Working -> at.spot
            else -> return
        }
        shown.value = at
        work = scope.launch(Dispatchers.Default) {
            before?.join()
            try {
                act()
            } catch (gone: CancellationException) {
                throw gone
            } catch (problem: IOException) {
                val there = (shown.value as? Join.Working)?.there ?: (at as? Join.Working)?.there
                leave()
                val (why, said) = when (problem) {
                    is Snag -> problem.why to problem.said
                    is Changed -> "other_machine" to ""
                    is Cut, is NotReached -> "nobody" to ""
                    is Refused -> problem.code to problem.message.orEmpty()
                    else -> "failed" to problem.message.orEmpty()
                }
                // What was begun and can't end is not followed again by itself.
                if (there != null) files.delete(LEFT)
                shown.value = if (at is Join.Knocking && why == "nobody") Join.Where(spot.shown, why, said) else Join.Broken(spot, there, why, said)
            }
        }
    }

    private companion object {
        const val LEFT = "cloud-begun"
    }
}
