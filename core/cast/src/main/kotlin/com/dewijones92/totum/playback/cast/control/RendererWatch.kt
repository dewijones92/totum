package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.common.Diag
import java.io.IOException
import kotlin.concurrent.thread

public enum class RendererState { PLAYING, PAUSED, OVER, OTHER }

public class RendererSnapshot(
    public val state: RendererState,
    public val positionMs: Long,
    public val durationMs: Long?,
    public val errored: Boolean = false,
    public val detail: String = "",
    public val tellsItsPlace: Boolean = true,
)

public class RendererWatch(
    private val label: String,
    private val clock: () -> Long,
    private val pollMs: Long,
    private val polls: Boolean,
    private val look: () -> RendererSnapshot,
    private val seekNow: (Long) -> Unit,
    private val extras: () -> Unit = {},
) {
    public var onEnded: (failed: Boolean) -> Unit = {}

    public var onLost: (reason: String) -> Unit = {}

    public var onPlaysNow: (playing: Boolean) -> Unit = {}

    public var onStartMissed: (wantedMs: Long) -> Unit = {}

    private val lock = Any()

    @Volatile private var latest: CastReading? = null

    @Volatile private var loaded = false

    @Volatile private var loadedAt = 0L

    @Volatile private var sawPlaying = false

    @Volatile private var pendingSeekMs: Long? = null

    private var startJump: StartJump? = null

    @Volatile private var settled = false

    @Volatile private var generation = 0

    @Volatile private var misses = 0

    @Volatile private var polling: Thread? = null

    public val reading: CastReading? get() = latest

    public val isLoaded: Boolean get() = loaded

    /** The last one ended by itself, and nothing was loaded after it. */
    @Volatile public var endedWell: Boolean = false
        private set

    public fun beforeLoad() {
        synchronized(lock) {
            generation++
            loaded = false
            endedWell = false
            sawPlaying = false
            settled = false
            startJump = null
            latest = null
            misses = 0
        }
    }

    public fun loaded(startAtMs: Long) {
        synchronized(lock) {
            pendingSeekMs = startAtMs.takeIf { it > 0 }
            settled = false
            loadedAt = clock()
            loaded = true
        }
        startPolling()
    }

    public fun seek(positionMs: Long) {
        moved(positionMs)
        var replaced: Long? = null
        val held = synchronized(lock) {
            val holding = loaded && !settled
            startJump = null
            if (holding) {
                replaced = pendingSeekMs
                pendingSeekMs = positionMs
            }
            holding
        }
        if (!held) {
            seekNow(positionMs)
            return
        }
        val replacing = replaced?.let { "; it replaces the held seek to ${it}ms" }.orEmpty()
        Diag.log(
            "cast-target",
            "dewidebug $label: seek to ${positionMs}ms held until the renderer is playing or paused " +
                "(it has not been since the load)$replacing",
        )
    }

    public fun refused() {
        onEnded(true)
    }

    public fun stopped(): Boolean {
        val was = synchronized(lock) {
            generation++
            startJump = null
            loaded.also { loaded = false }
        }
        latest = null
        return was
    }

    public fun moved(positionMs: Long) {
        latest = latest?.movedTo(positionMs, clock())
    }

    private fun startPolling() {
        if (!polls) return
        synchronized(lock) {
            if (polling != null) return
            polling = thread(name = "renderer-poll-$label", isDaemon = true) { pollWhileWanted() }
        }
    }

    private fun pollWhileWanted() {
        var tick = 0
        var idle = 0
        while (true) {
            Thread.sleep(untilTheNextLookMs())
            if (!loaded) {
                synchronized(lock) {
                    if (++idle >= IDLE_TICKS && !loaded) {
                        polling = null
                        return
                    }
                }
                continue
            }
            idle = 0
            poll(extrasToo = tick++ % EXTRAS_EVERY == 0)
        }
    }

    /** A usual look finds the end up to [pollMs] late, so near the end it looks more often. */
    internal fun untilTheNextLookMs(): Long {
        val now = latest?.takeIf { loaded && it.playing } ?: return pollMs
        val leftMs = now.durationMs?.minus(now.positionAt(clock())) ?: return pollMs
        val usual = leftMs < -CLOSE_TO_THE_END_MS || leftMs >= CLOSE_TO_THE_END_MS + pollMs
        return when {
            usual -> pollMs
            leftMs <= CLOSE_TO_THE_END_MS -> pollMs.coerceAtMost(CLOSER_POLL_MS)
            else -> leftMs - CLOSE_TO_THE_END_MS
        }
    }

    @Suppress("CyclomaticComplexMethod")
    public fun poll(extrasToo: Boolean = false) {
        val mine = generation
        if (!loaded) return
        val seen = try {
            look()
        } catch (e: IOException) {
            missed(mine, e)
            return
        }
        if (extrasToo) extras()
        var verdict: Boolean? = null
        var changedTo: Boolean? = null
        var missedMs: Long? = null
        synchronized(lock) {
            if (generation != mine || !loaded) return
            misses = 0
            val playing = seen.state == RendererState.PLAYING
            val before = latest?.playsNow
            val paused = seen.state == RendererState.PAUSED
            latest = CastReading(seen.positionMs, seen.durationMs, playing, clock(), paused)
            changedTo = latest?.playsNow?.takeIf { it != before }
            if (playing) sawPlaying = true
            missedMs = startMissedAt(seen)
            if (playing || paused) {
                settled = true
                pendingSeekMs?.let { wanted ->
                    pendingSeekMs = null
                    Diag.log(
                        "cast-target",
                        "dewidebug $label: held seek to ${wanted}ms applied: the renderer is ${seen.state} " +
                            "at ${seen.positionMs}ms",
                    )
                    seekNow(wanted)
                    startJump = StartJump(wanted, fromMs = seen.positionMs)
                }
            }
            if (seen.state == RendererState.OVER) {
                val waited = clock() - loadedAt
                if (sawPlaying || seen.errored || waited > START_TIMEOUT_MS) {
                    Diag.log(
                        "cast-target",
                        "$label: renderer is ${seen.detail.ifEmpty { "over" }} after ${seen.positionMs}ms, " +
                            "seen playing=$sawPlaying, waited ${waited}ms; the item is over, " +
                            "failed=${seen.errored || !sawPlaying}",
                    )
                    loaded = false
                    verdict = seen.errored || !sawPlaying
                    endedWell = verdict == false
                }
            }
        }
        changedTo?.let(onPlaysNow)
        missedMs?.let(onStartMissed)
        verdict?.let(onEnded)
    }

    private fun startMissedAt(seen: RendererSnapshot): Long? {
        val asked = startJump ?: return null
        val sent = asked.sent
        val verdict = asked.heard(seen, clock())
        if (verdict == StartJump.Verdict.WAIT) return null
        val told = "the renderer is ${seen.state} at ${seen.positionMs}ms after $sent time(s)"
        Diag.log("cast-target", "dewidebug $label: the start at ${asked.wantedMs}ms: $verdict ($told)")
        if (verdict == StartJump.Verdict.AGAIN) {
            seekNow(asked.wantedMs)
            return null
        }
        startJump = null
        return asked.wantedMs.takeIf { verdict == StartJump.Verdict.MISSED }
    }

    private fun missed(mine: Int, e: IOException) {
        var lost = false
        synchronized(lock) {
            if (generation != mine || !loaded) return
            misses++
            Diag.warn("cast-target", "$label: poll $misses of $LOST_AFTER failed: ${e.message}")
            if (misses >= LOST_AFTER) {
                loaded = false
                lost = true
            }
        }
        if (lost) onLost("$label stopped answering")
    }

    private companion object {
        const val EXTRAS_EVERY = 10
        const val IDLE_TICKS = 30
        const val LOST_AFTER = 3
        const val START_TIMEOUT_MS = 20_000L
        const val CLOSE_TO_THE_END_MS = 2_000L
        const val CLOSER_POLL_MS = 200L
    }
}
