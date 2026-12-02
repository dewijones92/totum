package com.dewijones92.totum.phonemedia

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import com.dewijones92.totum.domain.PhoneMediaEntry
import org.json.JSONObject
import java.io.IOException
import java.net.UnknownHostException

internal class PhotoProbe(private val context: Context) {

    suspend fun measure(entry: PhoneMediaEntry): JSONObject {
        val viewer = describe(coil(entry.uri, VIEWER))
        val screen = AndroidScreenPictures(context).forScreen(entry)
        val bounds = screen?.let { file ->
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
        }
        val forScreen = if (screen == null) {
            "NO picture for a screen"
        } else {
            "${bounds?.outWidth}x${bounds?.outHeight} jpeg, ${screen.length()} bytes"
        }
        return JSONObject()
            .put("viewer", viewer)
            .put("platform", platformDecode(entry.uri.toUri()))
            .put("screen", forScreen)
    }

    suspend fun coil(data: Any, size: Size): ImageResult = SingletonImageLoader.get(context)
        .execute(ImageRequest.Builder(context).data(data).size(size).build())

    suspend fun coil(data: Any, side: Int): ImageResult = coil(data, Size(side, side))

    fun describe(result: ImageResult): String = when {
        result is SuccessResult ->
            "${result.image.width}x${result.image.height} ${result.image.javaClass.simpleName}"
        result is ErrorResult && result.throwable is UnknownHostException ->
            "none: MediaStore made no thumbnail, so Coil fell through to the network"
        result is ErrorResult -> "NOTHING: ${result.throwable.javaClass.simpleName} ${result.throwable.message}"
        else -> "NOTHING"
    }

    private fun platformDecode(uri: Uri): String = try {
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, uri))
        val animated = if (drawable is AnimatedImageDrawable) " animated" else ""
        "${drawable.intrinsicWidth}x${drawable.intrinsicHeight}$animated"
    } catch (failure: IOException) {
        "NOTHING: ${failure.javaClass.simpleName} ${failure.message}"
    }

    private companion object {
        val VIEWER = Size(1080, 2000)
    }
}
