package com.dewijones92.totum.ui.common

import com.dewijones92.totum.R
import com.dewijones92.totum.domain.OfflineCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadAllLabelTest {

    private fun label(offline: OfflineCount, songs: Boolean = false, more: Boolean = false) =
        downloadAllLabel(offline, songs, more)

    private fun enabled(offline: OfflineCount, more: Boolean = false) =
        downloadAllButton(offline, songsOnly = false, moreToRead = more) {}!!.enabled

    @Test
    fun `something missing offers the download, named for songs when they are all songs`() {
        val some = OfflineCount(total = 30, downloaded = 12, inProgress = 3)

        assertEquals(R.string.music_download_album, label(some, songs = true))
        assertEquals(R.string.download_all, label(some))
        assertTrue(enabled(some))
    }

    @Test
    fun `everything here says so and cannot be pressed`() {
        val all = OfflineCount(total = 30, downloaded = 30, inProgress = 0)

        assertEquals(R.string.download_all_here, label(all, songs = true))
        assertFalse(enabled(all))
    }

    @Test
    fun `everything on the first page is not everything, so it can still be pressed`() {
        val firstPage = OfflineCount(total = 100, downloaded = 100, inProgress = 0)

        assertEquals(R.string.download_all, label(firstPage, more = true))
        assertTrue(enabled(firstPage, more = true))
    }

    @Test
    fun `the last ones on their way, and a list nothing in can be fetched, each say so`() {
        assertEquals(R.string.download_all_coming, label(OfflineCount(total = 3, downloaded = 2, inProgress = 1)))
        assertEquals(R.string.download_all_cannot, label(OfflineCount(2, 0, 0, cannot = 2)))
    }

    @Test
    fun `an empty list has no button`() {
        assertNull(downloadAllButton(OfflineCount.NONE, songsOnly = true) {})
    }
}
