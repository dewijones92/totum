package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.R
import com.dewijones92.totum.diagnostics.ReportStatus.Counted
import com.dewijones92.totum.diagnostics.ReportStatus.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReportStatusTest {

    private val nothing = WaitingReports.NONE
    private val details = WaitingReports(reports = 0, statesOnly = 1, kb = 9, willSendByItself = true)
    private val report = WaitingReports(reports = 3, statesOnly = 0, kb = 9, willSendByItself = true)

    private fun details(why: WaitReason) = ReportStatus.of(ReportFate.Sent, details.copy(detailsWhy = why))

    @Test
    fun `nothing is said when nothing waits and this screen has sent nothing`() {
        assertNull(ReportStatus.of(null, nothing))
        assertNull(ReportStatus.of(null, nothing.copy(newest = ReportEnd.SENT_WITH_DETAILS)))
    }

    @Test
    fun `a report whose details wait for memory is called sent, and its details follow`() {
        assertEquals(Counted(R.plurals.report_status_details_low_memory, 1), details(WaitReason.LOW_MEMORY))
        assertEquals(Counted(R.plurals.report_status_details_low_memory, 1), details(WaitReason.OUT_OF_MEMORY))
    }

    @Test
    fun `the details say why they wait, and that they are on their way while a pass runs`() {
        assertEquals(Counted(R.plurals.report_status_details_no_network, 1), details(WaitReason.NO_NETWORK))
        assertEquals(Counted(R.plurals.report_status_details_pi_no_reply, 1), details(WaitReason.PI_NO_REPLY))
        assertEquals(Counted(R.plurals.report_status_details_pi_error, 1), details(WaitReason.PI_ERROR))
        assertEquals(Counted(R.plurals.report_status_details_not_gathered, 1), details(WaitReason.STATE_NOT_GATHERED))
        assertEquals(Counted(R.plurals.report_status_details_by_itself, 1), ReportStatus.of(null, details))
        assertEquals(
            Counted(R.plurals.report_status_details_on_their_way, 1),
            ReportStatus.of(ReportFate.Sent, details.copy(sendingNow = true)),
        )
        assertEquals(
            Counted(R.plurals.report_status_details_part_sent, 1, number = 60),
            ReportStatus.of(ReportFate.Sent, details.copy(percentSent = 60)),
        )
    }

    @Test
    fun `when sending by itself is off nothing is said to follow by itself`() {
        val off = details.copy(willSendByItself = false, detailsWhy = WaitReason.LOW_MEMORY)

        assertEquals(Counted(R.plurals.report_status_details_by_hand, 1), ReportStatus.of(ReportFate.Sent, off))
        assertEquals(
            Counted(R.plurals.settings_waiting_reports_by_hand, 3, number = 9),
            ReportStatus.of(null, report.copy(willSendByItself = false, percentSent = 60)),
        )
    }

    @Test
    fun `when the details are over the line says whether they went`() {
        assertEquals(
            Line(R.string.report_status_all_sent),
            ReportStatus.of(ReportFate.Sent, nothing.copy(newest = ReportEnd.SENT_WITH_DETAILS)),
        )
        assertEquals(
            Line(R.string.report_status_details_left_out),
            ReportStatus.of(ReportFate.Sent, nothing.copy(newest = ReportEnd.SENT_WITHOUT_DETAILS)),
        )
        assertEquals(Line(R.string.report_status_sent), ReportStatus.of(ReportFate.Sent, nothing))
    }

    @Test
    fun `a tap that finds nothing left to send never says sent, but what became of the newest report if known`() {
        val fate = UploadOutcome(sent = 0, kept = 0).fate()

        assertEquals(Line(R.string.report_status_nothing_waiting), ReportStatus.of(fate, nothing))
        assertEquals(
            Line(R.string.report_refused),
            ReportStatus.of(fate, nothing.copy(newest = ReportEnd.REFUSED)),
        )
        assertEquals(Line(R.string.report_status_sent), ReportStatus.of(fate, nothing.copy(newest = ReportEnd.SENT)))
    }

    @Test
    fun `a report that went after its screen was told it waits is no longer called waiting`() {
        val told = ReportFate.WillRetry(1, why = WaitReason.NO_NETWORK)

        assertEquals(
            Line(R.string.report_status_all_sent),
            ReportStatus.of(told, nothing.copy(newest = ReportEnd.SENT_WITH_DETAILS)),
        )
    }

    @Test
    fun `a report that has not gone is waiting, with its own reason and never one about details`() {
        assertEquals(
            Counted(R.plurals.settings_waiting_reports_by_itself, 3, number = 9),
            ReportStatus.of(ReportFate.Sent, report.copy(detailsWhy = WaitReason.LOW_MEMORY)),
        )
        assertEquals(
            Counted(R.plurals.settings_waiting_reports_no_network, 3, number = 9),
            ReportStatus.of(null, report.copy(why = WaitReason.NO_NETWORK)),
        )
        assertEquals(
            Counted(R.plurals.settings_waiting_reports_part_sent, 3, number = 60),
            ReportStatus.of(null, report.copy(percentSent = 60)),
        )
    }

    @Test
    fun `a report that was refused or not saved is said before anything about the others`() {
        assertEquals(Line(R.string.report_refused), ReportStatus.of(ReportFate.Refused(1), details))
        assertEquals(Line(R.string.report_toast_not_saved), ReportStatus.of(ReportFate.NotWritten, report))
    }

    @Test
    fun `no wording in the app calls the same report sent and waiting`() {
        val texts = Regex("<(?:string|item)[^>]*>(.*?)</(?:string|item)>")
            .findAll(File("src/main/res/values/report_strings.xml").readText()).map { it.groupValues[1] }.toList()

        assertTrue(texts.isNotEmpty())
        assertEquals(emptyList<String>(), texts.filter { "✅" in it && "wait" in it && "had been" !in it })
    }
}
