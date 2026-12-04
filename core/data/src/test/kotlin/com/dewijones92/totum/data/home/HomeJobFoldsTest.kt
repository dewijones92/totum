package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeJobFoldsTest {

    private fun job(
        id: String,
        title: String,
        fileKey: String?,
        author: String? = null,
        thumbnail: String? = null,
        state: HomeJobState = HomeJobState.DONE,
    ) = HomeJob(
        id = id,
        item = BackupItem(
            itemId = id,
            sourceId = "s",
            title = title,
            author = author,
            thumbnailUrl = thumbnail,
            contentKind = "STANDARD",
            playbackType = "PODCAST",
        ),
        state = state,
        audioOnly = false,
        bytes = 10,
        totalBytes = 10,
        fileKey = fileKey,
    )

    private val torrent = job(
        "torrent:abc:1",
        "A.Made.Up.Film.2026.1080p.x265",
        "k1",
        author = "A.Made.Up.Film.2026.1080p.x265",
    )
    private val jellyfin = job("jellyfin:0a1b2c3d", "A Made Up Film", "k1", thumbnail = "https://pi/jellyfin/image/x")

    @Test
    fun `two jobs for one file are one row under the nicer title`() {
        val rows = HomeJobFolds.rows(listOf(torrent, jellyfin))

        assertEquals(1, rows.size)
        assertEquals("the row acts on the job that holds the bytes", "torrent:abc:1", rows.single().id)
        assertEquals("A Made Up Film", rows.single().item.title)
        assertNull("the release name is not shown", rows.single().item.author)
        assertEquals("https://pi/jellyfin/image/x", rows.single().item.thumbnailUrl)
    }

    @Test
    fun `the order of the two jobs does not change which row is shown`() {
        assertEquals(
            HomeJobFolds.rows(listOf(torrent, jellyfin)),
            HomeJobFolds.rows(listOf(jellyfin, torrent)),
        )
    }

    @Test
    fun `a picture the holder already has is kept`() {
        val withPicture = torrent.copy(item = torrent.item.copy(thumbnailUrl = "https://poster/t.jpg"))

        assertEquals(
            "https://poster/t.jpg",
            HomeJobFolds.rows(listOf(withPicture, jellyfin)).single().item.thumbnailUrl
        )
    }

    @Test
    fun `jobs for different files stay as they are`() {
        val other = job("torrent:def:1", "Another", "k2")

        assertEquals(listOf(torrent, other), HomeJobFolds.rows(listOf(torrent, other)))
    }

    @Test
    fun `a job with no file key is never folded`() {
        val a = job("a", "A", null)
        val b = job("b", "B", null)

        assertEquals(listOf(a, b), HomeJobFolds.rows(listOf(a, b)))
    }

    @Test
    fun `a Jellyfin job alone is its own row`() {
        assertEquals(listOf(jellyfin), HomeJobFolds.rows(listOf(jellyfin)))
    }

    @Test
    fun `three jobs on one file are one row and the rest of the list keeps its order`() {
        val before = job("torrent:x:1", "Before", "k0")
        val after = job("torrent:y:1", "After", "k9")
        val second = job("jellyfin:99887766", "Second name", "k1")

        val rows = HomeJobFolds.rows(listOf(before, jellyfin, torrent, second, after))

        assertEquals(listOf("torrent:x:1", "torrent:abc:1", "torrent:y:1"), rows.map { it.id })
    }

    @Test
    fun `siblings are the other jobs on the same file`() {
        val other = job("torrent:def:1", "Another", "k2")

        assertEquals(listOf(jellyfin), HomeJobFolds.siblingsOf(torrent, listOf(torrent, jellyfin, other)))
        assertEquals(emptyList<HomeJob>(), HomeJobFolds.siblingsOf(other, listOf(torrent, jellyfin, other)))
        assertEquals(emptyList<HomeJob>(), HomeJobFolds.siblingsOf(job("n", "N", null), listOf(torrent, jellyfin)))
    }

    @Test
    fun `describe names what was folded, and says nothing when nothing was`() {
        assertEquals(
            "2 job(s) shown as 1 row(s); one file each: torrent:abc:1 + jellyfin:0a1b2c3d",
            HomeJobFolds.describe(listOf(torrent, jellyfin)),
        )
        assertNull(HomeJobFolds.describe(listOf(torrent, job("torrent:def:1", "Another", "k2"))))
    }
}
