package com.dewijones92.totum.reminders.kit

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.support.KeyboardOnTheScreen
import com.dewijones92.totum.support.TypedTime
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** Since Material3 1.5 a typed 25 stays in the field, in red, while the picker still holds another hour. */
class OnlyATimeOnTheScreenCanBePickedTest {

    @get:Rule(order = KeyboardOnTheScreen.BEFORE_THE_PAGE)
    val keyboard = KeyboardOnTheScreen()

    @get:Rule
    val compose = createComposeRule()

    private val typed = TypedTime(compose, keyboard)
    private val ok get() = compose.onNodeWithTag("time-picker-ok")
    private val words = InstrumentationRegistry.getInstrumentation().targetContext
    private val justOk = words.getString(R.string.ok)
    private val picked = mutableListOf<LocalTime>()

    @Before
    fun openAtHalfPastNineAndType() {
        compose.setContent {
            TotumTheme { TimePickDialog("Usual time", LocalTime.of(9, 30), { picked += it }, onDismiss = {}) }
        }
        typed.typeInstead()
    }

    /** One text, so TalkBack says it in one go. */
    private fun okTaking(time: String) = words.getString(R.string.time_picker_ok, time)

    @Test
    fun twentyFiveInTheHoursCannotBePicked() {
        typed.typeHours("25")

        typed.assertTheHoursSay("25")
        ok.assertIsNotEnabled().assertTextEquals(justOk)
        TestShots.take("typed-25-in-the-hours")
        ok.performClick()
        assertEquals(emptyList<LocalTime>(), picked)
    }

    @Test
    fun seventyFiveInTheMinutesCannotBePicked() {
        typed.otherField()
        typed.typeMinutes("75")

        ok.assertIsNotEnabled().assertTextEquals(justOk).performClick()
        assertEquals(emptyList<LocalTime>(), picked)
    }

    @Test
    fun anEmptiedFieldCountsAsNoughtAndOkSaysSo() {
        typed.typeHours("")

        ok.assertIsEnabled().assertTextEquals(okTaking("00:30")).performClick()
        assertEquals(listOf(LocalTime.of(0, 30)), picked)
    }

    @Test
    fun afterTwentyFiveTheDialAndOkAgreeOnTheTime() {
        typed.typeHours("2")
        typed.typeHours("25")
        typed.backToTheDial()

        typed.assertTheDialSays("02")
        ok.assertIsEnabled().assertTextEquals(justOk).performClick()
        assertEquals(listOf(LocalTime.of(2, 30)), picked)
    }

    @Test
    fun aTimeThatIsTypedIsNamedOnOkAndPicked() {
        typed.otherField()
        typed.typeMinutes("45")
        typed.otherField()
        typed.typeHours("17")

        ok.assertIsEnabled().assertTextEquals(okTaking("17:45")).performClick()
        assertEquals(listOf(LocalTime.of(17, 45)), picked)
    }
}
