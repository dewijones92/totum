package com.dewijones92.totum.ui.queue

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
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
import com.dewijones92.totum.ui.common.RANDOM_STARTS_TAG
import com.dewijones92.totum.ui.common.SHUFFLE_ASK_GO_TAG
import com.dewijones92.totum.ui.common.SORT_AND_FILTER_TAG
import com.dewijones92.totum.ui.pickInMore
import com.dewijones92.totum.ui.scrollListTo
import com.dewijones92.totum.ui.scrollListToText
import com.dewijones92.totum.ui.typeInListFilter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.Instant
import kotlin.math.abs

@RunWith(Parameterized::class)
class OneQueuePageEverywhereTest(private val onADevice: Boolean) {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val group = QueueGroup("album:g", "Group G")
    private val start = QueueSnapshot(
        listOf(
            entry("now"),
            entry("delta"),
            entry("g1", group),
            entry("g2", group),
            entry("g3", group),
            entry("alpha"),
            entry("beta"),
        ),
        currentIndex = 0,
    )
    private val pi = EditingPi(
        TargetState(Target("lg", "Soundbar", TargetKind.SPEAKER), start.toTargetEntries(), at = 0, playing = true),
    )
    private val container = FakeAppContainer(targetsApi = pi.takeIf { onADevice })

