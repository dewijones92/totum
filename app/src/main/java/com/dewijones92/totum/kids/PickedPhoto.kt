package com.dewijones92.totum.kids

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.graphics.scale
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun pickedPhoto(resolver: ContentResolver, picked: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, picked)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > LONGEST) decoder.setTargetSampleSize((largest + LONGEST - 1) / LONGEST)
        }
    }.onFailure { Diag.warn(KidsCorner.TAG, "the picked photo could not be read: ${it.javaClass.simpleName}") }
        .getOrNull()
}

fun Bitmap.cutTo(cut: Cut): Bitmap =
    Bitmap.createBitmap(this, cut.left, cut.top, cut.pixels, cut.pixels).scale(FACE_PIXELS, FACE_PIXELS)

internal const val FACE_PIXELS = 320
private const val LONGEST = 1_600
