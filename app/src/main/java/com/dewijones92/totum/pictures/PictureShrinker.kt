package com.dewijones92.totum.pictures

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream

internal fun pictureReadyToSave(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (minOf(bounds.outWidth, bounds.outHeight) <= 0) return null
    if (longest <= MOST_PIXELS && bytes.size <= BIG_BYTES) return bytes
    return smaller(bytes, longest)?.takeIf { it.size < bytes.size } ?: bytes
}

private fun smaller(bytes: ByteArray, longest: Int): ByteArray? {
    var sample = 1
    while (longest / (sample * 2) >= MOST_PIXELS) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    val factor = MOST_PIXELS.toFloat() / maxOf(decoded.width, decoded.height)
    val fitted = if (factor >= 1f) {
        decoded
    } else {
        decoded.scale(
            (decoded.width * factor).toInt().coerceAtLeast(1),
            (decoded.height * factor).toInt().coerceAtLeast(1),
        )
    }
    return ByteArrayOutputStream().use { out ->
        fitted.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        out.toByteArray()
    }
}

private const val MOST_PIXELS = 1_280
private const val BIG_BYTES = 400 * 1024
private const val JPEG_QUALITY = 85
