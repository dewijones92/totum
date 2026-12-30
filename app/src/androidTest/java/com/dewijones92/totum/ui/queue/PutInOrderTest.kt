package com.dewijones92.totum.ui.queue

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.pickInMore
import com.dewijones92.totum.ui.scrollListToText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PutInOrderTest {

    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun playable(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = "Item $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(),
    )

    private fun phoneQueue(): FakeAppContainer {
        val container = FakeAppContainer()
        container.playbackQueue.playAll(listOf(playable("now")))
        container.playbackQueue.enqueueAll(listOf("a", "b", "c", "d").map(::playable))
        return container
    }

    private fun FakeAppContainer.ids() = playbackQueue.state.value.entries.map { it.item.item.id.value }

    private fun show(container: FakeAppContainer) {
        compose.setContent { TotumTheme { QueueScreen(container) } }
        compose.waitForIdle()
    }

    private fun scrollTo(id: String) {
        compose.scrollListToText("Item $id", hasTestTag(QUEUE_LIST_TAG))
    }

    private fun tap(id: String) {
        scrollTo(id)
        compose.onNodeWithText("Item $id").performClick()
    }

    private fun badge(number: Int) = compose.onNodeWithTag(orderBadgeTag(number), useUnmergedTree = true)

    private fun assertBadgeOn(id: String, number: Int) {
        scrollTo(id)
        badge(number).assertExists()
    }

    private fun startNumbering() {
        compose.pickInMore(PUT_IN_ORDER_TAG)
    }

    @Test
    fun tappingRowsNumbersThemInTheOrderTappedAndUntappingRenumbers() {
        val container = phoneQueue()
        show(container)
        startNumbering()

        tap("d")
        tap("b")
        tap("c")

        assertBadgeOn("d", 1)
        assertBadgeOn("b", 2)
        assertBadgeOn("c", 3)
        badge(4).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_COUNT_TAG)
            .assertTextEquals(context.resources.getQuantityString(R.plurals.queue_in_order_count, 3, 3))
        assertEquals("numbering must not play", listOf("now", "a", "b", "c", "d"), container.ids())

        tap("d")

        assertBadgeOn("b", 1)
        assertBadgeOn("c", 2)
        badge(3).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_COUNT_TAG)
            .assertTextEquals(context.resources.getQuantityString(R.plurals.queue_in_order_count, 2, 2))
    }

    @Test
    fun doneOrdersTheQueueAfterWhatIsPlayingAndLeavesTheMode() {
        val container = phoneQueue()
        show(container)
        startNumbering()
        tap("d")
        tap("b")

        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()
        compose.waitForIdle()

        assertEquals(listOf("now", "d", "b", "a", "c"), container.ids())
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun cancelLeavesTheQueueAloneAndClearKeepsTheModeWithNoNumbers() {
        val container = phoneQueue()
        show(container)
        startNumbering()
        tap("c")
        tap("a")

        compose.onNodeWithTag(PUT_IN_ORDER_CLEAR_TAG).performClick()
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).assertIsNotEnabled()
        tap("c")
        compose.onNodeWithTag(PUT_IN_ORDER_CANCEL_TAG).performClick()
        compose.waitForIdle()

        assertEquals(listOf("now", "a", "b", "c", "d"), container.ids())
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun aTapNumbersARowThatCannotPlayHereAndOutsideTheModeItStillDoesNothing() {
        val container = phoneQueue()
        val here = playable("elsewhere")
        container.playbackQueue.enqueueAll(listOf(here.copy(item = here.item.copy(mediaUrl = null))))
        show(container)
        val playing = container.playbackQueue.state.value.currentIndex

        tap("elsewhere")
        assertEquals("it cannot play here", playing, container.playbackQueue.state.value.currentIndex)
        startNumbering()
        tap("elsewhere")
        tap("b")

        assertBadgeOn("elsewhere", 1)
        assertBadgeOn("b", 2)
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()
        compose.waitForIdle()
        assertEquals(listOf("now", "elsewhere", "b", "a", "c", "d"), container.ids())
    }

    private fun holdAndPick(id: String, number: Int) {
        scrollTo(id)
        compose.onNodeWithText("Item $id").performTouchInput { longClick() }
        compose.onNodeWithTag(ORDER_NUMBER_CHOICE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(orderNumberChoiceTag(number)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun holdingARowGivesItAChosenNumberAndTheRestMoveDown() {
        val container = phoneQueue()
        show(container)
        startNumbering()
        tap("a")
        tap("b")
        tap("c")

        holdAndPick("d", 2)

        assertBadgeOn("a", 1)
        assertBadgeOn("d", 2)
        assertBadgeOn("b", 3)
        assertBadgeOn("c", 4)
        compose.onNodeWithTag(PUT_IN_ORDER_COUNT_TAG)
            .assertTextEquals(context.resources.getQuantityString(R.plurals.queue_in_order_count, 4, 4))

        holdAndPick("c", 1)
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()
        compose.waitForIdle()

        assertEquals(listOf("now", "c", "a", "d", "b"), container.ids())
    }

    @Test
    fun theNumberChooserOffersOneMoreForAnUnnumberedRowAndCancelChangesNothing() {
        val container = phoneQueue()
        show(container)
        startNumbering()
        tap("a")
        tap("b")

        scrollTo("c")
        compose.onNodeWithText("Item c").performTouchInput { longClick() }
        compose.onNodeWithTag(orderNumberChoiceTag(3)).assertIsDisplayed()
        compose.onNodeWithTag(orderNumberChoiceTag(4)).assertDoesNotExist()
        compose.onNodeWithTag(ORDER_NUMBER_CHOICE_CANCEL_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(ORDER_NUMBER_CHOICE_TAG).assertDoesNotExist()
        badge(3).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_COUNT_TAG)
            .assertTextEquals(context.resources.getQuantityString(R.plurals.queue_in_order_count, 2, 2))
    }

    @Test
    fun outsideNumberingHoldingARowDoesNotOfferANumber() {
        val container = phoneQueue()
        show(container)

        scrollTo("b")
        compose.onNodeWithText("Item b").performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithTag(ORDER_NUMBER_CHOICE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(PUT_IN_ORDER_BAR_TAG).assertDoesNotExist()
    }

    private class Pi(private val deck: TargetState) : TargetsApi {
        val controls = mutableListOf<TargetControl>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(deck), queueEdits = QueueEdit.VERSION))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += control
            return HomeAnswer.Ok(deck)
        }
    }

    private fun entry(id: String) = TargetEntry(
        BackupItem(
            id,
            "feed",
            "Item $id",
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
    )

    @Test
    fun onADeviceDoneSendsTheNumberedItemsInOrderToIt() {
        val deck = TargetState(
            Target("lg", "LG S99Z", TargetKind.SPEAKER),
            entries = listOf("now", "a", "b", "c").map(::entry),
            at = 0,
        )
        val pi = Pi(deck)
        val container = FakeAppContainer(targetsApi = pi)
        compose.setContent { TotumTheme { QueueScreen(container) } }
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        compose.onNodeWithText("🔈 LG S99Z").performClick()
        compose.waitForIdle()
        startNumbering()

        tap("c")
        tap("a")
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        val sent = pi.controls.single()
        assertEquals(TargetAction.EDIT, sent.action)
        assertEquals(QueueEdit.InOrder(listOf("c", "a")), sent.edit)
    }

    @Test
    fun onADeviceTheChooseItsNumberActionPlacesTheRowAndDoneSendsThatOrder() {
        val deck = TargetState(
            Target("lg", "LG S99Z", TargetKind.SPEAKER),
            entries = listOf("now", "a", "b", "c").map(::entry),
            at = 0,
        )
        val pi = Pi(deck)
        val container = FakeAppContainer(targetsApi = pi)
        compose.setContent { TotumTheme { QueueScreen(container) } }
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        compose.onNodeWithText("🔈 LG S99Z").performClick()
        compose.waitForIdle()
        startNumbering()
        tap("a")
        tap("b")

        scrollTo("c")
        val label = context.getString(R.string.queue_in_order_choose_action)
        compose.onNodeWithText("Item c")
            .assert(
                SemanticsMatcher("long press is labelled \"$label\"") {
                    it.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
                }
            )
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag(orderNumberChoiceTag(1)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(PUT_IN_ORDER_DONE_TAG).performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.isNotEmpty() }

        assertEquals(QueueEdit.InOrder(listOf("c", "a", "b")), pi.controls.single().edit)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
