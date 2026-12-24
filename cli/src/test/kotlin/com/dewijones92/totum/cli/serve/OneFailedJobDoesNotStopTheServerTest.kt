package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.exitCodeOf
import com.dewijones92.totum.cli.serve.targets.withGuardedWork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OneFailedJobDoesNotStopTheServerTest {

    @Test
    fun `a background job that throws leaves its siblings and the server's scope running`() = runBlocking {
        val answer = withGuardedWork("serve") {
            val siblingStarted = CompletableDeferred<Unit>()
            val sibling = launch {
                siblingStarted.complete(Unit)
                awaitCancellation()
            }
            siblingStarted.await()

            joinAll(launch { throw IOException("the disk is full") })

            assertTrue("a sibling was stopped by it", sibling.isActive)
            assertTrue("the whole server's scope was stopped by it", isActive)
            val later = CompletableDeferred<Int>()
            launch { later.complete(7) }
            later.await()
        }

        assertEquals("work asked for afterwards still runs", 7, answer)
    }

    @Test
    fun `the background work ends when the server does`() = runBlocking {
        var job: Job? = null
        withGuardedWork("serve") { job = launch { awaitCancellation() } }

        job!!.join()
        assertTrue(job!!.isCancelled)
    }

    @Test
    fun `a server that throws makes the process end with a failure and says why`() {
        val said = mutableListOf<String>()

        val code = exitCodeOf({ said += it }) {
            runBlocking { withGuardedWork<Int>("serve") { throw IOException("port in use") } }
        }

        assertEquals(1, code)
        assertTrue(said.toString(), "port in use" in said.single())
    }

    @Test
    fun `a command that ends by itself keeps its own code`() {
        assertEquals(0, exitCodeOf { 0 })
        assertEquals(2, exitCodeOf { 2 })
    }
}
