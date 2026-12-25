package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.cli.serve.Routes
import com.dewijones92.totum.common.Diag
import com.sun.net.httpserver.HttpExchange
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal class PhoneLooks(
    private val clock: () -> Long = System::currentTimeMillis,
    private val quietAfterMs: Long = QUIET_AFTER_MS,
) {
    private val waiting = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var lastAskedAt = clock()

    val quietForMs: Long get() = clock() - lastAskedAt

    val quiet: Boolean get() = quietForMs >= quietAfterMs

    fun asked() {
        val quietBefore = quietForMs
        lastAskedAt = clock()
        if (quietBefore < quietAfterMs) return
        Diag.log("cast-target", "dewidebug a phone asks again after ${quietBefore}ms; every device is checked now")
        waiting.forEach { it() }
    }

    fun onReturn(check: () -> Unit) {
        waiting += check
    }

    fun hearing(routes: Routes): Routes = object : Routes by routes {
        override fun handle(exchange: HttpExchange, method: String, path: String) {
            asked()
            routes.handle(exchange, method, path)
        }
    }

    companion object {
        const val QUIET_AFTER_MS = 10 * 60 * 1_000L
    }
}

internal class WatchPace(
    private val label: String,
    private val phones: PhoneLooks,
    private val slowMs: Long = SLOW_MS,
) {
    private val bell = Semaphore(0)
    private var slow = false

    @Volatile var inUse: () -> Boolean = { false }

    init {
        phones.onReturn(bell::release)
    }

    fun nextLookInMs(quickMs: Long): Long {
        val used = inUse()
        val nowSlow = phones.quiet && !used
        val every = if (nowSlow) maxOf(quickMs, slowMs) else quickMs
        if (nowSlow != slow) {
            Diag.log(
                "cast-target",
                "dewidebug $label: its power is now checked every ${every}ms " +
                    "[no phone asked for ${phones.quietForMs}ms, playing or paused=$used]",
            )
        }
        slow = nowSlow
        return every
    }

    fun rest(quickMs: Long) {
        if (bell.tryAcquire(nextLookInMs(quickMs), TimeUnit.MILLISECONDS)) bell.drainPermits()
    }

    companion object {
        const val SLOW_MS = 60_000L
    }
}
