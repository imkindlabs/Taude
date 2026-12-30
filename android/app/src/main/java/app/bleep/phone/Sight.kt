// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.phone

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * How closely a model on this phone looks at a picture, counted in tokens. The work grows much faster than the
 * picture: a photo in full size keeps a phone busy for minutes, and a small one shows the model nearly as much.
 */
object Sight {
    const val QUICK = 256
    const val CLOSE = 1024
    const val LEAST = 64

    /** Most models make one token of 28 to 48 points each way. */
    private const val SIDE = 56

    /** The size a picture is made smaller to, or null when it is small enough. Not every kind of model keeps to the number of tokens it is told. */
    fun size(width: Int, height: Int, tokens: Int): Pair<Int, Int>? {
        val most = tokens.toLong() * SIDE * SIDE
        val now = width.toLong() * height
        if (now <= most) return null
        val by = sqrt(most.toDouble() / now)
        return (width * by).toInt().coerceAtLeast(1) to (height * by).toInt().coerceAtLeast(1)
    }

    /** The same picture always comes out the same, so the engine knows it again and does not look twice. */
    fun fit(look: Look, tokens: Int): Look {
        val from = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(look.data, 0, look.data.size, from)
        if (from.outWidth <= 0 || from.outHeight <= 0) return look
        val (width, height) = size(from.outWidth, from.outHeight, tokens) ?: return look
        val whole = BitmapFactory.decodeByteArray(look.data, 0, look.data.size) ?: return look
        val small = Bitmap.createScaledBitmap(whole, width, height, true)
        val clear = small.hasAlpha()
        val out = ByteArrayOutputStream()
        small.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, out)
        return Look(if (clear) "image/png" else "image/jpeg", out.toByteArray())
    }
}
