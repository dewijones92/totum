package com.dewijones92.totum.ui.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.R
import com.dewijones92.totum.stats.Bar
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TheStatsChartsSpeakTest {

    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val days = listOf(
        Bar("2026-12-22", "22", 4, 3_600_000),
        Bar("2026-12-23", "23", 0, 0),
        Bar("2026-12-24", "24", 1, 600_000),
    )

    private fun show(byHours: Boolean = false) = compose.setContent {
        TotumTheme(darkTheme = false) {
            Column {
                BarChart(days, byHours, R.plurals.stats_plays) { opened += it.key }
                Heatmap(List(7) { day -> List(24) { if (day == 0 && it == 8) 3_600_000L else 0L } })
            }
        }
    }

    @Test
    fun aBarSaysItsDayAndCountAndOpensWithoutBeingAimedAt() {
        show()

        compose.onNodeWithContentDescription("Tuesday 22 December, 4 plays").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wednesday 23 December, 0 plays").assertIsDisplayed()
        compose.onNodeWithContentDescription("Thursday 24 December, 1 play")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(listOf("2026-12-24"), opened) }
        compose.onAllNodesWithText("24").assertCountEquals(0)
        TestShots.take("stats-charts")
    }

    @Test
    fun aTapAboveAShortBarStillOpensIt() {
        show(byHours = true)

        compose.onNodeWithContentDescription("Thursday 24 December, 10m")
            .performTouchInput { click(topCenter + Offset(0f, 4f)) }
        compose.runOnIdle { assertEquals(listOf("2026-12-24"), opened) }
    }

    @Test
    fun eachDayOfTheHeatmapIsOneSentence() {
        show()

        compose.onNodeWithContentDescription("Monday: 1h 00m in all, most of it from 08:00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tuesday: nothing").assertIsDisplayed()
    }
}
