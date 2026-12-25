package com.dewijones92.totum.uploads

import androidx.work.NetworkType
import com.dewijones92.totum.jobs.InMemoryLastRunStore
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.PeriodicJob
import com.dewijones92.totum.longones.LongOnesRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class NewUploadsWorkerTest {

    private val lastRuns = LastRuns(InMemoryLastRunStore())
    private val job = PeriodicJob("new-uploads", Duration.ofHours(2), NetworkType.UNMETERED)
    private val steps = mutableListOf<String>()

    private fun TestScope.stoppedDuring(freshen: suspend () -> Unit, longOnes: suspend () -> LongOnesRun?) {
        val run = launch { job.run(lastRuns) { newUploadsRun({ steps += "check" }, freshen, longOnes) } }
        runCurrent()
        run.cancel()
        runCurrent()
    }

    @Test
    fun `a run stopped while the channels are read is not recorded as a success`() = runTest {
        stoppedDuring(
            freshen = {
                steps += "freshen"
                awaitCancellation()
            },
            longOnes = {
                steps += "long ones"
                null
            },
        )

        assertEquals(listOf("check", "freshen"), steps)
        assertNull(lastRuns.get("new-uploads"))
    }

    @Test
    fun `a run stopped while the long ones are chosen is not recorded as a success`() = runTest {
        stoppedDuring(
            freshen = { steps += "freshen" },
            longOnes = {
                steps += "long ones"
                awaitCancellation()
            },
        )

        assertEquals(listOf("check", "freshen", "long ones"), steps)
        assertNull(lastRuns.get("new-uploads"))
    }

    @Test
    fun `channels that cannot be read do not keep the long ones from being chosen`() = runTest {
        val outcome = newUploadsRun(
            check = {},
            freshen = { throw IOException("no network") },
            longOnes = { LongOnesRun.Done(chosen = 4, lookedUp = 0, elapsedMs = 1) },
        )

        assertEquals(JobOutcome.Done("4 long one(s) ready"), outcome)
    }

    @Test
    fun `long ones that fail leave the run done with nothing to say`() = runTest {
        assertEquals(JobOutcome.Done(), newUploadsRun({}, {}, { throw IOException("no network") }))
    }
}
