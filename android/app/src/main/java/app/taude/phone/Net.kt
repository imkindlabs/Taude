// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.phone

import app.taude.line.await
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** For everything the phone fetches itself: models from Hugging Face, answers from a company or its own engine. */
fun freshNet(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    // A slow phone may think about a long chat for minutes before the first word; whoever waits can stop it.
    .readTimeout(0, TimeUnit.SECONDS)
    .followSslRedirects(false)
    .build()

/** Asks, and lets [use] read the answer. A read that waits for the next bytes ends as soon as nobody wants them any more. */
suspend fun <T> OkHttpClient.open(request: Request, use: suspend (Response) -> T): T = coroutineScope {
    val call = newCall(request)
    val guard = launch(Dispatchers.Default) { try { awaitCancellation() } finally { call.cancel() } }
    try {
        call.await().use { use(it) }
    } finally {
        guard.cancel()
    }
}
