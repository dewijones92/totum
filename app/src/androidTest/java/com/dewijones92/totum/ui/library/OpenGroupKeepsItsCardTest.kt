package com.dewijones92.totum.ui.library

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.LongListOnScreen
import com.dewijones92.totum.ui.common.LongListOnScreen.Companion.NEAR_PX
import com.dewijones92.totum.ui.common.WithHeadersThatSlide
import com.dewijones92.totum.ui.common.top
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** ADR 326: in Downloads the card of an open group stays at the top while its files go by, as a queue heading does. */
class OpenGroupKeepsItsCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val screen = LongListOnScreen(compose)

    private fun file(hash: String, index: Int) = LibraryViewModel.InProgress(
        MediaItem(
            id = MediaItemId("torrent:$hash:$index"),
            sourceId = SourceId("torrent"),
            title = "Chapter $index",
            publishedAt = null,
            duration = null,
            author = "The Whole Audiobook",
        ),
        DownloadState.Downloading(25, 100),
    )

    private fun showAnOpenGroup(slides: Boolean = true) {
        compose.setContent {
            TotumTheme {
                WithHeadersThatSlide(slides) {
                    DownloadsContent(
                        downloaded = emptyList(),
                        inProgress = (1..FILES).map { file("aaa", it) },
                        failed = emptyList(),
                        storage = StorageUsage(itemCount = 0, usedBytes = 0, freeBytes = null),
                        sort = DownloadSort.DEFAULT,
                        onBack = {},
                        onPlay = {},
                        onDelete = {},
                        onCancel = {},
                        onCancelAll = {},
                        onRetry = {},
                        onDismiss = {},
                        onAddToPlaylist = {},
                        onSetSort = {},
                        sections = Sections(current = DownloadsSection.IN_PROGRESS),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_GROUP_CANCEL_TAG).assertIsDisplayed()
        compose.onNodeWithTag(DOWNLOAD_GROUP_TOGGLE_TAG).performClick()
        compose.waitForIdle()
        screen.swipeToRow(DEEP)
        assertTrue("deep in the files, at row ${screen.firstRow()}", screen.firstRow() >= DEEP)
    }

    private fun assertTheCardIsAtTheTop() {
        val card = compose.onNodeWithTag(DOWNLOAD_GROUP_TAG).fetchSemanticsNode()
        val room = CARD_MARGIN_DP * compose.density.density
        assertTrue(
            "the card is at ${card.top}, the list begins at ${screen.top}",
            card.top >= screen.top - NEAR_PX && card.top <= screen.top + room + NEAR_PX,
        )
    }

    @Test
    fun deepInItsFilesTheCardIsThereWithItsNameAndCountAndIsShort() {
        showAnOpenGroup()

        assertTheCardIsAtTheTop()
        compose.onNodeWithTag(DOWNLOAD_GROUP_COUNT_TAG).assertTextContains("$FILES", substring = true)
        compose.onAllNodesWithTag(DOWNLOAD_GROUP_CANCEL_TAG).assertCountEquals(0)
        TestShots.take("downloads-open-group-keeps-its-card")
    }

    @Test
    fun closingItFromThereStaysAtTheCardAndBringsItsButtonsBack() {
        showAnOpenGroup()

        compose.onNodeWithTag(DOWNLOAD_GROUP_TOGGLE_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(DOWNLOAD_GROUP_TAG).assertIsDisplayed()
        compose.onNodeWithTag(DOWNLOAD_GROUP_CANCEL_TAG).assertIsDisplayed()
        compose.onAllNodesWithText("Chapter $DEEP").assertCountEquals(0)
    }

    @Test
    fun theSectionsComeBackAboveTheCardWithASmallScrollUp() {
        showAnOpenGroup()
        val chip = compose.onNodeWithText("⬇️ In progress ($FILES)")
        chip.assertIsNotDisplayed()

        repeat(SMALL_SCROLLS) { screen.scrollUpALittle() }

        chip.assertIsDisplayed()
        assertTheCardIsAtTheTop()
    }

    @Test
    fun whereHeadersStayFixedTheCardStaysTooAndTheSectionsScrollAway() {
        showAnOpenGroup(slides = false)

        assertTheCardIsAtTheTop()
        assertEquals(0, compose.onAllNodesWithText("⬇️ In progress ($FILES)").fetchSemanticsNodes().size)
    }

    private companion object {
        const val FILES = 100
        const val DEEP = 15
        const val SMALL_SCROLLS = 3
        const val CARD_MARGIN_DP = 12
    }
}
