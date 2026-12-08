package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

public data class PlayCursor(val epoch: String, val seq: Long)

public interface PlayCursorStore {
    public fun load(): PlayCursor?
    public fun save(cursor: PlayCursor)
}

public class InMemoryPlayCursor(private var held: PlayCursor? = null) : PlayCursorStore {
    override fun load(): PlayCursor? = held

    override fun save(cursor: PlayCursor) {
        held = cursor
    }
}

public enum class PiPlayLog { UNKNOWN, OFFERED, NOT_OFFERED }

public class PiPlayCollector(
    private val fetch: suspend (Long?) -> HomeAnswer<TargetPlaysAnswer>,
    private val cursors: PlayCursorStore,
    private val record: suspend (PlayableItem, PlayedOn, Long) -> Unit,
    private val clock: () -> Long,
    private val minGapMs: Long = MIN_GAP_MS,
) {
    private val mutex = Mutex()
    private var lastAskedAtMs: Long? = null
    private var quiet = 0
    private var failures = 0

    @Volatile
    public var log: PiPlayLog = PiPlayLog.UNKNOWN
        private set

    public val piHoldsLog: Boolean get() = log == PiPlayLog.OFFERED

    public suspend fun collect(why: String) {
        mutex.withLock {
            val now = clock()
            val last = lastAskedAtMs
            if (last != null && now - last < minGapMs) return
            lastAskedAtMs = now
            collectLocked(why)
        }
    }

    private suspend fun collectLocked(why: String) {
        var cursor = cursors.load()
        var after = cursor?.seq
        repeat(MAX_ROUNDS) { round ->
            val answer = when (val got = fetch(after)) {
                is HomeAnswer.No -> return notOffered(got, why)
                is HomeAnswer.Ok -> got.value
            }
            noteOffered(why)
            val held = cursor
            when {
                held == null -> return adopt(answer, "first contact with this home server's play log", why)
                held.epoch != answer.epoch -> {
                    Diag.warn(
                        "history",
                        "dewidebug history: the Pi's play log is a new one (epoch ${held.epoch} -> ${answer.epoch}, " +
                            "it lost its file or was reset); reading it from the start ($why)",
                    )
                    cursor = PlayCursor(answer.epoch, 0)
                    cursors.save(cursor)
                    after = 0
                }
                answer.latest < held.seq -> return adopt(
                    answer,
                    "the log's latest seq ${answer.latest} is below the phone's ${held.seq} on the same epoch",
                    why,
                )
                else -> {
                    val reached = recordAll(answer, held, why)
                    if (reached == null || answer.plays.isEmpty() || reached >= answer.latest) return
                    cursor = PlayCursor(answer.epoch, reached)
                    after = reached
                    if (round == MAX_ROUNDS - 1) {
                        Diag.log("history", "dewidebug history: more Pi plays after $MAX_ROUNDS rounds; rest next read")
                    }
                }
            }
        }
    }

    private fun adopt(answer: TargetPlaysAnswer, reason: String, why: String) {
        cursors.save(PlayCursor(answer.epoch, answer.latest))
        Diag.log(
            "history",
            "dewidebug history: $reason; adopting seq ${answer.latest} of epoch ${answer.epoch} and recording " +
                "none of the plays already in the log ($why)",
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun recordAll(answer: TargetPlaysAnswer, from: PlayCursor, why: String): Long? {
        if (answer.plays.isEmpty()) {
            if (answer.latest > from.seq) cursors.save(PlayCursor(answer.epoch, answer.latest))
            if (++quiet % QUIET_LOG_EVERY == 1) {
                Diag.log(
                    "history",
                    "dewidebug history: nothing new from the Pi after seq ${from.seq} (latest ${answer.latest}, " +
                        "epoch ${answer.epoch}), $quiet look(s) in a row ($why)",
                )
            }
            return answer.latest.coerceAtLeast(from.seq)
        }
        quiet = 0
        Diag.log(
            "history",
            "dewidebug history: ${answer.plays.size} play(s) from the Pi after seq ${from.seq} " +
                "(latest ${answer.latest}): " +
                answer.plays.joinToString { "#${it.seq} ${it.item.itemId} on ${it.label}" } + " ($why)",
        )
        var reached = from.seq
        try {
            answer.plays.sortedBy { it.seq }.forEach { play ->
                recordOne(play)
                reached = play.seq
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diag.warn("history", "dewidebug history: recording the Pi play after #$reached failed; will retry", e)
            return null
        } finally {
            if (reached > from.seq) cursors.save(PlayCursor(answer.epoch, reached))
        }
        return reached
    }

    private suspend fun recordOne(play: TargetPlayEntry) {
        val item = play.item.toPlayable()
        if (item == null) {
            Diag.warn(
                "history",
                "dewidebug history: the Pi's play #${play.seq} (${play.item.itemId} on ${play.label}) could not be " +
                    "read as an item, so it is skipped",
            )
            return
        }
        record(item, PlayedOn(play.targetId, play.label), play.atMs)
        Diag.log(
            "history",
            "dewidebug history: ${play.item.itemId} began playing on ${play.label} (${play.targetId}) " +
                "at ${play.atMs}; handed to History with that device and that time from the Pi's log (#${play.seq})",
        )
    }

    private fun noteOffered(why: String) {
        failures = 0
        if (log == PiPlayLog.OFFERED) return
        Diag.log(
            "history",
            "dewidebug history: the Pi keeps a play log (was $log); this phone records the Pi's plays from it " +
                "and no longer from what it reads ($why)",
        )
        log = PiPlayLog.OFFERED
    }

    private fun notOffered(answer: HomeAnswer.No, why: String) {
        if (answer.httpCode == TargetsClient.NOT_FOUND) {
            if (log != PiPlayLog.NOT_OFFERED) {
                Diag.log(
                    "history",
                    "dewidebug history: the Pi has no play log (HTTP 404, an older server; was $log); this phone " +
                        "records the Pi's plays itself from what it reads ($why)",
                )
                log = PiPlayLog.NOT_OFFERED
            }
            return
        }
        if (++failures % FAILURE_LOG_EVERY == 1) {
            Diag.warn(
                "history",
                "dewidebug history: the Pi's play log was not read ($why), $failures in a row, mode stays $log: " +
                    "${answer.httpCode} ${answer.reason}",
            )
        }
    }

    private companion object {
        const val MIN_GAP_MS = 1_500L
        const val MAX_ROUNDS = 10
        const val QUIET_LOG_EVERY = 30
        const val FAILURE_LOG_EVERY = 30
    }
}
