package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpDoor
import java.net.InetAddress

public class TvDoor(
    private val atOnce: Double = AT_ONCE,
    private val perSecond: Double = PER_SECOND,
    private val clock: () -> Long = System::currentTimeMillis,
) : HttpDoor {
    private class Caller(var left: Double, var atMs: Long)

    private val callers = object : LinkedHashMap<InetAddress, Caller>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<InetAddress, Caller>?): Boolean =
            size > MOST_CALLERS
    }
    private var inside = 0
    private var refused = 0L

    @Synchronized
    override fun enter(from: InetAddress): Boolean {
        val why = when {
            !isLocal(from) -> "not on the local network"
            inside >= MOST_INSIDE -> "$inside are being answered already"
            !hasOneLeft(from) -> "it asks too often"
            else -> null
        }
        if (why == null) {
            inside++
        } else if (refused++ % LOG_EVERY == 0L) {
            Diag.warn(TAG, "dewidebug ${from.hostAddress} not let in: $why (refused so far: $refused)")
        }
        return why == null
    }

    @Synchronized
    override fun left() {
        inside--
    }

    private fun hasOneLeft(from: InetAddress): Boolean {
        val now = clock()
        val caller = callers.getOrPut(from) { Caller(atOnce, now) }
        caller.left = (caller.left + (now - caller.atMs) * perSecond / MS_PER_S).coerceAtMost(atOnce)
        caller.atMs = now
        if (caller.left < 1) return false
        caller.left--
        return true
    }

    internal companion object {
        private const val TAG = "tv-receiver"
        const val MOST_INSIDE = 8
        private const val MOST_CALLERS = 64
        private const val LOG_EVERY = 100L
        const val AT_ONCE = 20.0
        private const val PER_SECOND = 5.0
        private const val MS_PER_S = 1_000.0

        fun isLocal(address: InetAddress): Boolean =
            address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress
    }
}
