package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.CarriedOn
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.scrollListTo
import com.dewijones92.totum.ui.scrollListToText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class ALaterItemSaysWhereItStartsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun entry(id: String, title: String) = TargetEntry(
        BackupItem(
            id,
            "feed",
            title,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
        addedBy = MY_PHONE,
    )

    private fun deck(sentBy: String?, before: Int = 0) = TargetState(
        Target("lg", "Soundbar", TargetKind.SPEAKER),
        (1..before).map { entry("before$it", "Letters home, part $it") } + listOf(
            entry("a", "The long walk home"),
            entry("b", "Rivers of the north"),
            entry("c", "A night at the observatory"),
        ),
        at = before,
        playing = true,
        positionMs = REACHED_MS,
        durationMs = LENGTH_MS,
        startsAt = mapOf("b" to LATER_MS),
        carriedOn = CarriedOn("a", CARRIED_MS, sentBy),
    )

    private class Opened(val pi: EditingPi, val container: FakeAppContainer)

    private fun open(deck: TargetState, fontScale: Float = 1f): Opened {
        val pi = EditingPi(deck)
        val container = FakeAppContainer(targetsApi = pi)
        container.targets.select("lg")
        runBlocking { container.targets.refresh("test") }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                TotumTheme { QueueScreen(container) }
            }
        }
        compose.waitForIdle()
        return Opened(pi, container)
    }

    private fun show(sentBy: String? = MY_PHONE, fontScale: Float = 1f): EditingPi {
        val pi = open(deck(sentBy), fontScale).pi
        compose.scrollListTo(hasTestTag(CARRIED_ON_TAG), hasTestTag(QUEUE_LIST_TAG))
        compose.waitForIdle()
        return pi
    }

    @Test
    fun theRowOfALaterItemSaysWhereItStartsAndTheOthersSayNothing() {
        show()

        compose.scrollListToText(STARTS_AT, hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithText(STARTS_AT).assertIsDisplayed()
        TestShots.take("later-row")
    }

    @Test
    fun whatPlaysSaysWhereItCarriedOnFromAndGoesToTheStartOnATap() {
        val pi = show()
        compose.onNodeWithTag(CARRIED_ON_TAG)
            .assertTextEquals(CARRIED_ON)
            .assertIsDisplayed()
        TestShots.take("later-carried-on")

        compose.onNodeWithText(FROM_THE_START).performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(listOf(TargetControl(TargetAction.SEEK, positionMs = 0)), pi.controls.toList())
    }

    @Test
    fun farDownAQueueThePlayingRowSaysItWithoutScrollingAndNoLongerOnceItIsOver() {
        val opened = open(deck(MY_PHONE, before = 12))
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(CARRIED_ON_TAG).fetchSemanticsNodes().isEmpty() && rowsThatSay(CARRIED_ON) == 1
        }

        compose.onNodeWithText(CARRIED_ON, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("later-carried-on-row")

        opened.pi.deck = opened.pi.deck.copy(carriedOn = null)
        runBlocking { opened.container.targets.refresh("test") }
        compose.waitUntil(WAIT_MS) { rowsThatSay(CARRIED_ON) == 0 }
        compose.onNodeWithText("The long walk home").assertIsDisplayed()
    }

    private fun rowsThatSay(words: String): Int =
        compose.onAllNodesWithText(words, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun aPlaceFromAnotherPhoneNamesThatPhone() {
        show(sentBy = "Kitchen phone")

        compose.onNodeWithTag(CARRIED_ON_TAG)
            .assertTextEquals("▶️ Carried on from 12:00, the place on Kitchen phone")
        TestShots.take("later-carried-on-other-phone")
    }

    @Test
    fun aPlaceTheDeviceItselfReachedSaysSo() {
        show(sentBy = null)

        compose.onNodeWithTag(CARRIED_ON_TAG)
            .assertTextEquals("▶️ Carried on from 12:00, where it was left here")
        TestShots.take("later-carried-on-left-here")
    }

    @Test
    fun inLargeTextTheLineAndItsButtonAreWhole() {
        show(fontScale = 2f)
        compose.onNodeWithText(FROM_THE_START).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(CARRIED_ON_TAG).assertIsDisplayed()
        TestShots.take("later-carried-on-large")

        assertWhole(CARRIED_ON_TAG)
    }

    @Test
    fun inLargeTextTheRowIsWhole() {
        show(fontScale = 2f)

        compose.scrollListToText(STARTS_AT, hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithText(STARTS_AT).assertIsDisplayed()
        TestShots.take("later-row-large")
    }

    private fun assertWhole(tag: String) {
        val laidOut = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(laidOut)
        assertFalse("the end of the line is cut off", laidOut.single().hasVisualOverflow)
    }

    private companion object {
        const val MY_PHONE = "Fake phone"
        const val CARRIED_ON = "▶️ Carried on from 12:00, your place on this phone"
        const val STARTS_AT = "▶️ Starts at 30:00"
        const val FROM_THE_START = "⏮️ From the start"
        const val CARRIED_MS = 720_000L
        const val REACHED_MS = 840_000L
        const val LATER_MS = 1_800_000L
        const val LENGTH_MS = 3_600_000L
        const val WAIT_MS = 10_000L
    }
}
