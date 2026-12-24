package com.dewijones92.totum.ui.common

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class PlacementChoiceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val prefs = InMemoryAppPreferences()
    private val chooser = PlacementChooser(prefs)

    private fun show() = composeTestRule.setContent { TotumTheme { PlacementChoiceAsk(chooser) } }

    private fun lastChosen() = SemanticsMatcher("is marked Last chosen") { node ->
        SemanticsProperties.StateDescription in node.config &&
            node.config[SemanticsProperties.StateDescription] == "Last chosen"
    }

    @Test
    fun theThreeChoicesAreOfferedWithSpokenLabelsThatCarryNoEmoji() {
        show()
        chooser.ask("artist play top songs", "An artist", count = 12) {}
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).assert(hasContentDescription("Play now"))
        composeTestRule.onNodeWithTag(PLACEMENT_AFTER_TAG).assert(hasContentDescription("Play after the current item"))
        composeTestRule.onNodeWithTag(PLACEMENT_END_TAG).assert(hasContentDescription("Add to the end of the queue"))
        composeTestRule.onNodeWithText("▶️ Now").assertExists()
        composeTestRule.onNodeWithText("⏭️ After this one").assertExists()
        composeTestRule.onNodeWithText("➕ End of queue").assertExists()
    }

    @Test
    fun theLastChoiceIsMarkedButEveryChoiceIsStillOffered() {
        prefs.setPlayPlacement(PlayPlacement.AFTER_CURRENT)
        show()
        chooser.ask("album play", "An album") {}
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_AFTER_TAG).assert(lastChosen())
        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).assert(lastChosen().not())
        composeTestRule.onNodeWithTag(PLACEMENT_END_TAG).assert(lastChosen().not())
    }

    @Test
    fun aFreshInstallMarksNowAsTheLastChoice() {
        show()
        chooser.ask("album play", "An album") {}
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).assert(lastChosen())
    }

    @Test
    fun pickingAfterThisOneCallsThroughWithThatPlacementAndRemembersIt() {
        show()
        var went: PlayPlacement? = null
        chooser.ask("local playlist play all", "A playlist", count = 3) { went = it }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_AFTER_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(PlayPlacement.AFTER_CURRENT, went)
        assertEquals(PlayPlacement.AFTER_CURRENT, prefs.settings.value.playPlacement)
        composeTestRule.onNodeWithTag(PLACEMENT_CHOICE_TAG).assertDoesNotExist()
    }

    @Test
    fun pickingEndOfQueueCallsThroughWithEnd() {
        show()
        var went: PlayPlacement? = null
        chooser.ask("album play", "An album") { went = it }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_END_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(PlayPlacement.END, went)
    }

    @Test
    fun cancellingPlaysNothingAndKeepsTheRememberedChoice() {
        prefs.setPlayPlacement(PlayPlacement.END)
        show()
        var went: PlayPlacement? = null
        chooser.ask("album play", "An album") { went = it }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Cancel").performClick()

        composeTestRule.waitForIdle()
        assertNull(went)
        assertEquals(PlayPlacement.END, prefs.settings.value.playPlacement)
        composeTestRule.onNodeWithTag(PLACEMENT_CHOICE_TAG).assertDoesNotExist()
    }

    @Test
    fun aShuffleAskCarriesTheRandomStartsTickIntoTheCall() {
        show()
        var got: Pair<PlayPlacement, Boolean>? = null
        chooser.askToShuffle("artist shuffle all songs", "An artist") { placement, random -> got = placement to random }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(RANDOM_STARTS_TAG).performClick()
        composeTestRule.onNodeWithTag(PLACEMENT_END_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(PlayPlacement.END to true, got)
        assertEquals(true, prefs.settings.value.shuffleRandomStarts)
    }

    @Test
    fun theRandomStartsTickOpensAsItWasLeft() {
        prefs.setShuffleRandomStarts(true)
        show()
        var got: Pair<PlayPlacement, Boolean>? = null
        chooser.askToShuffle("artist shuffle all songs", "An artist") { placement, random -> got = placement to random }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(PlayPlacement.NOW to true, got)
    }

    @Test
    fun cancellingAShuffleDialogLeavesTheRememberedRandomStartsTickAlone() {
        prefs.setShuffleRandomStarts(true)
        show()
        chooser.askToShuffle("artist shuffle all songs", "An artist") { _, _ -> }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(RANDOM_STARTS_TAG).performClick()
        composeTestRule.onNodeWithText("Cancel").performClick()

        composeTestRule.waitForIdle()
        assertEquals(true, prefs.settings.value.shuffleRandomStarts)
    }

    @Test
    fun theShortsChoiceIsOnlyOfferedWhenTheSourceHasShorts() {
        show()
        chooser.askToShuffle("shuffle all", "A podcast") { _, _ -> }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("Cancel").performClick()

        chooser.ask("album play", "An album") {}
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("Cancel").performClick()

        chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).assertExists()
        composeTestRule.onNodeWithTag(PLACEMENT_CHOICE_TAG).assertExists()
    }

    @Test
    fun theShortsTickOpensTickedWhenItWasLastLeftTicked() {
        prefs.setShuffleIncludeShorts(true)
        show()
        var got: Triple<PlayPlacement, Boolean, Boolean>? = null
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
            got = Triple(placement, random, shorts)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(Triple(PlayPlacement.NOW, false, true), got)
    }

    @Test
    fun theShortsTickIsRememberedFromOneDialogToTheNextTickedOrUnticked() {
        show()
        val answers = mutableListOf<Boolean>()
        fun askAndPick(toggleShorts: Boolean) {
            chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, shorts -> answers += shorts }
            composeTestRule.waitForIdle()
            if (toggleShorts) composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).performClick()
            composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()
            composeTestRule.waitForIdle()
        }

        askAndPick(toggleShorts = true)
        askAndPick(toggleShorts = false)
        askAndPick(toggleShorts = true)
        askAndPick(toggleShorts = false)

        assertEquals(listOf(true, true, false, false), answers)
        assertEquals(false, prefs.settings.value.shuffleIncludeShorts)
    }

    @Test
    fun cancellingTheShortsDialogLeavesTheRememberedTickAlone() {
        prefs.setShuffleIncludeShorts(true)
        show()
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).performClick()
        composeTestRule.onNodeWithText("Cancel").performClick()

        composeTestRule.waitForIdle()
        assertEquals(true, prefs.settings.value.shuffleIncludeShorts)
    }

    @Test
    fun aFreshInstallStartsTheShortsTickUnticked() {
        show()
        var got: Triple<PlayPlacement, Boolean, Boolean>? = null
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
            got = Triple(placement, random, shorts)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(Triple(PlayPlacement.NOW, false, false), got)
    }

    @Test
    fun nowWithShortsIncludedCallsThroughWithBothAnswers() {
        show()
        var got: Triple<PlayPlacement, Boolean, Boolean>? = null
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
            got = Triple(placement, random, shorts)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).performClick()
        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(Triple(PlayPlacement.NOW, false, true), got)
        composeTestRule.onNodeWithTag(PLACEMENT_CHOICE_TAG).assertDoesNotExist()
    }

    @Test
    fun shortsAndRandomStartsAreBothCarriedIntoTheCall() {
        show()
        var got: Triple<PlayPlacement, Boolean, Boolean>? = null
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
            got = Triple(placement, random, shorts)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(INCLUDE_SHORTS_TAG).performClick()
        composeTestRule.onNodeWithTag(RANDOM_STARTS_TAG).performClick()
        composeTestRule.onNodeWithTag(PLACEMENT_END_TAG).performClick()

        composeTestRule.waitForIdle()
        assertEquals(Triple(PlayPlacement.END, true, true), got)
        assertEquals(true, prefs.settings.value.shuffleRandomStarts)
    }

    @Test
    fun aRadiosQuestionAsksHowVariedItShouldBeAndRemembersTheAnswer() {
        show()
        var went: PlayPlacement? = null
        val scope = CoroutineScope(Dispatchers.Main)
        scope.launch { went = chooser.pick("radio start", "Feeling Good", offersVariety = true) }
        composeTestRule.waitUntil {
            composeTestRule.onAllNodesWithTag(RADIO_VARIETY_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(radioVarietyTag(RadioVariety.BALANCED)).assertIsSelected()
        TestShots.take("radio-start-question")

        composeTestRule.onNodeWithTag(radioVarietyTag(RadioVariety.ADVENTUROUS)).performScrollTo().performClick()
        composeTestRule.onNodeWithTag(PLACEMENT_NOW_TAG).performScrollTo().performClick()

        composeTestRule.waitUntil { went != null }
        assertEquals(PlayPlacement.NOW, went)
        assertEquals(RadioVariety.ADVENTUROUS, prefs.settings.value.radioVariety)
        scope.cancel()
    }

    @Test
    fun anAlbumsQuestionDoesNotAskHowVariedItShouldBe() {
        show()
        chooser.ask("album play", "An album") {}
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PLACEMENT_CHOICE_TAG).assertExists()
        composeTestRule.onNodeWithTag(RADIO_VARIETY_TAG).assertDoesNotExist()
    }

    @Test
    fun aPlainAskHasNoRandomStartsTick() {
        show()
        chooser.ask("album play", "An album") {}
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(RANDOM_STARTS_TAG).assertDoesNotExist()
    }
}
