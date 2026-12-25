package com.dewijones92.totum.ui.stats

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.phoneToday
import com.dewijones92.totum.stats.phoneTrend
import com.dewijones92.totum.stats.unlockNudgeTotals
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class PhoneUseStatsWordsTest {

    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.systemDefault()
    private val wednesday = LocalDate.of(2026, 10, 14)
    private val now = wednesday.atTime(18, 0).atZone(zone).toInstant()

    private fun at(hour: Int, minute: Int): Instant = wednesday.atTime(hour, minute).atZone(zone).toInstant()

    private fun show(readUntil: Instant?) {
        val events = listOf(
            StatEvent.PhoneScreen(at(10, 0).toEpochMilli(), on = true),
            StatEvent.PhoneUnlock(at(10, 0).toEpochMilli(), "com.dewijones92.totum"),
        )
        val page = StatsViewModel.PhonePage(
            accessGranted = readUntil == null,
            readUntil = readUntil,
            today = phoneToday(events, now, zone, screenOnNow = true, readUntil),
            trend = phoneTrend(events, 30, now, zone, screenOnNow = true, readUntil),
            firstApps = emptyList(),
            nudges = unlockNudgeTotals(events, 0),
        )
        compose.setContent {
            TotumTheme(darkTheme = false) {
                LazyColumn(Modifier.testTag(LIST)) {
                    phoneUse(page, byTime = true, PhoneUseActions({}, {}, {}, {}, { it }))
                }
            }
        }
    }

    @Test
    fun withUsageAccessOffItSaysUntilWhenItCounted() {
        show(readUntil = at(10, 2))

        val said = "⏸️ Counted until Wed 14 Oct, 10:02, usage access is off"
        compose.onNodeWithTag(LIST).performScrollToNode(hasText(said))
        compose.onNodeWithText(said).assertIsDisplayed()
        TestShots.take("phone-use-counted-until", withoutToasts = true)
    }

    @Test
    fun theAverageSaysHowManyDaysItCounted() {
        show(readUntil = null)

        val said = "📊 Average a day, over the 1 day counted"
        compose.onNodeWithTag(LIST).performScrollToNode(hasText(said))
        compose.onNodeWithText(said).assertIsDisplayed()
        TestShots.take("phone-use-average", withoutToasts = true)
    }

    private companion object {
        const val LIST = "phone-use-list"
    }
}
