package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.IOException

/** What is made in [PiecesOnDemand]. [askedFor] is called with the lock held, the rest without it. */
internal interface MadeInPieces {
    /** How many there are, or as many as you like while that is not known. */
    val pieces: Int

    /** Where a piece lies in what is made. */
    fun placeUs(piece: Int): Long

    /** A run begins here because a device asked for it. Says where that is in the source. */
    fun askedFor(piece: Int): Long
    fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun)
    fun pastTheEnd(piece: Int, last: Int): ByteArray
}

internal interface PieceRun {
    fun stale(): Boolean
    fun waitWhileAhead(piece: Int)
    fun publish(piece: Int, bytes: ByteArray, whenTaken: () -> Unit = {})
    fun ended(whenTaken: () -> Unit = {})
}

/**
 * Numbered pieces, made on a thread of their own from the one that is asked for. It keeps [ahead] pieces ahead of the
 * device and then waits. A piece from somewhere else begins a new run there. With nobody asking for [idleMs] the run
 * ends, and the next piece that is missing begins another.
 */
internal class PiecesOnDemand(
    private val what: String,
    private val label: String,
    private val making: MadeInPieces,
    keep: SegmentKeep? = null,
    private val ahead: Int = AHEAD,
    private val keepBehind: Int = KEEP_BEHIND,
    private val waitMs: Long = WAIT_MS,
    private val idleMs: Long = Long.MAX_VALUE,
) {
    private val name = "$what $label"
    private val store = MadeSegments(name, keep)
    private val lock = Object()
    private val earlyEnds = EarlyEnds()
    private var lastReal = Int.MAX_VALUE
    private var producer: Thread? = null
    private var producingFrom = -1
    private var produced = -1
    private var wantedUpTo = 0
    private var closed = false
    private var renewals = 0
    private var failure: Throwable? = null
    private var lastAsked = -1
    private var lastAskedAt = System.nanoTime()

    @Volatile
    private var generation: Any? = null

    fun get(n: Int): ByteArray = synchronized(lock) {
        val askedAt = System.nanoTime()
        lastAskedAt = askedAt
        wantedUpTo = maxOf(wantedUpTo, n + ahead)
        val before = lastAsked
        lastAsked = n
        val jumped = before >= 0 && n !in (before - 1)..(before + SEQUENTIAL_SLACK)
        val already = store.get(n)
        val bytes = when {
            already != null -> already
            n > lastReal -> making.pastTheEnd(n, lastReal)
            else -> awaited(n)
        }
        if (jumped) logSeek(n, before, already != null, (System.nanoTime() - askedAt) / NANOS_PER_MILLI)
        bytes
    }

    /** No piece that was made before this is given out after it, and whoever waits for one gets a new one. */
    fun renew() {
        synchronized(lock) {
            if (closed) return
            Diag.log("cast", "dewidebug $name: ${store.keptCount} kept and up to $produced made; all made anew")
            renewals++
            generation = null
            producer?.interrupt()
            producer = null
            producingFrom = -1
            produced = -1
            lastReal = Int.MAX_VALUE
            failure = null
            store.forgetAll()
            lock.notifyAll()
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            generation = null
            producer?.interrupt()
            store.forgetAll()
            lock.notifyAll()
        }
    }

    fun release() = store.release()

    private fun startUnlessItComes(n: Int) {
        val running = producer?.isAlive == true
        if (!running || n !in producingFrom..produced + RESTART_GAP || n <= produced) {
            Diag.log(
                "cast",
                "$name segment $n asked; producing from it " +
                    "(was from=$producingFrom produced=$produced running=$running kept=${store.keptCount})",
            )
            start(n)
        }
    }

    private fun awaited(n: Int): ByteArray {
        startUnlessItComes(n)
        lock.notifyAll()
        val deadline = System.currentTimeMillis() + waitMs
        var found = store.get(n)
        var made = renewals
        while (found == null) {
            failure?.let { throw IllegalStateException("$name failed: ${it.message}", it) }
            if (n > lastReal) return making.pastTheEnd(n, lastReal)
            val left = deadline - System.currentTimeMillis()
            check(left > 0) { "$name segment $n not ready in ${waitMs}ms (produced=$produced)" }
            lock.wait(left)
            if (made != renewals) {
                made = renewals
                startUnlessItComes(n)
            }
            found = store.get(n)
        }
        return found
    }

    private fun logSeek(n: Int, before: Int, fromCache: Boolean, ms: Long) {
        Diag.log(
            "cast",
            "dewidebug $name seek served in ${ms}ms ($what from ${if (fromCache) "cache" else "fresh run"}): " +
                "asked segment $n, ${making.placeUs(n) / MICROS_PER_MILLI}ms into the track, after " +
                "segment $before [kept=${store.keptCount} producingFrom=$producingFrom produced=$produced " +
                "keep=${store.state}]",
        )
    }

    private fun start(n: Int) {
        producer?.interrupt()
        failure = null
        producingFrom = n
        produced = n - 1
        lastReal = Int.MAX_VALUE
        store.retainWindow { it in n - keepBehind..n + ahead }
        wantedUpTo = n + ahead
        val mine = Any()
        generation = mine
        val sourceUs = making.askedFor(n)
        producer = Thread({ produce(n, sourceUs, mine) }, "cast-$what-$label").apply { start() }
    }

    private fun endUntilAsked() {
        generation = null
        producer = null
        Diag.log("cast", "dewidebug $name: nobody asked for ${idleMs}ms, so it ends at segment $produced until they do")
    }

    private fun runFor(mine: Any) = object : PieceRun {
        @Volatile
        private var metKept = false

        override fun stale() = generation !== mine || closed || metKept

        override fun waitWhileAhead(piece: Int) = synchronized(lock) {
            while (!store.keeping && piece > wantedUpTo && !stale()) {
                lock.wait(minOf(IDLE_WAIT_MS, idleMs))
                if ((System.nanoTime() - lastAskedAt) / NANOS_PER_MILLI >= idleMs && !stale()) endUntilAsked()
            }
        }

        override fun publish(piece: Int, bytes: ByteArray, whenTaken: () -> Unit) = synchronized(lock) {
            if (stale()) return@synchronized
            if (store.isKept(piece)) {
                metKept = true
                return@synchronized
            }
            whenTaken()
            store.put(piece, bytes)
            store.retainWindow { it >= wantedUpTo - ahead - keepBehind }
            produced = piece
            lock.notifyAll()
        }

        override fun ended(whenTaken: () -> Unit) = synchronized(lock) {
            if (stale()) return@synchronized
            lastReal = produced
            whenTaken()
            lock.notifyAll()
        }
    }

    private fun produce(first: Int, sourceUs: Long, mine: Any) {
        var from = first
        var fromUs = sourceUs
        var runs = 0
        val started = System.currentTimeMillis()
        while (true) {
            runs++
            runOnce(from, fromUs, mine)
            val next = synchronized(lock) {
                val live = generation === mine && !closed && failure == null
                if (live && store.keeping) store.nextToMake(from, lastReal, making.pieces) else null
            }
            if (next == null) {
                val whole = synchronized(lock) { store.keeping && generation === mine && failure == null }
                if (whole) {
                    Diag.log(
                        "cast",
                        "dewidebug $name: the whole track is kept, ${synchronized(lock) { store.keptCount }} " +
                            "segments in ${System.currentTimeMillis() - started}ms over $runs run(s)",
                    )
                }
                break
            }
            from = next
            fromUs = making.placeUs(from)
            synchronized(lock) {
                producingFrom = from
                produced = from - 1
            }
            Diag.log(
                "cast",
                "dewidebug $name: making the first segment not yet kept, $from " +
                    "(run $runs, ${synchronized(lock) { store.keptCount }} kept so far)",
            )
        }
    }

    private fun runOnce(first: Int, sourceUs: Long, mine: Any) {
        val started = System.currentTimeMillis()
        val run = runFor(mine)
        try {
            making.make(first, sourceUs, trustedEnd(), run)
        } catch (e: InterruptedException) {
            Diag.log("cast", "$name producer from $first interrupted: ${e.message}")
        } catch (e: IOException) {
            fail(first, mine, e)
        } catch (e: IllegalStateException) {
            fail(first, mine, e)
        } catch (e: IllegalArgumentException) {
            fail(first, mine, e)
        }
        val end = if (run.stale()) "stopped" else "end of source"
        Diag.log(
            "cast",
            "$name produced segments $first..${synchronized(lock) { produced }} " +
                "in ${System.currentTimeMillis() - started}ms ($end)",
        )
    }

    private fun trustedEnd(): Long? {
        val trusted = earlyEnds.trusted(System.currentTimeMillis())
        if (trusted == null && earlyEnds.describe != "none") {
            Diag.log("cast", "$name: an early end (${earlyEnds.describe}) is not believed yet; reading on")
        }
        return trusted
    }

    private fun fail(first: Int, mine: Any, e: Exception) {
        Diag.warn("cast", "$name producer from $first failed", e)
        if (e is EarlyEnd) earlyEnds.seen(e.atUs, System.currentTimeMillis())
        synchronized(lock) {
            if (generation === mine) failure = e
            lock.notifyAll()
        }
    }

    companion object {
        const val AHEAD = 4
        const val KEEP_BEHIND = 3
        const val WAIT_MS = 45_000L
        private const val RESTART_GAP = 3
        private const val SEQUENTIAL_SLACK = 3
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val MICROS_PER_MILLI = 1_000L
        private const val IDLE_WAIT_MS = 1_000L
    }
}
