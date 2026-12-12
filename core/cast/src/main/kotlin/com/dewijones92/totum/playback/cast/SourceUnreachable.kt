package com.dewijones92.totum.playback.cast

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

public class SourceUnreachable(public val hostPort: String, public val how: String, cause: Throwable? = null) :
    IOException("its source ($hostPort) could not be reached: $how", cause) {

    public val reason: String get() = message.orEmpty()
}

public object SourceReach {

    private const val MS_PER_SECOND = 1_000

    public const val CONNECT_TIMEOUT_SECONDS: Int = Upstream.TIMEOUT_MS / MS_PER_SECOND

    public fun unreachable(url: String, cause: Throwable): SourceUnreachable? {
        val how = generateSequence(cause) { it.cause }.firstNotNullOfOrNull(::howItFailedToConnect) ?: return null
        return SourceUnreachable(hostPortOf(url), how, cause)
    }

    public fun inChain(cause: Throwable): SourceUnreachable? =
        generateSequence(cause) { it.cause }.filterIsInstance<SourceUnreachable>().firstOrNull()

    private fun howItFailedToConnect(e: Throwable): String? = when {
        e is UnknownHostException -> "the host name was not found"
        e is NoRouteToHostException -> "there is no route to it"
        e is ConnectException -> connectWords(e.message.orEmpty())
        e is SocketTimeoutException && e.message.orEmpty().contains("connect", ignoreCase = true) ->
            "the connection timed out after ${CONNECT_TIMEOUT_SECONDS}s"
        else -> null
    }

    private fun connectWords(message: String): String = when {
        message.contains("refused", ignoreCase = true) -> "the connection was refused"
        message.contains("timed out", ignoreCase = true) -> "the connection timed out"
        message.contains("unreachable", ignoreCase = true) -> "the network is unreachable"
        else -> "the connection failed"
    }

    public fun hostPortOf(url: String): String {
        if (!url.startsWith("http", ignoreCase = true)) return "a local file"
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host ?: return "an unreadable address"
        return if (uri.port > 0) "$host:${uri.port}" else host
    }
}
