// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.nav

import kotlinx.serialization.Serializable

/** Somewhere in the app that back and forward can return to. Sheets, menus and search are not places. */
@Serializable
data class Place(val tab: String, val kind: String = START, val id: String = "", val title: String = "") {
    companion object {
        const val START = "start"
        const val CHAT = "chat"
        const val PROJECT = "project"
        const val SETTINGS = "settings"

        /** A chat that is written down nowhere, before it begins. */
        const val PRIVATE = "private"
        fun isPrivate(id: String) = id == PRIVATE || id.startsWith("$PRIVATE-")

        /** What the id of a chat begins with that lives on this phone and on no computer. */
        const val HERE = "here-"
        fun isHere(id: String) = id.startsWith(HERE) || id.startsWith("$PRIVATE-$HERE")
    }

    val private get() = isPrivate(id)

    /** Something that is on one computer and on no other. */
    val far get() = (kind == CHAT || kind == PROJECT) && id.isNotEmpty() && id != PRIVATE && !isHere(id)

    fun sameAs(other: Place) = tab == other.tab && kind == other.kind && id == other.id
}

/**
 * Where the person has been, like the two arrows of a browser and of the desktop app. The phone's back
 * gesture and the back arrow both go through [back], so they never disagree.
 */
@Serializable
data class Places(val list: List<Place>, val at: Int = 0) {
    val now get() = list[at]
    val canGoBack get() = at > 0
    val canGoForward get() = at < list.lastIndex
    /** Nearest first, for the list that opens when an arrow is held. */
    val behind get() = list.subList(0, at).asReversed()
    val ahead get() = list.subList(at + 1, list.size)

    /** Going somewhere new forgets what lay ahead. Going where one already is changes nothing. */
    fun go(place: Place): Places {
        if (now.sameAs(place)) return replace(place)
        val kept = (list.subList(0, at + 1) + place).takeLast(MOST)
        return Places(kept, kept.lastIndex)
    }

    fun back(steps: Int = 1) = copy(at = (at - steps).coerceAtLeast(0))
    fun forward(steps: Int = 1) = copy(at = (at + steps).coerceAtMost(list.lastIndex))

    /** The same place under a new name or id, such as a new chat that got one. */
    fun replace(place: Place) = copy(list = list.toMutableList().also { it[at] = place })

    fun rename(id: String, title: String) =
        if (list.none { it.id == id && it.title != title }) this
        else copy(list = list.map { if (it.id == id) it.copy(title = title) else it })

    /** A deleted chat or project must not be found again with an arrow. */
    fun forget(id: String) = without { it.id == id && id.isNotEmpty() }

    /** With another computer: the same tab, and nothing behind it that is only on the last one. */
    fun leave(): Places = without { it.far }.let { if (now.far) it.go(Place(now.tab)) else it }

    private fun without(gone: (Place) -> Boolean): Places {
        val kept = ArrayList<Place>()
        var here = 0
        list.forEachIndexed { i, place ->
            // Two equal neighbours are one stop.
            if (!gone(place) && kept.lastOrNull()?.sameAs(place) != true) kept += place
            if (i == at) here = kept.lastIndex
        }
        if (kept.isEmpty()) kept += Place(now.tab)
        return Places(kept, here.coerceIn(0, kept.lastIndex))
    }

    /** What may be written down: a private chat is not even remembered as a place. */
    fun kept(): Places = list.filter { it.private }.fold(this) { all, place -> all.forget(place.id) }

    companion object {
        const val MOST = 60
        fun start(tab: String) = Places(listOf(Place(tab)))
    }
}
