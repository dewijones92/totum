package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.music.RadioTuning
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.radioVarietyTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TuneTheRadioTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val moods = listOf("Energise", "Feel good", "Romance", "Sleep", "Focus", "Commute")
    private var applied: Pair<RadioVariety, String?>? = null

    private fun show(tuning: RadioTuning, liveRadio: Boolean = true) = composeTestRule.setContent {
        TotumTheme {
            var open by remember { mutableStateOf(false) }
            Column {
                GroupHeader(
                    GroupHeaderModel(
                        groupId = tuning.groupId,
                        isFirstRun = true,
                        title = tuning.title,
                        count = 12,
                        collapsed = false,
                        containsNowPlaying = true,
                        draggable = false,
                        liveRadio = liveRadio,
                    ),
                    GroupHeaderActions(
                        onToggle = {},
                        onRemove = {},
                        onMove = {},
                        onShuffle = {},
                        onShuffleAndPlay = {},
                        onTune = { open = true },
                    ),
                    drag = null,
                )
            }
            if (open) {
                TuneSheet(tuning, RadioVariety.BALANCED, onDismiss = { open = false }) { variety, mood ->
                    applied = variety to mood
                    open = false
                }
            }
        }
    }

    @Test
    fun theTuneButtonOpensTheSheetAndRetuningPassesOnBothAnswers() {
        show(RadioTuning("radio:RDAMVMlive", "Radio · Feeling Good", moods, mood = null))
        composeTestRule.onNodeWithTag(QUEUE_GROUP_TUNE_TAG).assertIsDisplayed()
        TestShots.take("radio-tune-header")

        composeTestRule.onNodeWithTag(QUEUE_GROUP_TUNE_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(radioVarietyTag(RadioVariety.BALANCED)).assertIsSelected()
        composeTestRule.onNodeWithTag(TUNE_ANY_MOOD_TAG).assertIsSelected()
        TestShots.take("radio-tune-sheet")

        composeTestRule.onNodeWithTag(radioVarietyTag(RadioVariety.ADVENTUROUS)).performScrollTo().performClick()
        composeTestRule.onNodeWithTag(tuneMoodTag("Sleep")).performScrollTo().performClick()
        composeTestRule.onNodeWithTag(tuneMoodTag("Sleep")).assertIsSelected()
        composeTestRule.onNodeWithTag(TUNE_APPLY_TAG).assertIsDisplayed().performClick()

        composeTestRule.waitForIdle()
        assertEquals(RadioVariety.ADVENTUROUS to "Sleep", applied)
        composeTestRule.onNodeWithTag(TUNE_SHEET_TAG).assertDoesNotExist()
    }

    @Test
    fun theStopsAreSpokenWithoutTheirEmoji() {
        show(RadioTuning("radio:RDAMVMlive", "Radio · Feeling Good", emptyList(), mood = null))

        composeTestRule.onNodeWithTag(QUEUE_GROUP_TUNE_TAG).assert(hasContentDescription("Tune Radio · Feeling Good"))
        composeTestRule.onNodeWithTag(QUEUE_GROUP_TUNE_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(radioVarietyTag(RadioVariety.FAMILIAR))
            .assert(hasContentDescription("Familiar. ", substring = true))
        composeTestRule.onNodeWithTag(TUNE_ANY_MOOD_TAG).assertDoesNotExist()
    }

    @Test
    fun aRadioThatIsNoLongerLiveCannotBeTuned() {
        show(RadioTuning("radio:RDAMVMold", "Radio · Christmas", moods, mood = null), liveRadio = false)

        composeTestRule.onNodeWithTag(QUEUE_GROUP_TUNE_TAG).assertDoesNotExist()
    }
}
