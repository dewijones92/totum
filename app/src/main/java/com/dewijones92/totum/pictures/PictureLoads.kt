package com.dewijones92.totum.pictures

import coil3.EventListener
import coil3.decode.DataSource
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class PictureLoads {
    private val drawn = ConcurrentHashMap<String, AtomicInteger>()
    private val failed = ConcurrentHashMap<String, AtomicInteger>()
    private val again = AtomicInteger()

    val listener: EventListener = object : EventListener() {
        override fun onSuccess(request: ImageRequest, result: SuccessResult) = noteDrawn(result.dataSource)

        override fun onError(request: ImageRequest, result: ErrorResult) = noteFailed(result.throwable)
    }

    fun drawnFromSaved(instead: Boolean) {
        count(drawn, if (instead) "saved copy, network could not give it" else "saved copy")
    }

    fun triedAgain() {
        again.incrementAndGet()
    }

    internal fun noteDrawn(from: DataSource) {
        val name = when (from) {
            DataSource.MEMORY_CACHE, DataSource.MEMORY -> return
            DataSource.DISK -> "disk (cached or saved)"
            DataSource.NETWORK -> "network"
        }
        count(drawn, name)
    }

    internal fun noteFailed(failure: Throwable) = count(failed, causeOf(failure))

    fun summary(): String =
        "from ${words(drawn)}; failed loads: ${words(failed)}; tried again on screen: ${again.get()}"

    fun diagnostics(): Map<String, String> = mapOf("pictures.loads" to summary())

    private fun words(counts: Map<String, AtomicInteger>): String =
        counts.toSortedMap().entries.joinToString { "${it.key}=${it.value.get()}" }.ifEmpty { "none" }

    private fun count(counts: ConcurrentHashMap<String, AtomicInteger>, name: String) {
        counts.getOrPut(name) { AtomicInteger() }.incrementAndGet()
    }
}

internal fun causeOf(failure: Throwable): String = when (failure) {
    is HttpException -> if (failure.response.code == OFFLINE_ANSWER) "offline" else "http ${failure.response.code}"
    is SocketTimeoutException -> "timed out"
    is UnknownHostException -> "no address for the server"
    is IOException -> "connection failed"
    else -> "not a picture"
}

internal fun isGoneForGood(failure: Throwable): Boolean =
    failure is HttpException && (failure.response.code == NOT_FOUND || failure.response.code == GONE)

private const val NOT_FOUND = 404
private const val GONE = 410
private const val OFFLINE_ANSWER = 504
