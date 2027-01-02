package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TargetPlayerHost
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.family.ASLEEP_TAG
import com.dewijones92.totum.ui.scrollListToText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** ADR 344 on the one queue page: what is said there besides the queue itself. */
class TheQueueOfADeviceSomebodyHoldsTest {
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

    private val tablet = TargetState(
        Target("tablet", "Example Tablet", TargetKind.OWN_DEVICE),
        listOf(entry("a"), entry("b"), entry("phone:audio:c", "Item c").copy(onlyThere = true)),
        at = 0,
        playing = true,
        switchedOnByHand = true,
        heardAgoMs = 0,
    )

    private fun show(state: TargetState) {
        val container = FakeAppContainer(targetsApi = EditingPi(state))
        runBlocking { container.targets.refresh("test") }
        container.targets.select("tablet")
        compose.setContent {
            TotumTheme {
                Surface(Modifier.fillMaxSize()) {
                    QueueScreen(container, Modifier.safeDrawingPadding())
                }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(QUEUE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun text(id: Int, vararg with: Any) = context.getString(id, *with)

    @Test
    fun itSaysThatItPlaysOnATvAndWhatOnlyItHas() {
        show(tablet.copy(through = "Example TV"))
        compose.onNodeWithText(text(R.string.family_plays_through, "Example TV")).assertExists()
        compose.onAllNodesWithTag(ASLEEP_TAG).assertCountEquals(0)
        TestShots.take("family-queue-on-a-tv")
        compose.onNodeWithText(text(R.string.queue_now_playing)).assertExists()
        compose.scrollListToText("Item c", hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithText("Item c")
            .assert(hasText(text(R.string.family_only_there)))
            .assert(!hasText(text(R.string.kept_not_saved)))
            .assert(!hasText(text(R.string.kept_here), substring = true))
        TestShots.take("family-queue-only-there")
    }

    @Test
    fun asleepItKeepsTheLastQueueAndSaysWhatToDo() {
        show(tablet.copy(playing = false, power = TargetPower.ASLEEP, heardAgoMs = 300_000))
        compose.onNodeWithTag(ASLEEP_TAG).assertExists()
        compose.onNodeWithTag(REMOTE_HEADING_TAG)
            .assertTextContains(text(R.string.family_asleep_short), substring = true)
        compose.onAllNodesWithText(text(R.string.target_asleep_wake)).assertCountEquals(0)
        compose.scrollListToText("Item b", hasTestTag(QUEUE_LIST_TAG))
        TestShots.take("family-queue-asleep")
    }

    @Test
    fun anOpenGameIsSaid() {
        show(tablet.copy(playing = false, gameOpen = true))
        compose.onNodeWithText(text(R.string.family_game_open)).assertExists()
        compose.onNodeWithText(text(R.string.queue_group_paused_here)).assertExists()
        compose.onAllNodesWithText(text(R.string.queue_now_playing)).assertCountEquals(0)
        TestShots.take("family-queue-game")
    }

    @Test
    fun itStaysChosenWhileItsPlayerIsOnTheScreen() {
        val container = FakeAppContainer(targetsApi = EditingPi(tablet))
        runBlocking { container.targets.refresh("test") }
        container.targets.select("tablet")
        container.laterMs = 9 * MINUTE_MS
        compose.setContent {
            TotumTheme { TargetPlayerHost(container, SelectedRemote(tablet, Color.Blue), onDismiss = {}) }
        }
        compose.waitForIdle()

        container.laterMs = 18 * MINUTE_MS
        assertEquals("Example Tablet", container.targets.elsewhere())
        container.laterMs = 40 * MINUTE_MS
        assertNull(container.targets.elsewhere())
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val MINUTE_MS = 60_000L
    }
}
