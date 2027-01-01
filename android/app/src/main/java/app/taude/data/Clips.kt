// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import app.taude.line.NotReached
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** This phone's clipboard. Android shows it only to the app that has the screen. */
interface Board {
    /** When the text was copied, without reading it: Android tells the person about every reading. 0 if there is none. */
    val stamp: Long
    /** The app it was copied in marked it as private, as password managers do. */
    val private: Boolean
    /** It came from a computer. */
    val ours: Boolean
    fun read(): String?
    fun write(text: String)
}

class PhoneBoard(private val context: Context) : Board {
    private val manager get() = context.getSystemService(ClipboardManager::class.java)
    override val stamp get() = manager.primaryClipDescription?.timestamp ?: 0
    override val private get() = manager.primaryClipDescription?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
    override val ours get() = manager.primaryClipDescription?.label?.toString() == LABEL
    override fun read() = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    override fun write(text: String) = manager.setPrimaryClip(ClipData.newPlainText(LABEL, text))

    /** Hears of everything that is copied while the app has the screen. */
    fun listen(heard: () -> Unit) = manager.addPrimaryClipChangedListener { heard() }

    private companion object { const val LABEL = "From your computer" }
}

/** What a computer says about its clipboard. [mark] is another number after each copying, or null where that can't be told. */
@Serializable
data class FarClip(val on: Boolean, val mark: Long? = null)

/** What was read there. */
@Serializable
data class FarText(val text: String? = null, val private: Boolean = false, val mark: Long? = null)

/** Takes copied text from one device to the other: when somebody asks for it, and by itself only for those who chose that. */
class Clips(
    private val board: Board,
    private val store: Store,
    private val way: () -> String,
    /** Something new was copied there. */
    private val offer: (Remote) -> Unit,
) {
    /** How both clipboards stood when nothing was left to do. */
    @Serializable
    private data class Seen(val mark: Long?, val stamp: Long)

    private val one = Mutex()
    private fun keep(source: Remote, mark: Long?) = store.put("clip-${source.id}", Seen(mark, board.stamp))

    suspend fun send(source: Remote) = one.withLock { give(source) }
    suspend fun get(source: Remote) = one.withLock { fetch(source) }

    private suspend fun give(source: Remote) {
        if (board.private) throw IOException("The copied text is marked as private and wasn't sent.")
        val text = board.read()
        if (text.isNullOrEmpty()) throw IOException("There is no copied text on this phone.")
        if (text.length > MOST_LETTERS) throw IOException("The copied text is too long.")
        keep(source, source.writeClip(text))
    }

    private suspend fun fetch(source: Remote) {
        val name = source.computer.value.name
        val there = source.readClip()
        if (there.private) throw IOException("The copied text on $name is marked as private and wasn't sent.")
        if (there.text.isNullOrEmpty()) throw IOException("There is no copied text on $name.")
        board.write(there.text)
        keep(source, there.mark)
    }

    /** From now on, and not with what was copied before. */
    fun begin() = store.deleteAll("clip-")

    /**
     * Something may have been copied here or there. Only called while the app has the screen: otherwise it could
     * not see that it writes over something. When there is something new on both sides, the person decides.
     */
    suspend fun look(source: Remote, mark: Long) = one.withLock {
        val way = way()
        if (way == BY_HAND) return@withLock
        val seen = store.get<Seen>("clip-${source.id}") ?: return@withLock keep(source, mark)
        val newThere = mark != seen.mark
        val newHere = board.stamp != 0L && board.stamp != seen.stamp && !board.ours
        try {
            when {
                newThere && (way == ASK || newHere) -> { keep(source, mark); offer(source) }
                newThere -> fetch(source)
                newHere && way == ALONE && !board.private -> give(source)
                newHere -> keep(source, mark)
            }
        } catch (no: NotReached) {
            // Still new when the line is back.
        } catch (no: IOException) {
            // A picture, or something private. Nobody asked for it.
            keep(source, mark)
        }
    }

    companion object {
        const val BY_HAND = "hand"
        const val ASK = "ask"
        const val ALONE = "auto"
        const val MOST_LETTERS = 200_000
    }
}
