package com.dewijones92.totum.playback.cast.tv.dlna

import java.util.concurrent.ConcurrentHashMap

internal class Questions(private val clock: () -> Long) {
    private class Withdrawn(val askedAtMs: Long, val atMs: Long)

    private val quietUntilMs = ConcurrentHashMap<String, Long>()
    private val withdrawn = ConcurrentHashMap<String, Withdrawn>()

    fun mayAsk(address: String): Boolean {
        val now = clock()
        val isQuiet = now < (quietUntilMs[address] ?: Long.MIN_VALUE)
        return !isQuiet && now - (askedAtMs(address) ?: now) < ASKS_MS
    }

    fun askedAtMs(address: String): Long? = withdrawn[address]?.takeUnless { it.isLongAgo() }?.askedAtMs

    fun withdraw(address: String, askedAtMs: Long) {
        withdrawn.values.removeAll { it.isLongAgo() }
        withdrawn[address] = Withdrawn(askedAtMs, clock())
    }

    fun refuse(address: String) {
        val now = clock()
        quietUntilMs.values.removeAll { it <= now }
        quietUntilMs[address] = now + QUIET_MS
        withdrawn.remove(address)
    }

    fun forget(address: String) {
        quietUntilMs.remove(address)
        withdrawn.remove(address)
    }

    private fun Withdrawn.isLongAgo() = clock() - atMs >= QUIET_MS

    companion object {
        const val ASKS_MS = 120_000L
        const val QUIET_MS = 120_000L
    }
}
