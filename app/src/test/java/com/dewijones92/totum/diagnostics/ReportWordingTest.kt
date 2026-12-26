package com.dewijones92.totum.diagnostics

import androidx.work.WorkInfo
import com.dewijones92.totum.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class ReportWordingTest {

    @Test
    fun `a report kept on the phone is told in short, and the Settings row says it in full`() {
        val byItself = ReportFate.WillRetry(waiting = 2, byItself = true)
        val byHand = ReportFate.WillRetry(waiting = 2, byItself = false)

        assertEquals(R.string.report_toast_by_itself, byItself.toastText())
        assertEquals(R.string.report_waiting_by_itself, byItself.rowText())
        assertEquals(R.string.report_toast_by_hand, byHand.toastText())
        assertEquals(R.string.report_waiting_by_hand, byHand.rowText())
    }

    @Test
    fun `each reason a report waits has its own wording and only a missing network talks about signal`() {
        val wording = listOf(
            WaitReason.NO_NETWORK,
            WaitReason.PART_SENT,
            WaitReason.PI_NO_REPLY,
            WaitReason.PI_ERROR,
        ).map { ReportFate.WillRetry(1, byItself = true, why = it) }

        assertEquals(
            listOf(
                R.string.report_waiting_no_network,
                R.string.report_waiting_part_sent,
                R.string.report_waiting_pi_no_reply,
                R.string.report_waiting_pi_error,
            ),
            wording.map { it.rowText() },
        )
        assertEquals(
            listOf(
                R.string.report_toast_no_network,
                R.string.report_toast_part_sent,
                R.string.report_toast_pi_no_reply,
                R.string.report_toast_pi_error,
            ),
            wording.map { it.toastText() },
        )
    }

    @Test
    fun `a reason about the extra details is never given for a report that waits`() {
        listOf(WaitReason.OUT_OF_MEMORY, WaitReason.LOW_MEMORY, WaitReason.STATE_NOT_GATHERED).forEach {
            assertEquals(R.string.report_waiting_by_itself, ReportFate.WillRetry(1, why = it).rowText())
            assertEquals(R.string.report_toast_by_itself, ReportFate.WillRetry(1, why = it).toastText())
        }
    }

    @Test
    fun `a reason is not worded when sending by itself is off, the hand wording stands`() {
        val byHand = ReportFate.WillRetry(1, byItself = false, why = WaitReason.OUT_OF_MEMORY)

        assertEquals(R.string.report_waiting_by_hand, byHand.rowText())
        assertEquals(R.string.report_toast_by_hand, byHand.toastText())
    }

    @Test
    fun `a wait with no known reason does not claim it is waiting for signal`() {
        assertEquals(R.string.report_waiting_by_itself, ReportFate.WillRetry(1).rowText())
        assertEquals(
            ReportFate.WillRetry(1, true, WaitReason.OUT_OF_MEMORY),
            UploadOutcome(sent = 0, kept = 1, why = WaitReason.OUT_OF_MEMORY).fate()
        )
    }

    @Test
    fun `a refused report has its own wording, never the waiting one`() {
        val refused = ReportFate.Refused(setAside = 1)

        assertEquals(R.string.report_toast_refused, refused.toastText())
        assertEquals(R.string.report_refused, refused.rowText())
    }

    @Test
    fun `an outcome that set a report aside is a refusal even when nothing is left waiting`() {
        assertEquals(ReportFate.Refused(1), UploadOutcome(sent = 0, kept = 0, refused = 1).fate())
        assertEquals(ReportFate.Sent, UploadOutcome(sent = 1, kept = 0).fate())
        assertEquals(ReportFate.WillRetry(2, byItself = false), UploadOutcome(sent = 0, kept = 2).fate(false))
    }

    @Test
    fun `the age of a state is said in words`() {
        assertEquals("state captured just now", StateAge.words(0))
        assertEquals("state captured just now", StateAge.words(59_000))
        assertEquals("state captured 14 min before it was sent", StateAge.words(14 * 60_000L))
        assertEquals("state captured 3 h before it was sent", StateAge.words(3 * 60 * 60_000L))
        assertEquals("state captured 2 h 14 min before it was sent", StateAge.words((2 * 60 + 14) * 60_000L))
        assertEquals("state captured just now", StateAge.words(-5_000))
    }

    @Test
    fun `a crash report written asks for a drain, a failed write asks for nothing`() {
        val asked = mutableListOf<String>()

        assertTrue(Result.success(File("a.json")).handOff { asked += it })
        assertFalse(Result.failure<File>(IOException("disk full")).handOff { asked += it })

        assertEquals(listOf("crash"), asked)
    }

    @Test
    fun `a drain already running or waiting is read from WorkManager's states`() {
        assertEquals(ExistingDrain.NONE, ExistingDrain.of(emptyList()))
        assertEquals(ExistingDrain.NONE, ExistingDrain.of(listOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED)))
        assertEquals(ExistingDrain.WAITING, ExistingDrain.of(listOf(WorkInfo.State.ENQUEUED)))
        assertEquals(ExistingDrain.WAITING, ExistingDrain.of(listOf(WorkInfo.State.BLOCKED)))
        assertEquals(ExistingDrain.RUNNING, ExistingDrain.of(listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING)))
    }
}
