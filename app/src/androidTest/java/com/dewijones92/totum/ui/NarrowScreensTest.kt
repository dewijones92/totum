package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.dailyalarms.DailyAlarm
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.DailyAlarmsScreen
import com.dewijones92.totum.dailyalarms.InMemoryDailyAlarmStore
import com.dewijones92.totum.dailyalarms.NoDailyAlarmPorts
import com.dewijones92.totum.dailyalarms.QuietGroup
import com.dewijones92.totum.dailyalarms.WorkAppsSettings
import com.dewijones92.totum.stats.Bar
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.stats.BarChart
import com.dewijones92.totum.ui.stats.Heatmap
import com.dewijones92.totum.ui.stats.STATS_LABELS_TAG
import com.dewijones92.totum.ui.stats.heatmapDayTag
import com.dewijones92.totum.workapps.InMemoryWorkAppsStore
import com.dewijones92.totum.workapps.WorkAppsQuiet
import com.dewijones92.totum.workapps.WorkAppsQuietScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant

class NarrowScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val at = Instant.parse("2026-10-05T10:00:00Z")

    @Composable
    private fun Sized(letters: Float, width: Dp = NARROW, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, letters)) {
            TotumTheme(darkTheme = false) { Surface { Box(Modifier.requiredWidth(width)) { content() } } }
        }
    }

    private fun alarmsPage(letters: Float) = DailyAlarmController(
        InMemoryDailyAlarmStore(listOf(DailyAlarm("pickup", days = DailyAlarm.EVERY_DAY, enabled = true))),
        NoDailyAlarmPorts,
        clock = { at },
    ).also { alarms -> compose.setContent { Sized(letters) { DailyAlarmsScreen(alarms, onBack = {}) } } }

    private fun assertEveryDayIsAWholeCircle() = DayOfWeek.entries.forEach { day ->
        compose.onNodeWithTag("dailyalarm-day-pickup-$day").performScrollTo()
            .assertWidthIsEqualTo(CIRCLE).assertHeightIsEqualTo(CIRCLE)
    }

    @Test
    fun everyDayOfAnAlarmIsAWholeCircleAndSundayCanBeTapped() {
        val alarms = alarmsPage(ORDINARY)

        assertEveryDayIsAWholeCircle()
        TestShots.take("narrow-alarm-days")

        compose.onNodeWithTag("dailyalarm-day-pickup-SUNDAY").performClick().assertIsOff()
        assertEquals(DailyAlarm.EVERY_DAY - DayOfWeek.SUNDAY, alarms.view.value.alarms.single().days)
    }

    @Test
    fun withTheLargestLettersToo() {
        alarmsPage(LARGEST)

        assertEveryDayIsAWholeCircle()
        TestShots.take("narrow-alarm-days-largest-letters")
    }

    private fun charts(letters: Float) = compose.setContent {
        Sized(letters) {
            Column(Modifier.padding(top = BELOW_THE_CLOCK)) {
                BarChart(hours, false, R.plurals.stats_plays) {}
                Heatmap(lateEvenings)
            }
        }
    }

    @Test
    fun theHoursUnderAChartStayWholeWords() {
        charts(ORDINARY)
        TestShots.take("narrow-charts")
    }

    @Test
    fun theHoursUnderAChartStayWholeWordsWithTheLargestLetters() {
        charts(LARGEST)
        TestShots.take("narrow-charts-largest-letters")
    }

    @Test
    fun theLabelsOfANarrowChartAreOneLineHighAsUnderAWideOne() {
        compose.setContent {
            Column {
                Sized(LARGEST) { BarChart(hours, false, R.plurals.stats_plays) {} }
                Sized(LARGEST, ONE_BAR_IS_WIDE) { BarChart(hours.take(1), false, R.plurals.stats_plays) {} }
            }
        }

        val (narrow, wide) = compose.onAllNodesWithTag(STATS_LABELS_TAG).fetchSemanticsNodes().map { it.size.height }
        assertEquals(wide, narrow)
    }

    @Test
    fun theLastHourOfTheDayIsStillInTheGrid() {
        var full = Color.Unspecified
        compose.setContent {
            Sized(LARGEST) {
                full = MaterialTheme.colorScheme.primary
                Heatmap(lateEvenings)
            }
        }

        val monday = compose.onNodeWithTag(heatmapDayTag(0)).captureToImage().toPixelMap()
        assertEquals(full, monday[monday.width - FROM_THE_EDGE_PX, monday.height / 2])
    }

    @Test
    fun theHoursOfAQuietGroupWithTheLargestLetters() {
        val workApps = WorkAppsQuiet(
            InMemoryWorkAppsStore(WorkAppsSettings(enabled = true, groups = listOf(QuietGroup.work()))),
            accessGranted = { true },
            onChanged = {},
            clock = { at },
        )
        compose.setContent { Sized(LARGEST) { WorkAppsQuietScreen(workApps, onBack = {}) } }

        compose.onNodeWithTag("work-apps-start-work-Wednesday").performScrollTo()
        TestShots.take("narrow-work-apps-hours-largest-letters")
        listOf("Monday", "Wednesday", "17:30").forEach { word ->
            compose.onAllNodesWithText(word, useUnmergedTree = true).fetchSemanticsNodes().forEach {
                assertEquals("lines of $word", 1, it.linesOfText())
            }
        }
    }

    private fun SemanticsNode.linesOfText(): Int {
        val drawn = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action?.invoke(drawn)
        return drawn.single().lineCount
    }

    private companion object {
        val NARROW = 320.dp
        val ONE_BAR_IS_WIDE = 300.dp
        val CIRCLE = 36.dp
        val BELOW_THE_CLOCK = 40.dp
        const val ORDINARY = 1f
        const val LARGEST = 2f
        const val FROM_THE_EDGE_PX = 4
        val hours = List(24) { Bar("2026-10-05-$it", "%02d".format(it), it % 5, 0) }
        val lateEvenings = List(7) { day -> List(24) { if (it == 23) 3_600_000L else if (it == day) 600_000L else 0L } }
    }
}
