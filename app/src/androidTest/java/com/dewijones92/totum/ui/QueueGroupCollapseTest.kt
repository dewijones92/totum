package com.dewijones92.totum.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.queue.QUEUE_LIST_TAG
import com.dewijones92.totum.ui.queue.QueueScreen
import com.dewijones92.totum.ui.queue.queueGroupHeaderTag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import org.junit.Test

/**
 * A queued season folds away to one line.
 *
 * Dewi, 2026-08-02: *"make the group things in the queue tab collapseable"*. Queueing a whole
 * series drops two dozen rows into the queue under one header, which is exactly the feature
 * working and also what makes everything below it unreachable without a long scroll.
 *
 * Instrumented because the thing under test is what is on screen: rows present, rows gone, and a
 * header that still says what it is hiding.
 */
class QueueGroupCollapseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun playable(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(),
    )

    private val season = QueueGroup(id = "season-1", title = "Pond Show S01")

    /**
     * Toggles by tag, which is the only reliable handle on it.
     *
     * Finding the header by its title does not work: merged semantics combine TEXT but not
     * ACTIONS, so the node carrying "Pond Show S01" has no click to perform.
     */
    private fun toggleSeason() {
        composeTestRule.scrollListTo(hasTestTag(queueGroupHeaderTag(season.id)), hasTestTag(QUEUE_LIST_TAG))
        composeTestRule
            // Only the group's first header is tagged, so this is unambiguous even when the queue
            // has split the season into separate runs — which this one has.
            .onNodeWithTag(queueGroupHeaderTag(season.id))
            .performClick()
    }

    private fun assertShown(text: String) {
        composeTestRule.scrollListToText(text, hasTestTag(QUEUE_LIST_TAG))
        composeTestRule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun playAllAndAwaitTheCursor(container: FakeAppContainer, items: List<PlayableItem>, group: QueueGroup?) {
        val queue = container.playbackQueue
        queue.playAll(items, group = group)
        val first = items.first().item.id
        val landed = runBlocking {
            withTimeoutOrNull(WAIT_MS) { queue.state.first { it.current?.item?.item?.id == first } }
        }
        if (landed == null) {
            val now = queue.state.value
            throw AssertionError(
                "the queue never put its cursor on ${first.value} within ${WAIT_MS}ms: cursor=${now.currentIndex} " +
                    "entries=${now.entries.map { it.item.item.id.value }}",
            )
        }
    }

    private fun show() {
        val container = FakeAppContainer()
        // Queued the way a season actually arrives — one "play all" with a group — so the test
        // exercises the same path the feature does rather than a hand-built snapshot.
        playAllAndAwaitTheCursor(container, listOf(playable("S01E01"), playable("S01E02"), playable("S01E03")), season)
        playAllAndAwaitTheCursor(container, listOf(playable("something-else")), group = null)
        composeTestRule.setContent { TotumTheme { QueueScreen(container) } }
    }

    @Test
    fun aGroupsRowsAreVisibleUntilItIsCollapsed() {
        show()

        assertShown("S01E01")
        assertShown("S01E03")
    }

    @Test
    fun tappingTheHeaderHidesTheGroupsRows() {
        show()

        toggleSeason()

        composeTestRule.onNodeWithText("S01E01").assertDoesNotExist()
        composeTestRule.onNodeWithText("S01E03").assertDoesNotExist()
    }

    /** Collapsing one run must not take the rest of the queue with it. */
    @Test
    fun itemsOutsideTheGroupSurviveCollapsing() {
        show()

        toggleSeason()

        assertShown("something-else")
    }

    /**
     * A collapsed run says what it is hiding, and that the thing playing is inside it — otherwise
     * collapsing would make the current item vanish with no explanation.
     */
    @Test
    fun aCollapsedGroupSaysWhatItIsHiding() {
        show()

        toggleSeason()

        // Plain "3 items hidden" here: the second playAll moves the cursor onto the item
        // OUTSIDE the season, so this run does not contain what is playing. The "· playing"
        // variant exists for when it does, which is the case that stops a collapse hiding the
        // current item with no explanation.
        // ONE line, not one per run: this queue splits the season (playAll inserts the second
        // batch after the current item), and three identical "3 items hidden" lines would be
        // three claims about the same three items.
        assertShown("🙈 3 items hidden")
    }

    @Test
    fun tappingAgainBringsTheRowsBack() {
        show()

        toggleSeason()
        toggleSeason()

        assertShown("S01E02")
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
