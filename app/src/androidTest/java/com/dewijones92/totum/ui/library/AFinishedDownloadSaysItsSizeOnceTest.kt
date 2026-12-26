package com.dewijones92.totum.ui.library

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.BYTES_PER_MB
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class AFinishedDownloadSaysItsSizeOnceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun fileOf(bytes: Long): File {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        return File.createTempFile("size-once", ".m4a", dir).also {
            RandomAccessFile(it, "rw").use { file -> file.setLength(bytes) }
        }
    }

    private fun entryOf(bytes: Long, audioOnly: Boolean): LibraryViewModel.Entry {
        val item = MediaItem(
            id = MediaItemId("size-once"),
            sourceId = SourceId("feed"),
            title = "Public Domain Talk",
            publishedAt = null,
            duration = null,
        )
        val media = DownloadedMedia(PlayableItem(item, PlayHandle.Podcast()), fileOf(bytes).path, audioOnly)
        return LibraryViewModel.Entry(media, bytes)
    }

    private fun show(entry: LibraryViewModel.Entry) = composeTestRule.setContent {
        TotumTheme {
            DownloadsContent(
                downloaded = listOf(entry),
                inProgress = emptyList(),
                failed = emptyList(),
                storage = StorageUsage(itemCount = 1, usedBytes = entry.sizeBytes, freeBytes = null),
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
                sections = Sections(current = DownloadsSection.ON_THE_PHONE),
            )
        }
    }

    private fun linesSaying(text: String) =
        composeTestRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun aSoundCopySaysItsSizeOnceInsideItsCopyLine() {
        show(entryOf(FIVE_MB, audioOnly = true))
        composeTestRule.waitUntil(WAIT_MS) { linesSaying("Sound · 5\u00A0MB") == 1 }

        assertEquals("the size is in the copy line", 1, linesSaying("📱 On this phone · Sound · 5\u00A0MB"))
        assertEquals("no separate size fact on the row", 0, linesSaying("💾 5\u00A0MB"))
        assertEquals("the copy line and the storage total only", 2, linesSaying("5\u00A0MB"))
    }

    @Test
    fun aVideoCopySaysItsSizeOnceInsideItsCopyLine() {
        show(entryOf(FIVE_MB, audioOnly = false))
        composeTestRule.waitUntil(WAIT_MS) { linesSaying("Video · 5\u00A0MB") == 1 }

        assertEquals(1, linesSaying("📱 On this phone · Video · 5\u00A0MB"))
        assertEquals("no separate size fact on the row", 0, linesSaying("💾 5\u00A0MB"))
        assertEquals("the copy line and the storage total only", 2, linesSaying("5\u00A0MB"))
    }

    private companion object {
        const val FIVE_MB = 5 * BYTES_PER_MB
        const val WAIT_MS = 5_000L
    }
}
