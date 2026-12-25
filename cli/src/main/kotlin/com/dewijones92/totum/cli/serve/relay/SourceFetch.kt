package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.cli.serve.NotOutside
import com.dewijones92.totum.cli.serve.isOutside
import com.dewijones92.totum.cli.serve.outsideOnly
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

internal class AtHome(cause: NotOutside) : IOException("the address is on the home network", cause)

/** Asks a sound's own address as the player on the Pi would: with that player's headers, and as many redirects. */
internal class SourceFetch(
    mayReach: (InetAddress) -> Boolean = ::isOutside,
    readTimeoutMs: Long = READ_TIMEOUT_MS,
    client: OkHttpClient = OkHttpClient(),
) {
    private val http = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .build()
        .outsideOnly(mayReach)

    fun get(url: String, range: String?, asked: (String) -> String?): SourceAnswer {
        var request = Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            PLAYER_HEADERS.forEach { name -> asked(name)?.let { header(name, it) } }
            range?.let { header("Range", it) }
        }.build()
        repeat(REDIRECTS + 1) { redirects ->
            val response = send(request, redirects)
            if (response.code !in REDIRECTING) return SourceAnswer(response)
            val next = response.header("Location")?.let(request.url::resolve)
            response.close()
            request = request.newBuilder().url(next ?: throw IOException("it redirects to no web address")).build()
        }
        throw IOException("it redirects more than $REDIRECTS times")
    }

    private fun send(request: Request, redirects: Int): Response = try {
        http.newCall(request).execute()
    } catch (e: NotOutside) {
        throw if (redirects == 0) AtHome(e) else SourceRefused(FORBIDDEN)
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val READ_TIMEOUT_MS = 20_000L
        const val REDIRECTS = 8
        const val FORBIDDEN = 403
        val REDIRECTING = setOf(301, 302, 303, 307, 308)
        val PLAYER_HEADERS = listOf("user-agent", "accept", "icy-metadata")
    }
}
