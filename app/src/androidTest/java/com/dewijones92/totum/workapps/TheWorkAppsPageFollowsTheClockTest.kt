package com.dewijones92.totum.workapps

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.dailyalarms.QuietGroup
import com.dewijones92.totum.dailyalarms.WorkAppsSettings
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TheWorkAppsPageFollowsTheClockTest {

    @get:Rule
    val compose = createComposeRule()

    private val monday = LocalDate.of(2026, 10, 5)
    private var now = at(17, 29)

    private fun at(hour: Int, minute: Int): Instant =
        monday.atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant()

    private fun open(group: QuietGroup = QuietGroup.work()) {
        val workApps = WorkAppsQuiet(
            InMemoryWorkAppsStore(WorkAppsSettings(enabled = true, groups = listOf(group))),
            accessGranted = { true },
            onChanged = {},
            clock = { now },
        )
        compose.setContent { TotumTheme { WorkAppsQuietScreen(workApps, onBack = {}) } }
    }

    private fun assertItSays(line: String) {
        compose.onNodeWithTag("work-apps-status").assertTextEquals("💼 Work apps $line")
        compose.onNodeWithTag("work-apps-line-work").assertTextEquals(line)
    }

    private fun twoMinutesPass() {
        now += Duration.ofMinutes(2)
        compose.mainClock.advanceTimeBy(Duration.ofMinutes(1).toMillis())
    }

    @Test
    fun leftOpenPastTheEndOfTheDayBothLinesSayItIsQuietNow() {
        open()
        assertItSays("🔔 On until 17:30")

        twoMinutesPass()

        assertItSays("🔕 Quiet until 09:00 Tue")
    }

    @Test
    fun leftOpenPastTheEndOfAPauseItOffersToPauseAgain() {
        now = at(19, 59)
        open(QuietGroup.work().copy(pausedUntil = at(20, 0)))
        compose.onNodeWithTag("work-apps-paused-work").assertExists()

        twoMinutesPass()

        compose.onNodeWithTag("work-apps-paused-work").assertDoesNotExist()
        compose.onNodeWithTag("work-apps-pause-next-day-work").assertExists()
    }
}
