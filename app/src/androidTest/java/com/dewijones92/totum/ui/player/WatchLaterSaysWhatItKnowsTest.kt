package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.tell.AccountChange
import com.dewijones92.totum.tell.refused
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class WatchLaterSaysWhatItKnowsTest {

    @get:Rule
    val compose = createComposeRule()

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private var mark by mutableStateOf(WatchLaterMark.NOT_READ)
    private var seen = 0
    private var taps = 0

    private fun show() = compose.setContent {
        TotumTheme {
            Box(Modifier.systemBarsPadding()) {
                WatchActionButtons(
                    WatchActions.ReadOnly.copy(
                        canAct = true,
                        watchLater = mark,
                        onToggleWatchLater = { taps++ },
                        onWatchLaterSeen = { seen++ },
                    ),
                )
            }
        }
    }

    private val saysNotKnown = SemanticsMatcher.expectValue(
        SemanticsProperties.StateDescription,
        resources.getString(R.string.watch_later_not_known),
    )

    private fun button(description: Int) = compose.onNodeWithContentDescription(resources.getString(description))

    @Test
    fun theButtonAsksWhenItIsSeenAndSaysNeitherUntilTheAnswerIsThere() {
        show()
        compose.waitForIdle()
        assertEquals("asked as it came on the screen", 1, seen)
        button(R.string.watch_later_save).assertIsDisplayed().assert(saysNotKnown)
        TestShots.take("watch-later-not-known")

        mark = WatchLaterMark.SAVED
        button(R.string.watch_later_take_out).assertIsDisplayed().assert(!saysNotKnown).performClick()
        assertEquals(1, taps)
        TestShots.take("watch-later-saved")

        mark = WatchLaterMark.NOT_SAVED
        button(R.string.watch_later_save).assertIsDisplayed().assert(!saysNotKnown)
    }

    @Test
    fun eachRefusalNamesTheVideoAndIsWordedByItself() {
        val said = AccountChange.entries.map { resources.refused(it, "A made-up title") }

        assertEquals(said.size, said.toSet().size)
        said.forEach { assertEquals("$it names it once", 2, it.split("A made-up title").size) }
        assertFalse("no name, and still a sentence", "null" in resources.refused(AccountChange.LIKE, null))
    }
}
