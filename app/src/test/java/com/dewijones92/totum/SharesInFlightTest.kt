package com.dewijones92.totum

import com.dewijones92.totum.common.Breadcrumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

class SharesInFlightTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        runBlocking { SharesInFlight.cancelAndJoinAll("test teardown", joinWithinMs = TEARDOWN_JOIN_MS) }
        scope.cancel()
    }

    @Test
    fun `a share still resolving is cancelled with the reason and joined after its finally ends`() = runBlocking {
        val started = CountDownLatch(1)
        val reason = AtomicReference<String?>()
        val finallyEnded = AtomicBoolean(false)
        SharesInFlight.launch(scope) {
            try {
                started.countDown()
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                reason.set(cancelled.message)
                throw cancelled
            } finally {
                withContext(NonCancellable) { delay(SLOW_FINALLY_MS) }
                finallyEnded.set(true)
            }
        }
        assertTrue("the share never started", started.await(WAIT_S, TimeUnit.SECONDS))

        val cancelled = SharesInFlight.cancelAndJoinAll("the test ended", joinWithinMs = JOIN_MS)

        assertEquals(1, cancelled)
        assertEquals("the test ended", reason.get())
        assertTrue("cancelAndJoinAll returned before the share's finally ended", finallyEnded.get())
        assertEquals(0, SharesInFlight.count)
    }

    @Test
    fun `a share that cannot be interrupted is left running once the join bound passes`() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val share = SharesInFlight.launch(scope) {
            started.countDown()
            release.await(WAIT_S, TimeUnit.SECONDS)
        }
        assertTrue("the share never started", started.await(WAIT_S, TimeUnit.SECONDS))
        Breadcrumbs.clear()

        val cancelled = SharesInFlight.cancelAndJoinAll("the test ended", joinWithinMs = SHORT_JOIN_MS)

        assertEquals(1, cancelled)
        assertEquals(1, SharesInFlight.count)
        val trail = Breadcrumbs.snapshot().map { it.message }
        assertTrue("the log did not say one share is still running: $trail", trail.any { "1 of 1 cancelled" in it })
        release.countDown()
        share.join()
        assertEquals(0, SharesInFlight.count)
    }

    @Test
    fun `a share that already finished is not counted or cancelled`() = runBlocking {
        SharesInFlight.launch(scope) { }.join()

        assertEquals(0, SharesInFlight.count)
        assertEquals(0, SharesInFlight.cancelAndJoinAll("the test ended", joinWithinMs = JOIN_MS))
    }

    private companion object {
        const val WAIT_S = 5L
        const val SLOW_FINALLY_MS = 300L
        const val JOIN_MS = 5_000L
        const val SHORT_JOIN_MS = 100L
        const val TEARDOWN_JOIN_MS = 5_000L
    }
}
