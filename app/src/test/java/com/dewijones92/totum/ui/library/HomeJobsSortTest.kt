package com.dewijones92.totum.ui.library

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.addedAtEpochMs
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.ui.common.MediaSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Report 20261203T070300-21ee3421: in Library, Downloads, on the Pi, "newest" did not put a film downloaded
 * today near the top, because a torrent's item has no publish date and the Pi sent no time at all.
 */
class HomeJobsSortTest {

    private fun job(
        id: String,
        publishedAt: Instant? = null,
        queuedAt: Long? = null,
        finishedAt: Long? = null,
        state: HomeJobState = HomeJobState.DONE,
    ) = HomeJob(
        id,
        PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("torrent"),
                title = id,
                publishedAt = publishedAt,
                duration = null,
                mediaUrl = HttpUrl.of("https://totum.home/ts/stream/$id.mkv"),
            ),
            PlayHandle.Podcast(),
        ).toBackup(),
        state,
        audioOnly = false,
        queuedAtEpochMs = queuedAt,
        finishedAtEpochMs = finishedAt,
    )

    private val jobs = listOf(
        job("old-podcast", publishedAt = Instant.parse("2026-11-30T00:00:00Z"), finishedAt = 1_000),
        job("a-film-downloaded-today", publishedAt = null, finishedAt = 9_000),
        job("last-week", publishedAt = Instant.parse("2020-01-01T00:00:00Z"), finishedAt = 5_000),
    )

    private fun DownloadSort.order(of: List<HomeJob> = jobs) = sortedHomeJobs(of).map { it.id }

    @Test
    fun `newest added puts a film with no publish date that finished today first`() {
        assertEquals(
            listOf("a-film-downloaded-today", "last-week", "old-podcast"),
            DownloadSort.ByItem(MediaSort.ADDED_NEWEST).order(),
        )
    }

    @Test
    fun `oldest added is the reverse`() {
        assertEquals(
            listOf("old-podcast", "last-week", "a-film-downloaded-today"),
            DownloadSort.ByItem(MediaSort.ADDED_OLDEST).order(),
        )
    }

    @Test
    fun `a job still downloading is ordered by when it was queued`() {
        val mixed = jobs + job("queued-now", queuedAt = 20_000, state = HomeJobState.DOWNLOADING)
        assertEquals("queued-now", DownloadSort.ByItem(MediaSort.ADDED_NEWEST).order(mixed).first())
    }

    @Test
    fun `a job with no time at all goes last under newest added`() {
        val mixed = jobs + job("no-time-known")
        assertEquals("no-time-known", DownloadSort.ByItem(MediaSort.ADDED_NEWEST).order(mixed).last())
    }

    @Test
    fun `the Pi section knows when things were added once any job has a time`() {
        assertTrue(jobs.addedKnown { it.addedAtEpochMs })
        assertEquals(
            "opens on newest added",
            DownloadSort.ByItem(MediaSort.ADDED_NEWEST),
            DownloadSort.effective(null, jobs.addedKnown { it.addedAtEpochMs }),
        )
    }

    @Test
    fun `from an old Pi that sends no times the section falls back, and offers no added order`() {
        val fromAnOldPi = listOf(job("a"), job("b"))

        val known = fromAnOldPi.addedKnown { it.addedAtEpochMs }

        assertFalse(known)
        assertEquals(DownloadSort.ByItem(MediaSort.NEWEST), DownloadSort.effective(null, known))
        assertTrue(DownloadSort.offered(known).none { it.needsAdded })
        assertEquals(
            "an added order picked earlier does not silently do nothing",
            DownloadSort.ByItem(MediaSort.NEWEST),
            DownloadSort.effective(DownloadSort.ByItem(MediaSort.ADDED_NEWEST), known),
        )
    }
}
