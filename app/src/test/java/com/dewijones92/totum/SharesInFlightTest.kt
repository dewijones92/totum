package com.dewijones92.totum

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SharesInFlightTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
        runBlocking { SharesInFlight.cancelAndJoinAll("test teardown") }
    }

    @Test
    fun `a share still resolving is cancelled, its finally runs and nothing is left in flight`() = runBlocking {
        val started = CountDownLatch(1)
        var finallyRan = false
        SharesInFlight.launch(scope) {
            try {
                started.countDown()
                awaitCancellation()
            } finally {
                finallyRan = true
            }
        }
        assertTrue("the share never started", started.await(WAIT_S, TimeUnit.SECONDS))

        val cancelled = SharesInFlight.cancelAndJoinAll("test")

        assertEquals(1, cancelled)
        assertTrue("the share's finally did not run before cancelAndJoinAll returned", finallyRan)
        assertEquals(0, SharesInFlight.count)
    }

    @Test
    fun `a share that already finished is not counted or cancelled`() = runBlocking {
        SharesInFlight.launch(scope) { }.join()

        assertEquals(0, SharesInFlight.count)
        assertEquals(0, SharesInFlight.cancelAndJoinAll("test"))
    }

    private companion object {
        const val WAIT_S = 5L
    }
}
