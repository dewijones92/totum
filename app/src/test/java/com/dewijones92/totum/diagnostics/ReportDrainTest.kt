package com.dewijones92.totum.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportDrainTest {

    private fun report(sent: Int = 0, kept: Int = 0, suppressed: Boolean = false) =
        DrainReport(UploadOutcome(sent, kept), delivered = sent, suppressed = suppressed)

    @Test
    fun `the background work is done when nothing is left, and retries while anything is`() {
        assertEquals(DrainVerdict.DONE, BackgroundDrain.verdictOf(report(sent = 3, kept = 0)))
        assertEquals(DrainVerdict.RETRY, BackgroundDrain.verdictOf(report(sent = 1, kept = 2)))
        assertEquals(DrainVerdict.RETRY, BackgroundDrain.verdictOf(report(kept = 1)))
    }

    @Test
    fun `background work does not retry for ever what a rule is holding back on purpose`() {
        assertEquals(DrainVerdict.DONE, BackgroundDrain.verdictOf(report(kept = 4, suppressed = true)))
    }

    @Test
    fun `a new report asks for work to be queued unless a drain is already running or waiting`() {
        assertEquals(RetryDecision.Enqueue, RetryDecision.of(ExistingDrain.NONE, replaceWaiting = false))
        assertEquals(RetryDecision.Enqueue, RetryDecision.of(ExistingDrain.NONE, replaceWaiting = true))
        assertEquals(RetryDecision.Skip, RetryDecision.of(ExistingDrain.RUNNING, replaceWaiting = true))
        assertEquals(RetryDecision.Skip, RetryDecision.of(ExistingDrain.RUNNING, replaceWaiting = false))
        assertEquals(RetryDecision.Skip, RetryDecision.of(ExistingDrain.WAITING, replaceWaiting = false))
    }

    @Test
    fun `a report written while a drain waits in back-off pushes it forward, never cancelling one that is running`() {
        assertEquals(RetryDecision.Enqueue, RetryDecision.of(ExistingDrain.WAITING, replaceWaiting = true))
    }

    private class Nudges {
        var clock = 1_000_000L
        var waiting = WaitingReports(reports = 2, statesOnly = 0, kb = 3_000, willSendByItself = true)
        var drained = 0
        val nudge = NetworkReturnNudge(
            waiting = { waiting },
            now = { clock },
            drain = { drained++ },
            minGapMs = 20_000,
        )
    }

    @Test
    fun `the network coming back drains waiting reports, but the first reading is only a baseline`() {
        val n = Nudges()

        n.nudge.onOnline(true)
        assertEquals(0, n.drained)

        n.nudge.onOnline(false)
        n.clock += 60_000
        n.nudge.onOnline(true)
        assertEquals(1, n.drained)
    }

    @Test
    fun `a network that comes back with nothing waiting, or with automatic sending off, drains nothing`() {
        val n = Nudges()
        n.nudge.onOnline(false)

        n.waiting = WaitingReports.NONE
        n.nudge.onOnline(true)
        n.nudge.onOnline(false)
        n.waiting = WaitingReports(reports = 1, statesOnly = 0, kb = 1, willSendByItself = false)
        n.clock += 60_000
        n.nudge.onOnline(true)

        assertEquals(0, n.drained)
    }

    @Test
    fun `a network that flaps does not drain more often than the gap`() {
        val n = Nudges()
        n.nudge.onOnline(false)
        n.nudge.onOnline(true)
        n.clock += 5_000
        n.nudge.onOnline(false)
        n.nudge.onOnline(true)
        assertEquals(1, n.drained)

        n.clock += 30_000
        n.nudge.onOnline(false)
        n.nudge.onOnline(true)
        assertEquals(2, n.drained)
    }

    @Test
    fun `settings says reports are waiting and whether they will go by themselves`() {
        val byItself = WaitingReports(reports = 3, statesOnly = 0, kb = 9, willSendByItself = true)

        assertEquals(WaitingLine.REPORTS_BY_ITSELF, byItself.line())
        assertEquals(WaitingLine.REPORTS_BY_HAND, byItself.copy(willSendByItself = false).line())
        assertEquals(
            WaitingLine.STATES_BY_ITSELF,
            WaitingReports(reports = 0, statesOnly = 2, kb = 9, willSendByItself = true).line(),
        )
        assertEquals(
            WaitingLine.STATES_BY_HAND,
            WaitingReports(reports = 0, statesOnly = 2, kb = 9, willSendByItself = false).line(),
        )
        assertNull(WaitingReports.NONE.line())
    }
}
