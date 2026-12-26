// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import app.bleep.line.Line
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Finds a Bleep computer on the same Wi-Fi when its code was typed and not scanned. It only knocks on
 * Bleep's own port; the code decides which of the ones that answer is the right one.
 */
class Neighbours(private val context: Context) {
    suspend fun find(): List<String> = coroutineScope {
        val doors = Semaphore(64)
        val near = homes().flatMap { home -> Line.PORTS.take(1).map { home to it } }
        near.map { (address, port) ->
            async(Dispatchers.IO) { doors.withPermit { if (opens(address, port)) "http://$address:$port" else null } }
        }.awaitAll().filterNotNull()
    }

    private fun opens(address: String, port: Int): Boolean = runCatching {
        Socket().use {
            it.connect(InetSocketAddress(address, port), 700)
            true
        }
    }.getOrDefault(false)

    private fun homes(): List<String> {
        val net = context.getSystemService(ConnectivityManager::class.java)
        val here: LinkProperties = net.getLinkProperties(net.activeNetwork) ?: return emptyList()
        val own = here.linkAddresses.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress } ?: return emptyList()
        val raw = own.address.address
        // The last number only: a home network is rarely wider, and a wide one is not ours to knock on.
        val start = raw.take(3).joinToString(".") { (it.toInt() and 255).toString() }
        val self = raw[3].toInt() and 255
        return (1..254).filter { it != self }.map { "$start.$it" }
    }
}
