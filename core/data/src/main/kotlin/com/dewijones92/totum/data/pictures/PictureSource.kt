package com.dewijones92.totum.data.pictures

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

public sealed interface PictureAnswer {
    public class Got(public val bytes: ByteArray) : PictureAnswer

    public data class No(val problem: PictureProblem) : PictureAnswer
}

public fun interface PictureSource {
    public suspend fun fetch(url: String, maxBytes: Long): PictureAnswer
}

public class HttpPictureSource(
    client: () -> OkHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : PictureSource {

    private val client by lazy(client)

    override suspend fun fetch(url: String, maxBytes: Long): PictureAnswer = withContext(io) {
        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response -> read(response, maxBytes) }
        } catch (ignored: IOException) {
            PictureAnswer.No(PictureProblem.LINK)
        } catch (ignored: IllegalArgumentException) {
            PictureAnswer.No(PictureProblem.GONE)
        }
    }

    private fun read(response: Response, maxBytes: Long): PictureAnswer {
        if (response.code == NOT_FOUND || response.code == GONE) return PictureAnswer.No(PictureProblem.GONE)
        if (!response.isSuccessful) return PictureAnswer.No(PictureProblem.REFUSED)
        val body = response.body
        if (body.contentLength() > maxBytes) return PictureAnswer.No(PictureProblem.TOO_BIG)
        val source = body.source()
        if (source.request(maxBytes + 1)) return PictureAnswer.No(PictureProblem.TOO_BIG)
        return PictureAnswer.Got(source.readByteArray())
    }

    private companion object {
        const val NOT_FOUND = 404
        const val GONE = 410
    }
}
