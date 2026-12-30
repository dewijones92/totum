package com.dewijones92.totum.common

import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import kotlin.coroutines.CoroutineContext
import kotlin.math.min
import kotlin.math.pow

public data class SlowDown(val untilMs: Long, val reason: String, val sinceMs: Long)

public class PoliteGate(
    public val maxInFlight: Int = DEFAULT_IN_FLIGHT,
    private val perSecond: Double = DEFAULT_PER_SECOND,
    private val burst: Int = DEFAULT_BURST,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val jitter: () -> Double = Math::random,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val permits = Semaphore(maxInFlight)
    private val bucket = Any()
    private var tokens = burst.toDouble()
    private var refilledAt = now()
    private var level = 0
    private var waitsSinceLog = 0
    private var waitedSinceLogMs = 0L
    private var loggedAt = 0L
    private var slowSlotsSinceLog = 0
    private var slowSlotLoggedAt = Long.MIN_VALUE / 2
    private val holders = Holders()
    private val waiting = WaitLine()
    private val slowing = MutableStateFlow<SlowDown?>(null)
    public val slowDown: StateFlow<SlowDown?> = slowing.asStateFlow()
    private val refusing = MutableStateFlow<Long?>(null)

    /** When YouTube last said "slow down". It stays when YouTube serves again, which can be within the same call. */
    public val refusedAt: StateFlow<Long?> = refusing.asStateFlow()

    public val inFlight: Int get() = maxInFlight - permits.availablePermits()

    private val backgroundCap = (maxInFlight / 2).coerceAtLeast(1)
    private val tapReserve = min(TAP_RESERVE, burst - 1).coerceAtLeast(0)
    private var heldForTapsSinceLog = 0
    private var heldForTapsTotal = 0
    public val queued: Int get() = waiting.size

    public fun <T> pass(what: String, block: () -> T): T {
        val queuedAt = now()
        val lane = laneNow()
        val ticket = waiting.join(lane, what, permits)
        try {
            val started = System.nanoTime()
            var noted = false
            while (!waiting.take(ticket, permits, backgroundCap)) {
                if (Thread.interrupted()) throw InterruptedException("$what was interrupted waiting for the gate")
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(SLOT_POLL_MS))
                val waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                if (!noted && waitedMs >= SLOW_SLOT_MS) {
                    noted = true
                    noteSlowSlot(what, waitedMs)
                }
            }
        } finally {
            waiting.leave(ticket)
        }
        val held = holders.hold(what, now())
        try {
            val slotMs = now() - queuedAt
            val waitedMs = waitOut(what, lane) { sleep(it) }
            noteWait(what, slotMs, waitedMs)
            return block()
        } finally {
            holders.release(held)
            waiting.released(ticket)
            permits.release()
        }
    }

    public suspend fun <T> passing(what: String, block: suspend () -> T): T {
        val queuedAt = now()
        val lane = laneNow()
        val ticket = waiting.join(lane, what, permits)
        try {
            var noted = false
            while (!waiting.take(ticket, permits, backgroundCap)) {
                pause(SLOT_POLL_MS)
                if (!noted && now() - queuedAt >= SLOW_SLOT_MS) {
                    noted = true
                    noteSlowSlot(what, now() - queuedAt)
                }
            }
        } finally {
            waiting.leave(ticket)
        }
        val held = holders.hold(what, now())
        try {
            val slotMs = now() - queuedAt
            val waitedMs = waitOutSuspending(what, lane)
            noteWait(what, slotMs, waitedMs)
            return block()
        } finally {
            holders.release(held)
            waiting.released(ticket)
            permits.release()
        }
    }

    private fun noteSlowSlot(what: String, waitedMs: Long) {
        val at = now()
        val line = synchronized(bucket) {
            slowSlotsSinceLog++
            if (at - slowSlotLoggedAt < SLOW_SLOT_LOG_EVERY_MS) return
            val unlogged = slowSlotsSinceLog - 1
            slowSlotsSinceLog = 0
            slowSlotLoggedAt = at
            "$what has waited ${waitedMs}ms for a slot; $inFlight of $maxInFlight in flight " +
                "${holders.describe(at)}; $queued queued" +
                if (unlogged > 0) " ($unlogged more slow wait(s) since the last line)" else ""
        }
        Vitals.add("polite.slowSlots")
        Diag.warn("polite", line)
    }

    public fun tooManyRequests(what: String, retryAfterMs: Long?) {
        val (waitMs, until, renewal) = synchronized(bucket) {
            val at = now()
            refusing.value = at
            val previous = slowing.value
            val current = previous?.takeIf { it.untilMs > at }
            if (current == null) level = min(level + 1, MAX_LEVEL)
            val backOff = min(BASE_BACK_OFF_MS * 2.0.pow(level - 1), MAX_BACK_OFF_MS.toDouble())
            val wait = maxOf((backOff * (1 + JITTER * (2 * jitter() - 1))).toLong(), retryAfterMs ?: 0)
            val until = maxOf(current?.untilMs ?: 0, at + wait)
            slowing.value = SlowDown(until, "HTTP 429 on $what", sinceMs = current?.sinceMs ?: at)
            Triple(wait, until, renewalOf(previous, current, at))
        }
        Vitals.add("polite.tooManyRequests")
        Diag.warn(
            "polite",
            "YouTube said slow down (429) on $what; every YouTube call waits until ${until - now()}ms from now " +
                "(level $level, this answer alone ${waitMs}ms" +
                "${retryAfterMs?.let { ", Retry-After ${it}ms" }.orEmpty()}); $renewal",
        )
    }

    private fun renewalOf(previous: SlowDown?, current: SlowDown?, at: Long): String {
        val now = Breadcrumbs.formatTime(at)
        return when {
            current != null ->
                "renewed before expiry: same problem (the slow-down since ${Breadcrumbs.formatTime(current.sinceMs)} " +
                    "was due to end at ${Breadcrumbs.formatTime(current.untilMs)}, after now $now)"
            previous != null ->
                "renewed after expiry: new problem (the last slow-down ended at " +
                    "${Breadcrumbs.formatTime(previous.untilMs)}, at or before now $now)"
            else -> "a new problem: no slow-down before it"
        }
    }

    public fun served() {
        val current = slowing.value ?: return
        if (now() < current.untilMs) return
        synchronized(bucket) { level = 0 }
        slowing.value = null
        Diag.log("polite", "YouTube is serving again after a slow-down; back-off reset")
    }

    public fun diagnostics(): Map<String, String> = mapOf(
        "polite.inFlight" to "$inFlight of $maxInFlight",
        "polite.queued" to queued.toString(),
        "polite.level" to synchronized(bucket) { level }.toString(),
        "polite.waitsNotYetLogged" to synchronized(bucket) { "$waitsSinceLog call(s), ${waitedSinceLogMs}ms" },
        "polite.backgroundHeldForTaps" to synchronized(bucket) { heldForTapsTotal }.toString(),
    )

    private inline fun waitOut(what: String, lane: Lane, wait: (Long) -> Unit): Long {
        var waited = 0L
        var held = false
        while (true) {
            val ms = nextWait(what, lane, held) { held = true }
            if (ms == 0L) return waited
            wait(ms)
            waited += ms
        }
    }

    private suspend fun waitOutSuspending(what: String, lane: Lane): Long {
        var waited = 0L
        var held = false
        while (true) {
            val ms = nextWait(what, lane, held) { held = true }
            if (ms == 0L) return waited
            pause(ms)
            waited += ms
        }
    }

    private fun nextWait(what: String, lane: Lane, alreadyCounted: Boolean, counted: () -> Unit): Long =
        synchronized(bucket) {
            val at = now()
            slowing.value?.untilMs?.let { until ->
                if (until > at) {
                    Diag.log("polite", "$what held ${until - at}ms: YouTube asked us to slow down")
                    return until - at
                }
            }
            tokens = min(burst.toDouble(), tokens + (at - refilledAt) / MILLIS_PER_SECOND * perSecond)
            refilledAt = at
            val needed = if (lane == Lane.BACKGROUND) 1 + tapReserve else 1
            if (tokens >= needed) {
                tokens -= 1
                return 0L
            }
            if (needed > 1 && tokens >= 1 && !alreadyCounted) {
                counted()
                heldForTapsSinceLog++
                heldForTapsTotal++
                Vitals.add("polite.backgroundHeldForTaps")
            }
            ((needed - tokens) / perSecond * MILLIS_PER_SECOND).toLong().coerceAtLeast(1)
        }

    private fun noteWait(what: String, slotMs: Long, rateMs: Long) {
        Vitals.add("polite.calls")
        if (slotMs + rateMs == 0L) return
        Vitals.add("polite.waitedMs", slotMs + rateMs)
        val summary = synchronized(bucket) {
            waitsSinceLog++
            waitedSinceLogMs += slotMs + rateMs
            if (now() - loggedAt < SUMMARY_EVERY_MS) return
            val line = "$waitsSinceLog call(s) waited ${waitedSinceLogMs}ms in all for the gate " +
                "($maxInFlight at once, $perSecond/s); latest $what: ${slotMs}ms for a slot, ${rateMs}ms for the rate" +
                if (heldForTapsSinceLog > 0) {
                    "; $heldForTapsSinceLog background call(s) were held so $tapReserve token(s) stayed free for taps"
                } else {
                    ""
                }
            waitsSinceLog = 0
            waitedSinceLogMs = 0
            heldForTapsSinceLog = 0
            loggedAt = now()
            line
        }
        Diag.log("polite", summary)
    }

    public companion object {
        private val INTERACTIVE = ThreadLocal<Boolean>()

        public fun interactive(): CoroutineContext.Element = INTERACTIVE.asContextElement(true)

        private val BACKGROUND = ThreadLocal<Boolean>()

        public fun background(): CoroutineContext.Element = BACKGROUND.asContextElement(true)

        public fun onBackgroundLane(): Boolean = laneNow() == Lane.BACKGROUND

        private fun laneNow(): Lane = when {
            INTERACTIVE.get() == true -> Lane.INTERACTIVE
            BACKGROUND.get() == true -> Lane.BACKGROUND
            else -> Lane.NORMAL
        }

        public const val DEFAULT_IN_FLIGHT: Int = 4
        public const val DEFAULT_PER_SECOND: Double = 2.0
        public const val DEFAULT_BURST: Int = 10
        private const val TAP_RESERVE = 3
        private const val BASE_BACK_OFF_MS = 30_000.0
        private const val MAX_BACK_OFF_MS = 600_000L
        private const val MAX_LEVEL = 10
        private const val JITTER = 0.2
        private const val MILLIS_PER_SECOND = 1000.0
        private const val SUMMARY_EVERY_MS = 60_000L
        private const val SLOT_POLL_MS = 25L
        private const val SLOW_SLOT_MS = 2_000L
        private const val SLOW_SLOT_LOG_EVERY_MS = 5_000L
    }
}

