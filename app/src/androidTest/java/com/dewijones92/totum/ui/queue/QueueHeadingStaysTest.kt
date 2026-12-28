package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.toTargetEntries
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.HOLD_TO_CONFIRM_TAG
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.SHEET_GROUP_TAG
import com.dewijones92.totum.ui.pickInMore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes

/** ADR 325: deep in a very big group, the group's heading and all it offers are still there. */
class QueueHeadingStaysTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = FakeAppContainer()

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Item $id",
            publishedAt = null,
            duration = 30.minutes,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun group(name: String) = QueueGroup("album:$name", "Group $name")

    private fun members(name: String) = (1..BIG).map { item("$name$it") }

    private fun ids() = container.playbackQueue.state.value.entries.map { it.item.item.id.value }

    private fun queueThreeBigGroups() {
        container.playbackQueue.playAll(listOf(item("now")))
        listOf("a", "b", "c").forEach { container.playbackQueue.enqueueAll(members(it), group(it)) }
    }

    private fun show(
        on: FakeAppContainer = container,
        around: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) {
        compose.setContent {
            around { TotumTheme { ProvidePlayStates(on, onOpenSource = {}) { QueueScreen(on) } } }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(QUEUE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun scrollTo(index: Int) {
        compose.onNodeWithTag(QUEUE_LIST_TAG).performScrollToIndex(index)
        compose.waitForIdle()
    }

    private val SemanticsNode.top get() = positionInRoot.y
    private val SemanticsNode.bottom get() = positionInRoot.y + size.height

    private fun list() = compose.onNodeWithTag(QUEUE_LIST_TAG).fetchSemanticsNode()

    /** There is exactly one, so a screen reader meets it once. */
    private fun heading(name: String) = compose.onNodeWithTag(queueGroupHeaderTag(group(name).id)).fetchSemanticsNode()

    private fun assertAtTheTop(name: String) {
        val top = heading(name).top
        val begins = list().top
        assertTrue("the heading of $name is at $top, the list begins at $begins", abs(top - begins) <= NEAR_PX)
    }

    private fun pickInTheMenuOf(name: String, action: Int) {
        compose.onNodeWithTag(queueGroupMenuTag(group(name).id)).performClick()
        compose.onNodeWithText(context.getString(action)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun waitForIds(what: String, are: (List<String>) -> Boolean) {
        runCatching { compose.waitUntil(WAIT_MS) { are(ids()) } }
        assertTrue("$what: ${ids().size} items, first ${ids().take(FEW)}, last ${ids().takeLast(FEW)}", are(ids()))
        compose.waitForIdle()
    }

    @Test
    fun theHeadingOfTheGroupYouAreInStaysAndTheNextOnePushesItAway() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)
        assertAtTheTop("b")
        TestShots.take("queue-heading-stays")

        scrollTo(LAST_OF_B)
        val halfOver = heading("c").top - list().top - heading("b").size.height / 2f
        compose.onNodeWithTag(QUEUE_LIST_TAG).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, halfOver) }
        compose.waitForIdle()
        val gap = heading("c").top - heading("b").bottom
        assertTrue("the two headings touch, ${gap}px apart", abs(gap) <= NEAR_PX)
        assertTrue("the old one is partly gone", heading("b").top < list().top - NEAR_PX)

        scrollTo(DEEP_IN_B + BIG)
        assertAtTheTop("c")
        compose.onAllNodesWithTag(queueGroupHeaderTag(group("b").id)).assertCountEquals(0)
    }

    @Test
    fun aGroupMovedToTheTopFromItsPinnedHeadingLeavesTheListWithWhatCameAfterIt() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)

        pickInTheMenuOf("b", R.string.queue_move_to_top)

        waitForIds("the group is first") { it.first() == "b1" }
        assertAtTheTop("c")
    }

    @Test
    fun aGroupRemovedFromItsPinnedHeadingIsAskedAboutAndLeavesTheListWithWhatCameAfterIt() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)

        pickInTheMenuOf("b", R.string.queue_remove_group)
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(HOLD_TO_CONFIRM_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("nothing goes before it is confirmed", "b1" in ids())
        compose.onNodeWithTag(HOLD_TO_CONFIRM_TAG, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)

        waitForIds("the group has gone") { all -> all.none { it.startsWith("b") } }
        assertAtTheTop("c")
    }

    @Test
    fun foldingFromThePinnedHeadingStaysAtThatHeading() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)

        compose.onNodeWithTag(queueGroupHeaderTag(group("b").id)).performClick()
        compose.waitForIdle()

        assertAtTheTop("b")
        compose.onAllNodesWithText("Item b150").assertCountEquals(0)
        compose.onNodeWithTag(queueGroupHeaderTag(group("c").id)).assertExists()
    }

    @Test
    fun foldingEveryGroupStaysAtTheHeadingToo() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)

        compose.pickInMore(COLLAPSE_ALL_TAG)

        compose.onAllNodesWithText("Item b150").assertCountEquals(0)
        compose.onNodeWithTag(queueGroupHeaderTag(group("b").id)).assertIsDisplayed()
    }

    @Test
    fun theMenuOfARowOpensTheMenuOfItsGroup() {
        queueThreeBigGroups()
        show()
        scrollTo(DEEP_IN_B)
        val row = compose.onNodeWithText("Item b152").fetchSemanticsNode().boundsInRoot.center.y
        val menus = compose.onAllNodesWithContentDescription(context.getString(R.string.queue_menu))
        val nearest = menus.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - row) }
        menus[nearest.index].performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(SHEET_GROUP_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        TestShots.take("queue-group-menu-from-a-row")
        compose.onNodeWithText(context.getString(R.string.queue_move_to_bottom)).performScrollTo().performClick()

        waitForIds("the group is last") { it.last() == "b$BIG" }
        assertAtTheTop("c")
    }

    @Test
    fun aGroupIsNotPickedUpByAPinnedHeadingAndARowUnderItStillIs() {
        queueThreeBigGroups()
        show()
        scrollTo(HEADING_OF_B)
        compose.onNodeWithTag(queueGroupHandleTag(group("b").id), useUnmergedTree = true).assertExists()

        scrollTo(DEEP_IN_B)
        compose.onAllNodesWithTag(queueGroupHandleTag(group("b").id), useUnmergedTree = true).assertCountEquals(0)
        dragDown(queueRowGripTag("b152"))

        waitForIds("the row went past the one below it") { it.indexOf("b152") == it.indexOf("b153") + 1 }
        assertAtTheTop("b")
    }

    private fun dragDown(tag: String) {
        compose.mainClock.autoAdvance = false
        val grip = compose.onNodeWithTag(tag, useUnmergedTree = true)
        val row = grip.fetchSemanticsNode().positionInRoot.y
        val next = compose.onNodeWithTag(queueRowGripTag("b153"), useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        grip.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(FRAME_MS)
        repeat(STEPS) {
            grip.performTouchInput { moveBy(Offset(0f, (next - row) / STEPS)) }
            compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        }
        grip.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun theJumpToWhatPlaysEndsBelowThePinnedHeading() {
        queueThreeBigGroups()
        container.playbackQueue.jumpTo(ids().indexOf("b200"))
        show()

        assertBelowTheHeading("b200", "b")
        scrollTo(0)
        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        compose.waitForIdle()
        assertBelowTheHeading("b200", "b")
    }

    private fun assertBelowTheHeading(id: String, name: String) {
        assertAtTheTop(name)
        val row = compose.onNodeWithText("Item $id").fetchSemanticsNode().top
        val end = heading(name).bottom
        assertTrue("the playing row begins at $row, the heading ends at $end", row >= end - NEAR_PX)
    }

    @Test
    fun aTapOnAddedByYouDoesNotReachTheRowUnderIt() {
        container.playbackQueue.playAll((1..BIG).map { item("mine$it") })
        container.playbackQueue.enqueueAll(members("a"), group("a"))
        show()
        scrollTo(DEEP_IN_MINE)

        compose.onNodeWithTag(QUEUE_UNGROUPED_HEADER_TAG).performClick()
        compose.waitForIdle()

        assertEquals("mine1", container.playbackQueue.state.value.current?.item?.item?.id?.value)
    }

    @Test
    fun atTheLargestLettersThePinnedHeadingIsShorterAndStillHasItsMenu() {
        queueThreeBigGroups()
        container.playbackQueue.jumpTo(ids().indexOf("b1"))
        show(around = { OnASmallScreenWithLargeLetters(it) })
        scrollTo(HEADING_OF_B)
        val whole = heading("b").size.height

        scrollTo(DEEP_IN_B)

        assertAtTheTop("b")
        val pinned = heading("b").size.height
        val room = list().size.height
        TestShots.take("queue-heading-stays-largest-letters")
        assertTrue("$whole px in its place, $pinned px at the top of a list of $room px", pinned < whole)
        assertTrue("$pinned px is at most a third of $room px", pinned * THIRDS <= room)
        pickInTheMenuOf("b", R.string.queue_move_to_top)
        waitForIds("the group is first") { it.first() == "b1" }
        assertAtTheTop("c")
    }

    @Composable
    private fun OnASmallScreenWithLargeLetters(content: @Composable () -> Unit) {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 640.dp))) {
            val large = Density(LocalDensity.current.density, fontScale = 2f)
            CompositionLocalProvider(LocalDensity provides large, content)
        }
    }

    @Test
    fun theHeadingStaysInTheQueueOfADeviceToo() {
        val entries = listOf(QueueEntry(item("now"), null)) +
            listOf("a", "b").flatMap { name -> members(name).map { QueueEntry(it, group(name)) } }
        val pi = EditingPi(
            TargetState(
                Target("lg", "Soundbar", TargetKind.SPEAKER),
                QueueSnapshot(entries, currentIndex = 0).toTargetEntries(),
                at = 0,
                playing = true,
            ),
        )
        val withADevice = FakeAppContainer(targetsApi = pi)
        withADevice.targets.select("lg")
        runBlocking { withADevice.targets.refresh("test") }
        show(on = withADevice)
        scrollTo(DEEP_IN_B)
        assertAtTheTop("b")

        pickInTheMenuOf("b", R.string.queue_move_to_top)

        runCatching { compose.waitUntil(WAIT_MS) { pi.ids.first() == "b1" } }
        assertEquals("b1", pi.ids.first())
    }

    private companion object {
        const val BIG = 300

        // Above the rows: the page's top, "Added by you", what plays, and then each group's heading and rows.
        const val HEADING_OF_B = 3 + BIG + 1
        const val DEEP_IN_B = HEADING_OF_B + 150
        const val LAST_OF_B = HEADING_OF_B + BIG
        const val DEEP_IN_MINE = 100
        const val THIRDS = 3
        const val NEAR_PX = 2f
        const val FEW = 3
        const val WAIT_MS = 10_000L
        const val FRAME_MS = 16L
        const val STEPS = 20
    }
}
