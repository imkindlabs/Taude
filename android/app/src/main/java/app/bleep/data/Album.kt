// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.data

import androidx.compose.runtime.Immutable
import app.bleep.phone.Look
import app.bleep.phone.Shape
import app.bleep.phone.Wish
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A picture that was made with a key of this phone's own. The phone is the only place that has it. */
@Immutable
@Serializable
data class Shot(val id: String, val words: String, val model: String, val by: String, val wide: Int, val tall: Int, val at: Long)

/** One on its way, or one that went wrong and can be tried again. */
@Immutable
data class Making(val id: String, val words: String, val shape: Shape, val from: Look?, val access: String, val model: String, val name: String, val by: String, val at: Long, val problem: String? = null)

/** The pictures this phone had made, and the ones being made. */
class Album(
    private val store: Store,
    private val folder: File,
    private val scope: CoroutineScope,
    /** Has one made by whoever stands behind the key with this name. */
    private val paint: suspend (access: String, wish: Wish) -> ByteArray,
    /** Its width and height, or null when it is no picture. */
    private val measure: (ByteArray) -> Pair<Int, Int>?,
) {
    private val shown = MutableStateFlow(store.get<List<Shot>>(FILE) ?: emptyList())
    val all = shown.asStateFlow()
    private val under = MutableStateFlow<List<Making>>(emptyList())
    val making = under.asStateFlow()
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    val busy get() = under.value.any { it.problem == null }

    fun make(access: String, by: String, model: String, name: String, words: String, shape: Shape, from: Look? = null) =
        begin(Making(UUID.randomUUID().toString(), words, shape, from, access, model, name, by, System.currentTimeMillis()))

    fun again(id: String) {
        val one = under.value.firstOrNull { it.id == id && it.problem != null } ?: return
        under.update { all -> all - one }
        begin(one.copy(problem = null, at = System.currentTimeMillis()))
    }

    private fun begin(one: Making) {
        under.update { listOf(one) + it }
        val job = scope.launch {
            try {
                val raw = paint(one.access, Wish(one.model, one.words, one.shape, one.from))
                val (wide, tall) = withContext(Dispatchers.Default) { measure(raw) } ?: throw IOException("${one.by} answered with something that is no picture.")
                val shot = Shot(one.id, one.words, one.name, one.by, wide, tall, System.currentTimeMillis())
                withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    File(folder, one.id).writeBytes(raw)
                    shown.update { listOf(shot) + it }
                    store.put(FILE, shown.value)
                }
                under.update { all -> all.filter { it.id != one.id } }
            } catch (gone: CancellationException) {
                under.update { all -> all.filter { it.id != one.id } }
                throw gone
            } catch (no: IOException) {
                under.update { all -> all.map { if (it.id == one.id) it.copy(problem = no.message ?: "That didn't work.") else it } }
            }
        }
        jobs[one.id] = job
        job.invokeOnCompletion { jobs.remove(one.id) }
    }

    /** Stops one that is being made, or clears away one that went wrong. */
    fun drop(id: String) {
        jobs[id]?.cancel()
        under.update { all -> all.filter { it.id != id } }
    }

    fun delete(id: String) {
        shown.update { all -> all.filter { it.id != id } }
        scope.launch(Dispatchers.IO) {
            File(folder, id).delete()
            store.put(FILE, shown.value)
        }
    }

    fun read(src: String): ByteArray {
        val id = src.removePrefix(MARK)
        if (shown.value.none { it.id == id }) throw IOException("This picture is no longer there.")
        return File(folder, id).readBytes()
    }

    companion object {
        private const val FILE = "album"
        const val MARK = "made:"

        fun has(src: String) = src.startsWith(MARK)
    }
}
