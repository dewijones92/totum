package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.library.ActiveDownload
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_CANCEL_TAG
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_COUNT_TAG
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_TAG
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_TOGGLE_TAG
import com.dewijones92.totum.ui.library.GroupContext
import com.dewijones92.totum.ui.library.LibraryViewModel
import com.dewijones92.totum.ui.library.foldActive
import com.dewijones92.totum.ui.library.rememberOpenGroups
import com.dewijones92.totum.ui.library.runningSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadGroupCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val cancelledMany = mutableListOf<Collection<MediaItemId>>()
    private val cancelledOne = mutableListOf<MediaItemId>()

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

    private fun show(rows: List<LibraryViewModel.InProgress>, finished: Map<String, Int>) {
        rule.setContent {
            TotumTheme {
                val groups = GroupContext(rememberOpenGroups(), finished)
                LazyColumn(modifier = Modifier.width(NARROW_LIST_WIDTH).testTag("list")) {
                    runningSection(
                        foldActive(rows.map { ActiveDownload.OnPhone(it) }),
                        groups,
                        onCancel = { cancelledOne += it },
                        onCancelMany = { cancelledMany += it },
                        onCancelAll = {},
                    )
                }
            }
        }
    }

    @Test
    fun `the files of one torrent are one row with a count`() {
        show(listOf(file("aaa", 1), file("aaa", 2), file("bbb", 1)), mapOf("aaa" to 5))

        rule.onAllNodesWithTag(DOWNLOAD_GROUP_TAG).assertCountEquals(1)
        rule.onNodeWithTag(DOWNLOAD_GROUP_COUNT_TAG).assertTextContains("5 of 7 files", substring = true)
        rule.onAllNodesWithText("Chapter 1").assertCountEquals(1)
        rule.onAllNodesWithText("Chapter 2").assertCountEquals(0)
    }

    @Test
    fun `opening the group shows its files and closing hides them`() {
        show(listOf(file("aaa", 1), file("aaa", 2)), emptyMap())

        rule.onNodeWithTag(DOWNLOAD_GROUP_TOGGLE_TAG).performClick()
        rule.onNodeWithText("Chapter 2").assertIsDisplayed()

        rule.onNodeWithTag(DOWNLOAD_GROUP_TOGGLE_TAG).performClick()
        rule.onAllNodesWithText("Chapter 2").assertCountEquals(0)
    }

    @Test
    fun `a downloading row keeps real width for its title beside a long status`() {
        show(listOf(file("bbb", 1)), emptyMap())

        val node = rule.onNodeWithText("Chapter 1").fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val lines = layouts.single().lineCount
        val size = node.size
        assertEquals("title wrapped onto $lines lines (${size.width} x ${size.height} px)", 1, lines)
        assertTrue("title is ${size.width} px wide and ${size.height} px tall", size.width > size.height)
        rule.onNodeWithText("25%", substring = true).assertIsDisplayed()
    }

    @Test
    fun `cancelling a group cancels every file in it and nothing else`() {
        show(listOf(file("aaa", 1), file("aaa", 2), file("bbb", 1)), emptyMap())

        rule.onNodeWithTag(DOWNLOAD_GROUP_CANCEL_TAG).performClick()

        assertEquals(
            listOf(setOf(MediaItemId("torrent:aaa:1"), MediaItemId("torrent:aaa:2"))),
            cancelledMany.map { it.toSet() },
        )
        assertEquals(emptyList<MediaItemId>(), cancelledOne)
    }

    private companion object {
        val NARROW_LIST_WIDTH = 320.dp
    }
}
