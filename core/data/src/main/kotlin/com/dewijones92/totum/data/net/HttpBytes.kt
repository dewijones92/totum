package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A small file whole; null when it does not come or is larger than [atMost] bytes. A cancel ends the wait for it. */
public suspend fun OkHttpClient.fetchBytes(url: HttpUrl, atMost: Long): ByteArray? = runInterruptible(Dispatchers.IO) {
    try {
        newCall(Request.Builder().url(url.value).build()).execute().use { answer ->
            val body = answer.body
            if (answer.isSuccessful && !body.source().request(atMost + 1)) body.bytes() else null
        }
    } catch (_: IOException) {
        null
    }
}
