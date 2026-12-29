package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Everything that decides what is sent. With one of them changed, what was made ready is no longer right. */
public data class ReadyFor(
    public val item: CastItem,
    public val receiver: String,
    public val format: CastFormat,
    /** Those that are not in the [item]: the boost, for example. */
    public val settings: String,
)

/**
 * The one item that is made ready while another still plays. Who asks decides what comes next; this only holds it.
 * [letGo] gets each one that is not played after all.
 */
public class NextThere(
    private val letGo: (SendingWalk) -> Unit = SendingWalk::letGo,
    private val waitMs: Long = WAIT_MS,
    private val now: () -> Long = System::currentTimeMillis,
    /** One after the other, so that the one before has gone when the same item is made ready once more. */
    private val runs: (() -> Unit) -> Unit = oneByOne(),
) {
    private class Made(val of: ReadyFor, val sinceMs: Long) {
        val walk = CompletableFuture<SendingWalk?>()
    }

    private val lock = Any()
    private var made: Made? = null

    public val mediaId: String? get() = synchronized(lock) { made?.of?.item?.mediaId }

    /** Asked again for the same it does nothing, so it can be asked as often as you like. */
    public fun ready(of: ReadyFor, make: () -> SendingWalk) {
        val before: Made?
        val mine = Made(of, now())
        synchronized(lock) {
            if (made?.of == of) return
            before = made
            made = mine
        }
        runs {
            before?.let { throwAway(it, "something else follows, or other settings") }
            makeIt(mine, make)
        }
    }

    private fun makeIt(mine: Made, make: () -> SendingWalk) {
        val walk = if (isWanted(mine)) walkOrNull(mine, make) else null
        val began = now()
        mine.walk.complete(walk)
        if (walk == null || !isWanted(mine)) return
        walk.makeFirstPieces()
        Diag.log(
            "cast",
            "dewidebug ${mine.of.item.mediaId} is ready for ${mine.of.receiver} [${mine.of.settings}]: its way in " +
                "${began - mine.sinceMs}ms, its first pieces in ${now() - began}ms",
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun walkOrNull(mine: Made, make: () -> SendingWalk): SendingWalk? = try {
        make()
    } catch (e: Exception) {
        Diag.warn("cast", "dewidebug ${mine.of.item.mediaId} could not be made ready; it is sent as usual", e)
        null
    }

    private fun isWanted(mine: Made): Boolean = synchronized(lock) { made === mine }

    /** What was made ready, when that is still right. From here on it belongs to who asks. */
    public fun take(of: ReadyFor): SendingWalk? {
        val mine = synchronized(lock) { made.also { made = null } } ?: return null
        if (mine.of != of) {
            throwAway(mine, "${of.item.mediaId} [${of.settings}] is what plays")
            return null
        }
        val walk = heard(mine)
        if (walk?.url != null) return walk
        throwAway(mine, "it had no address yet")
        return null
    }

    public fun forget(why: String) {
        val mine = synchronized(lock) { made.also { made = null } } ?: return
        runs { throwAway(mine, why) }
    }

    private fun heard(mine: Made): SendingWalk? = try {
        mine.walk.get(waitMs, TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        Diag.warn("cast", "dewidebug ${mine.of.item.mediaId} is not ready after ${waitMs}ms more", e)
        null
    }

    private fun throwAway(mine: Made, why: String) {
        Diag.log("cast", "dewidebug ${mine.of.item.mediaId}, which was made ready, is not used: $why")
        mine.walk.thenAccept { it?.let(letGo) }
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}

private const val IDLE_S = 10L

private fun oneByOne(): (() -> Unit) -> Unit {
    val worker = ThreadPoolExecutor(1, 1, IDLE_S, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
        Thread(work, "next-there").apply { isDaemon = true }
    }
    worker.allowCoreThreadTimeOut(true)
    return worker::execute
}
