package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.diagnostics.ReportEnd
import com.dewijones92.totum.diagnostics.ReportFate
import com.dewijones92.totum.diagnostics.WaitReason
import com.dewijones92.totum.diagnostics.WaitingReports
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.report.ReportStatusLine
import com.dewijones92.totum.ui.report.WAITING_REPORTS_TAG
import org.junit.Rule
import org.junit.Test

class OneLineSaysHowReportsStandTest {

    @get:Rule
    val compose = createComposeRule()

    private val details = WaitingReports(reports = 0, statesOnly = 1, kb = 9, willSendByItself = true)
    private val report = WaitingReports(reports = 1, statesOnly = 0, kb = 9, willSendByItself = true)

    @Test
    fun eachStageOfAReportIsOneTrueLine() {
        val stages = listOf(
            details.copy(sendingNow = true),
            details.copy(detailsWhy = WaitReason.LOW_MEMORY),
            details.copy(detailsWhy = WaitReason.NO_NETWORK),
            details.copy(percentSent = 60),
            WaitingReports.NONE.copy(newest = ReportEnd.SENT_WITH_DETAILS),
            WaitingReports.NONE.copy(newest = ReportEnd.SENT_WITHOUT_DETAILS),
            report.copy(why = WaitReason.NO_NETWORK),
        )
        compose.setContent {
            TotumTheme {
                Surface {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        stages.forEach { ReportStatusLine(ReportFate.Sent, it) }
                    }
                }
            }
        }

        compose.onAllNodesWithTag(WAITING_REPORTS_TAG).assertCountEquals(stages.size)
        compose.onNodeWithText(LOW).assertExists()
        compose.onNodeWithText("✅ Report and details sent").assertExists()
        compose.onNodeWithText("✅ Report sent. 📤 Extra details are 60% sent and go on from there").assertExists()
        TestShots.take("report-status-lines")
    }

    private companion object {
        const val LOW = "✅ Report sent. 📤 Extra details follow by themselves when the phone has memory to spare"
    }
}
