package com.dewijones92.totum.jobs

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastRunsTest {

    private var clock = 1_000L
    private val store = InMemoryLastRunStore()
    private fun runs() = LastRuns(store) { clock }

    @Test
    fun `a success records when it ran and that it is also the last success`() {
        val runs = runs()

        runs.succeeded("morning", "12 items")

        assertEquals(LastRun(1_000, true, "12 items", 1_000), runs.get("morning"))
    }

    @Test
    fun `a failure after a success keeps the time of that success`() {
        val runs = runs()
        runs.succeeded("morning", "12 items")
        clock = 5_000

        runs.failed("morning", "no home server")

        assertEquals(LastRun(5_000, false, "no home server", 1_000), runs.get("morning"))
    }

    @Test
    fun `several failures in a row still remember the one success before them`() {
        val runs = runs()
        runs.succeeded("morning")
        clock = 2_000
        runs.failed("morning", "first")
        clock = 3_000
        runs.failed("morning", "second")

        assertEquals(LastRun(3_000, false, "second", 1_000), runs.get("morning"))
    }

    @Test
    fun `a failure with no success before it has never succeeded`() {
        val runs = runs()

        runs.failed("morning", "no home server")

        assertNull(runs.get("morning")?.lastSucceededAtMs)
    }

    @Test
    fun `a success after failures moves the last success to now`() {
        val runs = runs()
        runs.failed("morning", "down")
        clock = 9_000

        runs.succeeded("morning")

        assertEquals(LastRun(9_000, true, "", 9_000), runs.get("morning"))
    }

    @Test
    fun `each job keeps its own record`() {
        val runs = runs()
        runs.succeeded("morning")
        clock = 2_000
        runs.failed("backup-check", "unreadable")

        assertEquals(setOf("morning", "backup-check"), runs.snapshot().keys)
        assertTrue(runs.get("morning")!!.succeeded)
        assertFalse(runs.get("backup-check")!!.succeeded)
        assertNull(runs.get("trip-mode"))
    }

    @Test
    fun `what a run recorded is what a fresh LastRuns over the same store reads back`() {
        runs().apply {
            succeeded("morning", "a|b")
            clock = 4_000
            failed("morning", "later failure")
        }

        val afterARestart = runs()

        assertEquals(LastRun(4_000, false, "later failure", 1_000), afterARestart.get("morning"))
    }

    @Test
    fun `a stored value that does not decode is ignored and does not hide the others`() {
        store.put("broken", "not a run")
        store.put("morning", LastRun(1, true, "ok", 1).encoded())

        val runs = runs()

        assertNull(runs.get("broken"))
        assertNotNull(runs.get("morning"))
    }

    @Test
    fun `observing a job gives its latest record`() {
        val runs = runs()
        assertNull(runBlocking { runs.observe("morning").first() })

        runs.succeeded("morning", "done")

        assertEquals("done", runBlocking { runs.observe("morning").first() }?.detail)
    }
}
