// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.data

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

/** Where chats live: on a linked computer ([Remote]) or on this phone ([Here]). */
interface Source {
    val key: String
    val home: StateFlow<Home>
    val reach: StateFlow<Reach>
    val models: StateFlow<Models>
    val mayWrite: Boolean
    val mayAll: Boolean

    fun talk(thread: String): StateFlow<Talk>

    /** Both run for as long as someone looks, and are cancelled when nobody does. */
    suspend fun watchHome()
    suspend fun watchTalk(thread: String)

    suspend fun refreshModels(): Models
    suspend fun send(turn: Turn): Started
    suspend fun retry(thread: String, question: String, run: String, model: String?, effort: String?): Started
    suspend fun stop(thread: String, run: String)
    suspend fun answer(ask: String, allow: Boolean)
    suspend fun sendNow(thread: String, ids: List<String>?)
    suspend fun takeBack(thread: String, item: String): Turn
    suspend fun change(thread: String, to: JsonObject)
    suspend fun delete(thread: String)
    suspend fun older(thread: String)
    suspend fun whole(thread: String, message: String, step: String): WholeStep
    suspend fun search(words: String): List<Found>

    /** A new chat that begins like this one, up to [message]. */
    suspend fun fork(thread: String, message: String): Forked

    /** A private chat that is wanted after all goes on as a normal one, under a new id. */
    suspend fun keep(thread: String): Forked

    /** Pins the answer to [message]. */
    suspend fun pin(thread: String, message: String, on: Boolean)

    /** What a chat changed since [message]. Nothing happens to it here. */
    suspend fun lookBack(thread: String, message: String): LookedBack

    /** Puts the files back to before [message], or forward again to before that was done. */
    suspend fun rewindFiles(thread: String, message: String? = null, undoTurn: String? = null): LookedBack

    /** The chats that were put away. */
    suspend fun archived(): List<Row>
    suspend fun picture(src: String): ByteArray
}
