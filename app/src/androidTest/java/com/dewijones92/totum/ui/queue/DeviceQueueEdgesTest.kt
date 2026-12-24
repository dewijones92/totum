package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.scrollListToText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeviceQueueEdgesTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun entry(id: String, title: String = "Item $id") = TargetEntry(
        BackupItem(
            id,
            "feed",
            title,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
    )

    private fun show(pi: EditingPi) {
        val container = FakeAppContainer(targetsApi = pi)
        container.targets.select("lg")
        runBlocking { container.targets.refresh("test") }
        compose.setContent { TotumTheme { QueueScreen(container) } }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(QUEUE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun deck(vararg entries: TargetEntry, at: Int = 0) =
        TargetState(Target("lg", "Soundbar", TargetKind.SPEAKER), entries.toList(), at = at, playing = true)

    private fun text(id: Int) = context.getString(id)

    @Test
    fun aListThatNamesOneItemTwiceShowsItOnce() {
        show(EditingPi(deck(entry("a"), entry("b"), entry("a"), entry("c"))))

        compose.onAllNodesWithText("Item a").assertCountEquals(1)
        compose.scrollListToText("Item c", hasTestTag(QUEUE_LIST_TAG))
    }

    @Test
    fun anOlderHomeServerIsSentTheOrderAndSaysWhenItCannotDoMore() {
        val pi = EditingPi(deck(entry("a"), entry("b"), entry("c")), version = 0)
        show(pi)

        menuOfTheLastRow("c", R.string.queue_move_to_top)
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(TargetAction.RESTORE_ORDER, pi.controls.single().action)
        assertEquals(listOf("c", "a", "b"), pi.controls.single().itemIds)

        menuOfTheLastRow("b", R.string.queue_play_instead)
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText(HomePiCall.NEEDS_UPDATING).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("nothing more is sent", 1, pi.controls.size)
    }

    @Test
    fun aRowRemovedOnAnOlderHomeServerSaysSoAndOffersNoUndo() {
        val pi = EditingPi(deck(entry("a"), entry("b"), entry("c")), version = 0)
        show(pi)

        menuOfTheLastRow("c", R.string.queue_remove)
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText(text(R.string.queue_removed)).fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(TargetAction.REMOVE, pi.controls.single().action)
        compose.onAllNodesWithText(text(R.string.queue_undo)).assertCountEquals(0)
    }

    private fun menuOfTheLastRow(id: String, action: Int) {
        compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
        compose.onAllNodesWithContentDescription(text(R.string.queue_menu)).onLast().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(action)).performScrollTo().performClick()
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
