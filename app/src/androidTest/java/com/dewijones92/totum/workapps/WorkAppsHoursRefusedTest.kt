package com.dewijones92.totum.workapps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.dailyalarms.QuietGroup
import com.dewijones92.totum.reminders.DayHours
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkAppsHoursRefusedTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun hoursThatEndBeforeTheyStartAreNotSavedAndTheRowSaysWhy() {
        val saved = mutableListOf<DayHours?>()
        compose.setContent {
            TotumTheme {
                Surface {
                    Column(Modifier.padding(top = 48.dp, start = 16.dp, end = 16.dp)) {
                        DayRow("work", "Monday", DayHours(22 * 60, 6 * 60), QuietGroup.DEFAULT_DAY) { saved += it }
                    }
                }
            }
        }

        compose.onNodeWithTag("work-apps-start-work-Monday").performClick()
        compose.onNodeWithTag("time-picker-ok").performClick()

        compose.onNodeWithText(context.getString(R.string.work_apps_hours_refused)).assertIsDisplayed()
        assertEquals(emptyList<DayHours?>(), saved)
        TestShots.take("work-apps-hours-refused")
    }

    @Test
    fun aDaySwitchedOnGetsTheHoursItIsOffered() {
        val saved = mutableListOf<DayHours?>()
        val offered = QuietGroup.NEW_GROUP_DAY
        compose.setContent {
            TotumTheme {
                Column(Modifier.padding(top = 48.dp)) { DayRow("social", "Monday", null, offered) { saved += it } }
            }
        }

        compose.onNodeWithTag("work-apps-day-social-Monday").performClick()

        compose.runOnIdle { assertEquals(listOf<DayHours?>(offered), saved) }
    }
}