private class Holders {
    private val next = AtomicLong()
    private val held = ConcurrentHashMap<Long, Pair<String, Long>>()

    fun hold(what: String, at: Long): Long = next.incrementAndGet().also { held[it] = what to at }

    fun release(token: Long) {
        held.remove(token)
    }

    fun describe(at: Long): String =
        held.values.sortedBy { it.second }.joinToString(
            prefix = "[",
            postfix = "]"
        ) { (what, since) -> "$what for ${at - since}ms" }
}

private enum class Lane { INTERACTIVE, NORMAL, BACKGROUND }

private class WaitLine {
    private val next = AtomicLong()
    private val line = ConcurrentSkipListSet<Ticket>()
    private val backgroundHeld = java.util.concurrent.atomic.AtomicInteger()
    val size: Int get() = line.size

    fun join(lane: Lane, what: String, permits: Semaphore): Ticket {
        val ticket = Ticket(lane, next.incrementAndGet())
        line.add(ticket)
        if (lane != Lane.BACKGROUND && permits.availablePermits() == 0) {
            val behind = line.count { it.lane > lane }
            if (behind > 0) {
                Diag.log(
                    "polite",
                    "$what is ${if (lane == Lane.INTERACTIVE) "a play someone is waiting for" else "not background"}" +
                        ": " +
                        "it goes ahead of $behind queued call(s) of a lower lane",
                )
            }
        }
        return ticket
    }

    fun take(ticket: Ticket, permits: Semaphore, backgroundCap: Int): Boolean {
        if (line.firstOrNull() != ticket) return false
        if (ticket.lane == Lane.BACKGROUND) {
            if (backgroundHeld.get() >= backgroundCap || !permits.tryAcquire()) return false
            backgroundHeld.incrementAndGet()
            ticket.holdsBackground = true
            return true
        }
        return permits.tryAcquire()
    }

    fun leave(ticket: Ticket) {
        line.remove(ticket)
    }

    fun released(ticket: Ticket) {
        if (ticket.holdsBackground) backgroundHeld.decrementAndGet()
    }

    data class Ticket(val lane: Lane, val seq: Long) : Comparable<Ticket> {
        @Volatile
        var holdsBackground: Boolean = false

        override fun compareTo(other: Ticket): Int = compareValuesBy(this, other, { it.lane }, { it.seq })
    }
}
