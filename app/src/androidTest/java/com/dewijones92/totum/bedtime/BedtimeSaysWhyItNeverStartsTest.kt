package com.dewijones92.totum.bedtime

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.reminders.BedtimeSettings
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek

@RunWith(AndroidJUnit4::class)
class BedtimeSaysWhyItNeverStartsTest {

    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(Dispatchers.Main)

    @After
    fun tidy() = scope.cancel()

    private fun show(settings: BedtimeSettings) {
        val controller = FakePlaybackController()
        val timer = SleepTimer(controller, scope)
        val bedtime = Bedtime(InMemoryBedtimeStore(settings), timer, controller.state, { false }, scope)
        compose.setContent { TotumTheme(darkTheme = false) { BedtimeScreen(bedtime, onBack = {}) } }
    }

    @Test
    fun switchingOffTheLastNightSaysThatNoNightIsChosen() {
        show(BedtimeSettings(enabled = true, nights = setOf(DayOfWeek.MONDAY)))

        compose.onNodeWithTag("bedtime-night-MONDAY").performScrollTo().performClick()

        compose.onNodeWithTag("bedtime-status").performScrollTo()
            .assertTextEquals("⚠️ Switched on, but no night is chosen, so it never starts")
        TestShots.take("bedtime-no-night-chosen")
    }

    @Test
    fun theSameStartAndEndSaysSo() {
        show(BedtimeSettings(enabled = true, startMinuteOfDay = 1_320, wakeMinuteOfDay = 1_320))

        compose.onNodeWithTag("bedtime-status").performScrollTo()
            .assertTextEquals("⚠️ Switched on, but it starts and ends at 22:00, so it never starts")
        TestShots.take("bedtime-starts-when-it-ends")
    }
}
