package com.dewijones92.totum.jobs

import com.dewijones92.totum.notifications.NewContentCheck.Outcome
import com.dewijones92.totum.notifications.asJob
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class BackgroundCheckTest {

    private var now = 1_000L
    private val runs = LastRuns(InMemoryLastRunStore()) { now }

    @Test
    fun `every check counts in the same words`() {
        assertEquals("nothing new", foundInWords(0))
        assertEquals("1 new", foundInWords(1))
        assertEquals("3 new, could not be read: 2", foundInWords(3, unread = 2))
        assertEquals("nothing new, could not be read: 2", foundInWords(0, unread = 2))
    }

    @Test
    fun `the check for new content says how each of its ends went`() {
        val said = listOf(
            Outcome.NothingNew(failedSources = 1),
            Outcome.AlertsOff(items = 2),
            Outcome.Notified(items = 3, sources = 2, failedSources = 1, alertsOff = 4),
            Outcome.Undelivered(items = 5),
            Outcome.Failed(IOException("no network")),
        ).map { it.asJob() }

        assertEquals(
            listOf(
                JobOutcome.Done("nothing new, could not be read: 1"),
                JobOutcome.Done("2 new, alerts off"),
                JobOutcome.Done("3 new, could not be read: 1, 4 more with alerts off"),
                JobOutcome.Failed("5 new, but no notification could be shown", retry = true),
                JobOutcome.Failed("no network", retry = true),
            ),
            said,
        )
    }

    @Test
    fun `a check that was skipped leaves the last one standing`() {
        runs.note("news", JobOutcome.Done("3 new"))
        now = 2_000L
        runs.note("news", JobOutcome.Skipped("not now"))
        assertEquals(LastRun(1_000L, true, "3 new", 1_000L), runs.observeAll().value["news"])

        runs.note("news", JobOutcome.Failed("no network"))
        assertEquals(LastRun(2_000L, false, "no network", 1_000L), runs.observeAll().value["news"])
    }
}
