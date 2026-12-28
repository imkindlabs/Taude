// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.phone

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** For everything the phone fetches itself: models from Hugging Face, answers from a company or its own engine. */
fun freshNet(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    // A slow phone may think about a long chat for minutes before the first word; whoever waits can stop it.
    .readTimeout(0, TimeUnit.SECONDS)
    .followSslRedirects(false)
    .build()
