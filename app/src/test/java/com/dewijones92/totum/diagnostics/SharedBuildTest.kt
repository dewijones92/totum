package com.dewijones92.totum.diagnostics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SharedBuildTest {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun stop() = appScope.cancel()

    @Test
    fun `a build whose asker is stopped still finishes and is kept`() = runBlocking {
        val shared = SharedBuild<String>(appScope, GRACE_MS, pause = { awaitCancellation() })
        val begun = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<String>()
        val pass = launch(Dispatchers.Default) {
            shared.await {
                begun.complete(Unit)
                finish.await()
                "state".also { saved.complete(it) }
            }
        }
        begun.await()
        pass.cancelAndJoin()
        finish.complete(Unit)

        assertEquals("state", withTimeout(WAIT_MS) { saved.await() })
    }

    @Test
    fun `a build that nobody waits for stops when its grace is over`() = runBlocking {
        val asked = CompletableDeferred<Long>()
        val shared = SharedBuild<String>(appScope, GRACE_MS, pause = { asked.complete(it) })
        val begun = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val pass = launch(Dispatchers.Default) {
            shared.await {
                begun.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
        }
        begun.await()
        pass.cancelAndJoin()

        withTimeout(WAIT_MS) { stopped.await() }
        assertEquals(GRACE_MS, asked.await())
    }

    @Test
    fun `somebody new who asks during the grace gets the same build, and it is not stopped`() = runBlocking {
        val graceOver = CompletableDeferred<Unit>()
        val shared = SharedBuild<String>(appScope, GRACE_MS, pause = { graceOver.await() })
        val builds = AtomicInteger()
        val begun = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val build: suspend () -> String = {
            builds.incrementAndGet()
            begun.complete(Unit)
            finish.await()
            "state"
        }
        val pass = launch(Dispatchers.Default) { shared.await(build) }
        begun.await()
        pass.cancelAndJoin()
        val next = async(Dispatchers.Unconfined) { shared.await(build) }
        graceOver.complete(Unit)
        finish.complete(Unit)

        assertEquals("state", withTimeout(WAIT_MS) { next.await() })
        assertEquals(1, builds.get())
    }

    @Test
    fun `a build that is over is not handed out again`() = runBlocking {
        val shared = SharedBuild<Int>(appScope, GRACE_MS)
        val builds = AtomicInteger()

        assertEquals(1, shared.await { builds.incrementAndGet() })
        assertEquals(2, shared.await { builds.incrementAndGet() })
    }

    private companion object {
        const val GRACE_MS = 10_000L
        const val WAIT_MS = 10_000L
    }
}