    private fun entry(id: String, group: QueueGroup? = null) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = "Item $id",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
        group,
        Instant.EPOCH,
    )

    private fun ids() = if (onADevice) pi.ids else container.playbackQueue.state.value.entries.map { it.id() }

    private fun playing() = if (onADevice) pi.playing else container.playbackQueue.state.value.current?.id()

    private fun QueueEntry.id() = item.item.id.value

    private fun show() {
        if (onADevice) {
            container.targets.select("lg")
            runBlocking { container.targets.refresh("test") }
        } else {
            val items = start.entries.map { it.item }
            container.playbackQueue.playAll(items.take(2))
            container.playbackQueue.enqueueAll(items.subList(2, 5), group)
            container.playbackQueue.enqueueAll(items.drop(5))
        }
        compose.setContent {
            TotumTheme { ProvidePlayStates(container, onOpenSource = {}) { QueueScreen(container) } }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(QUEUE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun text(id: Int) = context.getString(id)

    private fun becomes(vararg order: String) {
        runCatching { compose.waitUntil(WAIT_MS) { ids() == order.toList() } }
        assertEquals(order.toList(), ids())
        compose.waitForIdle()
    }

    private fun menuOf(id: String, action: Int) {
        compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
        val middle = compose.onNodeWithText("Item $id").fetchSemanticsNode().boundsInRoot.center.y
        val menus = compose.onAllNodesWithContentDescription(text(R.string.queue_menu))
        val nearest = menus.fetchSemanticsNodes().withIndex().minBy { abs(it.value.boundsInRoot.center.y - middle) }
        menus[nearest.index].performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(action)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun groupMenu(action: Int) {
        compose.scrollListTo(hasTestTag(queueGroupMenuTag(group.id)), hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithTag(queueGroupMenuTag(group.id)).performClick()
        compose.onNodeWithText(text(action)).performClick()
        compose.waitForIdle()
    }

    /** Measured once it is held: an open group folds then, and a list that has become short slides back to its top. */
    private fun drag(gripTag: String, held: SemanticsMatcher, onto: String, beforeLettingGo: () -> Unit = {}) {
        compose.mainClock.autoAdvance = false
        val grip = compose.onNodeWithTag(gripTag, useUnmergedTree = true)
        grip.performTouchInput {
            down(center)
            moveBy(Offset(0f, viewConfiguration.touchSlop * 2))
        }
        compose.mainClock.advanceTimeBy(FRAME_MS * STEPS)
        val step = (middleOf(hasText(onto)) - middleOf(held)) / STEPS
        repeat(STEPS) {
            grip.performTouchInput { moveBy(Offset(0f, step)) }
            compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        }
        beforeLettingGo()
        grip.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun middleOf(what: SemanticsMatcher): Float =
        compose.onNode(what).fetchSemanticsNode().let { it.positionInRoot.y + it.size.height / 2f }

    private fun holdToConfirm() {
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(HOLD_TO_CONFIRM_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(HOLD_TO_CONFIRM_TAG, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick)
    }

    private fun undo() {
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText(text(R.string.queue_undo)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text(R.string.queue_undo)).performClick()
    }

    @Test
    fun aRowIsDraggedAndTheMoveIsMadeOnceOnDrop() {
        show()
        compose.scrollListToText("Item beta", hasTestTag(QUEUE_LIST_TAG))
        drag(queueRowGripTag("beta"), held = hasText("Item beta"), onto = "Item alpha") {
            val shown = listOf("beta", "alpha")
                .map { compose.onNodeWithTag(queueRowGripTag(it), useUnmergedTree = true) }
                .map { it.fetchSemanticsNode().boundsInRoot.center.y }
            assertTrue("the row has already changed places on the screen: $shown", shown[0] < shown[1])
            assertEquals("the queue is untouched while the row is held", start.entries.map { it.id() }, ids())
            assertEquals("nothing is sent while the row is held", 0, pi.controls.size)
        }

        becomes("now", "delta", "g1", "g2", "g3", "beta", "alpha")
        if (onADevice) assertEquals(listOf(TargetAction.EDIT), pi.controls.map { it.action })
        assertEquals("now", playing())
    }

    @Test
    fun aGroupIsDraggedAsOneAndStaysTogether() {
        show()
        fold(group.id)
        compose.scrollListToText("Item alpha", hasTestTag(QUEUE_LIST_TAG))
        drag(queueGroupHandleTag(group.id), held = hasTestTag(queueGroupHeaderTag(group.id)), onto = "Item delta")
        compose.waitUntil(WAIT_MS) { ids() != start.entries.map { it.id() } }

        val first = ids().indexOf("g1")
        assertEquals(listOf("g1", "g2", "g3"), ids().subList(first, first + 3))
        assertTrue("it is carried up past delta: ${ids()}", first < ids().indexOf("delta"))
        if (onADevice) assertEquals(listOf(TargetAction.EDIT), pi.controls.map { it.action })
        assertEquals("now", playing())
    }

    @Test
    fun anOpenGroupIsDraggedPastTheRowBelowItAndIsOpenAgainAfterwards() {
        show()
        bringGroupToTheMiddle()
        drag(queueGroupHandleTag(group.id), held = hasTestTag(queueGroupHeaderTag(group.id)), onto = "Item alpha") {
            compose.onAllNodesWithText("Item g1").assertCountEquals(0)
            assertEquals("the queue is untouched while the group is held", start.entries.map { it.id() }, ids())
        }

        becomes("now", "delta", "alpha", "g1", "g2", "g3", "beta")
        if (onADevice) assertEquals(listOf(TargetAction.EDIT), pi.controls.map { it.action })
        assertEquals("now", playing())
        compose.scrollListToText("Item g1", hasTestTag(QUEUE_LIST_TAG))
    }

    @Test
    fun anOpenGroupFoldsWhileItIsHeldAndOpensAgainWhenItIsLetGo() {
        show()
        compose.scrollListToText("Item g1", hasTestTag(QUEUE_LIST_TAG))
        val grip = compose.onNodeWithTag(queueGroupHandleTag(group.id), useUnmergedTree = true)
        compose.mainClock.autoAdvance = false
        grip.performTouchInput {
            down(center)
            moveBy(Offset(0f, -viewConfiguration.touchSlop * 2))
        }
        compose.mainClock.advanceTimeBy(FRAME_MS * STEPS)
        compose.onAllNodesWithText("Item g1").assertCountEquals(0)

        grip.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.scrollListToText("Item g1", hasTestTag(QUEUE_LIST_TAG))
    }

    private fun bringGroupToTheMiddle() {
        compose.scrollListTo(hasTestTag(queueGroupHeaderTag(group.id)), hasTestTag(QUEUE_LIST_TAG))
        val list = compose.onNodeWithTag(QUEUE_LIST_TAG)
        val grip = compose.onNodeWithTag(queueGroupHandleTag(group.id), useUnmergedTree = true)
        val room = list.fetchSemanticsNode().boundsInRoot
        val away = { grip.fetchSemanticsNode().boundsInRoot.center.y - room.center.y }
        val by = away()
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }
        compose.waitForIdle()
        val off = away()
        assertTrue("the grip starts clear of the edges: $off px from the middle of $room", abs(off) < room.height / 4)
    }

    private fun fold(id: String) {
        compose.scrollListTo(hasTestTag(queueGroupHeaderTag(id)), hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithTag(queueGroupHeaderTag(id)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aGroupMovesByItsMenuAndIsRemovedByIt() {
        show()
        groupMenu(R.string.queue_move_to_bottom)

        becomes("now", "delta", "alpha", "beta", "g1", "g2", "g3")

        groupMenu(R.string.queue_remove_group)
        holdToConfirm()

        becomes("now", "delta", "alpha", "beta")
    }

    @Test
    fun aRowGoesToTheTopAndTheBottomFromItsMenu() {
        show()
        menuOf("delta", R.string.queue_move_to_bottom)
        becomes("now", "g1", "g2", "g3", "alpha", "beta", "delta")

        menuOf("beta", R.string.queue_move_to_top)
        becomes("beta", "now", "g1", "g2", "g3", "alpha", "delta")
        assertEquals("now", playing())
    }

    @Test
    fun aRowPlaysInsteadOfWhatIsPlaying() {
        show()
        menuOf("delta", R.string.queue_play_instead)

        becomes("delta", "now", "g1", "g2", "g3", "alpha", "beta")
        compose.waitUntil(WAIT_MS) { playing() == "delta" }
    }

    @Test
    fun aRemovedRowComesBackWithUndo() {
        show()
        menuOf("delta", R.string.queue_remove)
        becomes("now", "g1", "g2", "g3", "alpha", "beta")

        undo()

        becomes("now", "delta", "g1", "g2", "g3", "alpha", "beta")
    }

    @Test
    fun aSortKeepsWhatIsPlayingAndGroupsAndIsTakenBackWithUndo() {
        show()
        compose.pickInMore(SORT_AND_FILTER_TAG)
        compose.onNodeWithText(text(R.string.sort_title)).performClick()
        becomes("now", "alpha", "g1", "g2", "g3", "beta", "delta")

        undo()

        becomes("now", "delta", "g1", "g2", "g3", "alpha", "beta")
    }

    @Test
    fun shufflingUpNextKeepsWhatIsPlayingFirst() {
        show()
        compose.pickInMore(SHUFFLE_UP_NEXT_TAG)
        compose.onAllNodesWithTag(RANDOM_STARTS_TAG).assertCountEquals(if (onADevice) 0 else 1)
        compose.onNodeWithTag(SHUFFLE_ASK_GO_TAG).performClick()
        compose.waitForIdle()

        if (onADevice) compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }
        assertEquals("now", ids().first())
        assertEquals(start.entries.map { it.id() }.toSet(), ids().toSet())
        assertEquals("now", playing())
    }

    @Test
    fun clearAllEmptiesTheQueueAfterItIsHeld() {
        show()
        compose.pickInMore(CLEAR_ALL_TAG)
        holdToConfirm()

        becomes()
    }

    @Test
    fun rowsNumberedInOrderPlayNextInThatOrder() {
        show()
        compose.pickInMore(PUT_IN_ORDER_TAG)
        listOf("beta", "alpha").forEach { id ->
            compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
            compose.onNodeWithText("Item $id").performClick()
        }
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()

        becomes("now", "beta", "alpha", "delta", "g1", "g2", "g3")
    }

    @Test
    fun theFilterFindsARowAndAFoldedGroupHidesItsRows() {
        show()
        fold(group.id)
        compose.onAllNodesWithText("Item g2").assertCountEquals(0)

        compose.typeInListFilter("alpha") { compose.waitForIdle() }

        compose.onNodeWithText("Item alpha").assertExists()
        compose.onAllNodesWithText("Item delta").assertCountEquals(0)
        assertEquals("looking changes nothing", start.entries.map { it.id() }, ids())
    }

    @Test
    fun everyRowSaysWhereItIsKept() {
        show()
        start.entries.map { it.id() }.forEach { id ->
            compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
            compose.onNodeWithText("Item $id").assert(hasText(text(R.string.kept_not_saved)))
        }
    }

    @Test
    fun theToolsOnlyAPhoneHasAreOfferedOnlyThere() {
        show()
        TestShots.take(if (onADevice) "queue-on-a-device" else "queue-on-the-phone")
        compose.scrollListTo(hasTestTag(queueGroupMenuTag(group.id)), hasTestTag(QUEUE_LIST_TAG))
        compose.onNodeWithTag(queueGroupMenuTag(group.id)).performClick()
        compose.waitForIdle()

        val downloads = listOf(R.string.queue_group_download, R.string.queue_group_stop_download)
            .sumOf { compose.onAllNodesWithText(text(it)).fetchSemanticsNodes().size }
        assertEquals("the group's auto-download", if (onADevice) 0 else 1, downloads)
        compose.onNodeWithText(text(R.string.queue_group_select)).assertExists()
        TestShots.take(if (onADevice) "queue-group-menu-on-a-device" else "queue-group-menu-on-the-phone")
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "onADevice={0}")
        fun surfaces() = listOf(false, true)

        private const val WAIT_MS = 10_000L
        private const val FRAME_MS = 16L
        private const val STEPS = 20
    }
}
