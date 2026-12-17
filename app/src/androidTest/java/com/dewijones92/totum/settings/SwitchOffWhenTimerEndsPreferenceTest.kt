package com.dewijones92.totum.settings

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.SwitchOffSource
import com.dewijones92.totum.data.targets.TargetSleep
import com.dewijones92.totum.data.targets.switchOffBox
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SwitchOffWhenTimerEndsPreferenceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun leaveNothingBehind() {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun preferences() = SharedPrefsAppPreferences(context, PREFS)

    private fun boxAfterARestart(sleep: TargetSleep? = null) =
        switchOffBox(sleep, "lg-tv" in preferences().settings.value.switchOffTargets)

    @Test
    fun aFreshStoreLeavesEveryTargetUnticked() {
        assertEquals(emptySet<String>(), preferences().settings.value.switchOffTargets)
        assertEquals(SwitchOffBox(false, SwitchOffSource.SAVED_PREFERENCE), boxAfterARestart())
    }

    @Test
    fun aTickedBoxIsStillTickedWhenTheAppIsOpenedAgain() {
        preferences().setSwitchOffWhenTimerEnds("lg-tv", true)

        assertEquals(SwitchOffBox(true, SwitchOffSource.SAVED_PREFERENCE), boxAfterARestart())
    }

    @Test
    fun anUntickIsKeptTooAndOtherTargetsAreLeftAlone() {
        preferences().setSwitchOffWhenTimerEnds("lg-tv", true)
        preferences().setSwitchOffWhenTimerEnds("kodi", true)
        preferences().setSwitchOffWhenTimerEnds("lg-tv", false)

        assertEquals(setOf("kodi"), preferences().settings.value.switchOffTargets)
        assertEquals(SwitchOffBox(false, SwitchOffSource.SAVED_PREFERENCE), boxAfterARestart())
    }

    @Test
    fun anArmedTimerStillWinsOverTheSavedChoiceAfterARestart() {
        preferences().setSwitchOffWhenTimerEnds("lg-tv", false)
        val armed = TargetSleep(SleepKind.AFTER_TIME, remainingMs = 900_000, switchesOff = true)

        assertEquals(SwitchOffBox(true, SwitchOffSource.PI_TIMER), boxAfterARestart(armed))
    }

    private companion object {
        const val PREFS = "switch_off_when_timer_ends_test_settings"
    }
}
