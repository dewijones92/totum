package com.dewijones92.totum.diagnostics

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A clock that only moves when something waits or a request takes time, so hours of retrying take a moment. */
internal class TestClock {
    private val ms = AtomicLong(System.currentTimeMillis())
    val pauses = CopyOnWriteArrayList<Long>()

    fun now(): Long = ms.get()

    fun pass(forMs: Long) {
        ms.addAndGet(forMs)
    }

    suspend fun pause(forMs: Long) {
        pauses += forMs
        pass(forMs)
    }
}

internal enum class Fate { ARRIVES, CUT, REPLY_LOST }

/** The phone's link: how fast it is, and what becomes of each request. It sits in front of the real HTTP client. */
internal class LinkStandIn(private val clock: TestClock) : Interceptor {
    @Volatile var bytesPerSecond = 5_000_000L

    /** Asked once per request with its number, from 1, and its size. */
    @Volatile var fate: (number: Int, bytes: Long) -> Fate = { _, _ -> Fate.ARRIVES }

    val bytesTried = AtomicLong()
    private val requests = AtomicInteger()

    fun fates(vararg first: Fate) {
        val from = requests.get()
        fate = { number, _ -> first.getOrElse(number - from - 1) { Fate.ARRIVES } }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val bytes = chain.request().body?.contentLength() ?: 0
        val becomes = fate(requests.incrementAndGet(), bytes)
        val takesMs = LATENCY_MS + bytes * 1000 / bytesPerSecond
        val allowedMs = TimeUnit.NANOSECONDS.toMillis(chain.call().timeout().timeoutNanos())
        if (takesMs > allowedMs) {
            clock.pass(allowedMs)
            throw InterruptedIOException("timeout")
        }
        bytesTried.addAndGet(bytes)
        if (becomes == Fate.CUT) {
            clock.pass(takesMs / 2)
            throw IOException("the link dropped on the way there")
        }
        clock.pass(takesMs)
        val response = chain.proceed(chain.request())
        if (becomes == Fate.REPLY_LOST) {
            response.close()
            throw IOException("the link dropped on the way back")
        }
        return response
    }

    private companion object {
        const val LATENCY_MS = 100L
    }
}
