// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import android.app.ActivityManager
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.taude.data.Here
import app.taude.data.Mind
import app.taude.data.Minds
import app.taude.data.Model
import app.taude.data.Models
import app.taude.data.Store
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * What this phone can do without any computer: run models that lie on it, and talk to others with a key of
 * one's own. Its parts are made when they are first needed, so whoever only uses a computer pays nothing for them.
 */
class Phone(private val app: Application, store: Store, private val scope: CoroutineScope, inFront: () -> Boolean) : Minds {
    private val net by lazy { freshNet() }

    val network: StateFlow<Net> by lazy { watch() }
    val keys by lazy { Keys(store, net, scope) }

    /** Some makers want to know who downloads. Whoever put in a key for Hugging Face has said so already. */
    val hugging by lazy { Hugging(net) { keys.all.value.firstOrNull { it.house == House.HUGGINGFACE }?.key } }
    val shelf by lazy { Shelf(File(app.noBackupFilesDir, "models"), store, hugging, net, scope, network) }

    /** Looks on the web for the chats here. */
    val web by lazy { Web(store, net) }

    val memory: Long by lazy { ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem }
    val fits by lazy { Fits(memory) }

    private val told by lazy { runCatching { app.assets.open("engine.txt").bufferedReader().readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList()) }

    /** Which engine this app was built with, or null when it was built without one. */
    val engineIs get() = told.firstOrNull().takeIf { engine.able }

    private val made = lazy {
        Engine(
            File(app.applicationInfo.nativeLibraryDir, "libtaude-engine.so"), told.drop(1).toSet(), File(app.noBackupFilesDir, "engine"),
            net, scope, Engine.cores(Engine.speeds()), inFront,
        )
    }
    val engine by made

    /** Reads aloud, once its voice was downloaded. */
    val talker by lazy { Talker(Talker.program(File(app.applicationInfo.nativeLibraryDir)), shelf::voiceFile, scope, Engine.cores(Engine.speeds())) }

    /** The phone needs its memory for something else. */
    fun ease() { if (made.isInitialized()) engine.ease() }

    /** A model comes in, or would if the network were there. */
    fun loads() = shelf.fetches.value.any { !it.paused && it.problem == null }

    override val models: StateFlow<Models> by lazy {
        fun all(own: List<Own>, keys: List<Access>) = Models(own.map(::model) + keys.flatMap { access -> access.models.map { model(access, it) } })
        combine(shelf.own, keys.all, ::all).stateIn(scope, SharingStarted.Eagerly, all(shelf.own.value, keys.all.value))
    }

    private fun model(own: Own) = Model(
        Here.PHONE + own.id, own.name, loaded = true, quant = own.label.ifEmpty { null }, context = contextOf(own).toLong(), sees = own.eyes != null,
        efforts = Engine.efforts(own.head), usual = "off".takeIf { own.head.thinks },
    )

    private fun model(access: Access, known: Known) = Model(
        "${Here.BEHIND}${access.id}::${known.id}", known.name.ifBlank { known.id }, loaded = true, context = known.context, from = access.name, kind = access.kind,
        near = access.near, sees = known.sees != false, efforts = known.efforts, usual = known.usual,
    )

    /** How long a chat with this model may get, in tokens. */
    fun contextOf(own: Own): Int = own.context ?: fits.context(own.size + own.eyesSize, own.head.params.takeIf { it > 0 }, own.head.perToken, own.head.context)

    override fun find(model: String): Mind? = when {
        model.startsWith(Here.PHONE) -> shelf.find(model.removePrefix(Here.PHONE))?.let(::mind)
        model.startsWith(Here.BEHIND) -> {
            val (key, name) = model.removePrefix(Here.BEHIND).let { it.substringBefore("::") to it.substringAfter("::") }
            // A model that is no longer in the company's list may still answer; the company knows best.
            keys.find(key)?.let { access -> mind(access, access.models.firstOrNull { it.id == name } ?: Known(name)) }
        }
        else -> null
    }

    private fun mind(own: Own): Mind {
        val head = own.head
        val context = contextOf(own)
        val detail = own.detail ?: Sight.QUICK
        return Mind(own.name, context.toLong(), Engine.efforts(head), "off".takeIf { head.thinks }, own.eyes != null) { words, effort ->
            flow {
                val seen = words.any { it.pictures.isNotEmpty() }
                val eyes = if (seen) shelf.eyes(own) else null
                emit(Said.Wait(if (engine.busy) "turn" else "start"))
                engine.use(Load(own.id, shelf.file(own), context, eyes, detail), { emit(Said.Wait("start")) }) { wire ->
                    val told = if (seen) withContext(Dispatchers.Default) { words.map { word -> Word(word.role, word.text, word.pictures.map { Sight.fit(it, detail) }) } } else words
                    // The engine can't tell how far it is with a picture, and a number that stands still looks like a fault.
                    val looking = if (words.last().pictures.isNotEmpty()) Said.Wait("look") else if (seen) Said.Wait("read") else null
                    emit(looking ?: Said.Reading(0))
                    wire.ask(told, How(own.id, extra = Engine.extra(head, effort, own.tps))).collect { said ->
                        if (said !is Said.Reading || looking == null) emit(said)
                        // The first words of a model are slower than the rest, so a very short answer says little.
                        if (said is Said.End && said.tps != null && (said.made ?: 0) >= 24) shelf.update(own.id) { it.copy(tps = said.tps) }
                    }
                }
            }
        }
    }

    private fun mind(access: Access, known: Known) = Mind(known.name.ifBlank { known.id }, known.context, known.efforts, known.usual, known.sees != false) { words, effort ->
        keys.wire(access).ask(words, How(known.id, effort, known.efforts, known.most, known.budget, access.house.switch))
    }

    private val asking = Mutex()

    /** Asks the companies again what they have, unless they were asked a short while ago. */
    override suspend fun refresh() {
        if (!asking.tryLock()) return
        try {
            keys.all.value.filter { System.currentTimeMillis() - it.asked > ASK_AGAIN_MS }.forEach { access ->
                // What was there before is still a good answer.
                try { keys.refresh(access.id) } catch (_: IOException) {}
            }
        } finally {
            asking.unlock()
        }
    }

    private fun watch(): StateFlow<Net> {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        fun of(can: NetworkCapabilities?) = when {
            can == null || !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Net.NONE
            can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Net.FREE
            else -> Net.COSTLY
        }
        val now = MutableStateFlow(runCatching { of(manager.getNetworkCapabilities(manager.activeNetwork)) }.getOrDefault(Net.FREE))
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, can: NetworkCapabilities) { now.value = of(can) }
                override fun onLost(network: Network) { now.value = Net.NONE }
            })
        }
        return now
    }

    private companion object {
        const val ASK_AGAIN_MS = 60 * 60_000L
    }
}
