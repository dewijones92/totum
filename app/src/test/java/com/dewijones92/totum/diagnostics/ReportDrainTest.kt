package com.dewijones92.totum.diagnostics

import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import com.dewijones92.totum.data.network.LinkQuality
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
    fun `a pass that got bytes across starts the waits afresh`() {
        val moved = report(kept = 2).copy(progressed = true)

        assertEquals(DrainVerdict.RETRY_AFRESH, BackgroundDrain.verdictOf(moved))
        assertEquals(
            NextDrain(BackgroundDrain.FIRST_WAIT_MS, quietPasses = 1),
            BackgroundDrain.next(DrainVerdict.RETRY_AFRESH, quietPasses = 9),
        )
    }

    @Test
    fun `quiet passes wait longer each time, but never more than a quarter of an hour, and never stop`() {
        val waits = mutableListOf<Long>()
        var quiet = 0
        repeat(200) {
            val next = requireNotNull(BackgroundDrain.next(DrainVerdict.RETRY, quiet))
            waits += next.delayMs / 1000
            quiet = next.quietPasses
        }

        assertEquals(listOf(30L, 60L, 120L, 240L, 480L, 900L, 900L), waits.take(7))
        assertEquals(900L, waits.max())
        assertEquals(200, quiet)
    }

    @Test
    fun `a pass WorkManager stops comes back on a wait that grows slowly, not one that doubles for hours`() {
        val request = drainRequest("a test", delayMs = 0, quietPasses = 4)

        assertEquals(BackoffPolicy.LINEAR, request.workSpec.backoffPolicy)
        assertEquals(BackgroundDrain.FIRST_WAIT_MS, request.workSpec.backoffDelayDuration)
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        assertEquals(4, request.workSpec.input.getInt(ReportDrainWorker.QUIET_PASSES, 0))
    }

    @Test
    fun `nothing is queued after a pass that finished`() {
        assertNull(BackgroundDrain.next(DrainVerdict.DONE, quietPasses = 3))
    }

    @Test
    fun `a link that goes from weak to good drains, and one that gets worse does not`() {
        val n = Nudges()
        n.nudge.onLink(LinkQuality.GOOD)

        n.nudge.onLink(LinkQuality.WEAK)
        assertEquals(0, n.drained)
        n.nudge.onLink(LinkQuality.GOOD)
        assertEquals(1, n.drained)

        n.clock += 60_000
        n.nudge.onLink(LinkQuality.NONE)
        n.nudge.onLink(LinkQuality.WEAK)
        assertEquals("a weak link is better than none", 2, n.drained)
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

        n.nudge.onLink(LinkQuality.GOOD)
        assertEquals(0, n.drained)

        n.nudge.onLink(LinkQuality.NONE)
        n.clock += 60_000
        n.nudge.onLink(LinkQuality.GOOD)
        assertEquals(1, n.drained)
    }

    @Test
    fun `a network that comes back with nothing waiting, or with automatic sending off, drains nothing`() {
        val n = Nudges()
        n.nudge.onLink(LinkQuality.NONE)

        n.waiting = WaitingReports.NONE
        n.nudge.onLink(LinkQuality.GOOD)
        n.nudge.onLink(LinkQuality.NONE)
        n.waiting = WaitingReports(reports = 1, statesOnly = 0, kb = 1, willSendByItself = false)
        n.clock += 60_000
        n.nudge.onLink(LinkQuality.GOOD)

        assertEquals(0, n.drained)
    }

    @Test
    fun `a network that flaps does not drain more often than the gap`() {
        val n = Nudges()
        n.nudge.onLink(LinkQuality.NONE)
        n.nudge.onLink(LinkQuality.GOOD)
        n.clock += 5_000
        n.nudge.onLink(LinkQuality.NONE)
        n.nudge.onLink(LinkQuality.GOOD)
        assertEquals(1, n.drained)

        n.clock += 30_000
        n.nudge.onLink(LinkQuality.NONE)
        n.nudge.onLink(LinkQuality.GOOD)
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
        assertEquals(WaitingLine.REPORTS_PART_SENT, byItself.copy(percentSent = 60).line())
        assertEquals(
            WaitingLine.STATES_PART_SENT,
            WaitingReports(reports = 0, statesOnly = 1, kb = 9, willSendByItself = true, percentSent = 60).line(),
        )
        assertEquals(
            "nothing goes on by itself when sending by itself is off",
            WaitingLine.REPORTS_BY_HAND,
            byItself.copy(willSendByItself = false, percentSent = 60).line(),
        )
        assertNull(WaitingReports.NONE.line())
    }
}
