package com.dewijones92.totum.ui.common

import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopyOffersTest {

    private val film = PlayableItem(
        MediaItem(
            MediaItemId("v1"),
            SourceId("torrent"),
            "A film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv"),
        ),
        PlayHandle.Podcast(),
    ).toBackup()

    private fun job(state: HomeJobState) = HomeJob("v1", film, state, audioOnly = false)

    private val onPhone = DownloadState.Downloaded("/x")

    @Test
    fun `an item with no copy can be downloaded and has nothing to remove`() {
        val offers = copyOffers(DownloadState.NotDownloaded, null)

        assertEquals(R.string.download, offers.download)
        assertNull(offers.removeFromPhone)
        assertNull(offers.removeFromPi)
    }

    @Test
    fun `a phone copy alone can be removed or downloaded again`() {
        val offers = copyOffers(onPhone, null)

        assertEquals(R.string.download_delete, offers.removeFromPhone)
        assertEquals(R.string.item_copy_download_again, offers.download)
        assertNull(offers.removeFromPi)
    }

    @Test
    fun `a Pi copy alone can be removed from the Pi`() {
        val offers = copyOffers(DownloadState.NotDownloaded, job(HomeJobState.DONE))

        assertEquals(R.string.home_delete, offers.removeFromPi)
        assertNull(offers.removeFromPhone)
    }

    @Test
    fun `with a copy in each place each removal says it keeps the other`() {
        val offers = copyOffers(onPhone, job(HomeJobState.DONE))

        assertEquals(R.string.home_delete_phone_only, offers.removeFromPhone)
        assertEquals(R.string.home_delete_home_only, offers.removeFromPi)
    }

    @Test
    fun `nothing is offered to download while the phone is already downloading`() {
        assertNull(copyOffers(DownloadState.Downloading(1, 2), null).download)
    }

    @Test
    fun `a download running on the phone can be cancelled`() {
        assertEquals(R.string.downloads_cancel, copyOffers(DownloadState.Downloading(1, 2), null).cancel)
    }

    @Test
    fun `a job running or waiting at home can be cancelled from the item`() {
        assertEquals(
            R.string.downloads_cancel,
            copyOffers(DownloadState.NotDownloaded, job(HomeJobState.DOWNLOADING)).cancel
        )
        assertEquals(
            R.string.downloads_cancel,
            copyOffers(DownloadState.NotDownloaded, job(HomeJobState.WAITING)).cancel
        )
    }

    @Test
    fun `nothing running means nothing to cancel`() {
        assertNull(copyOffers(DownloadState.NotDownloaded, null).cancel)
        assertNull(copyOffers(onPhone, job(HomeJobState.DONE)).cancel)
        assertNull(copyOffers(DownloadState.NotDownloaded, job(HomeJobState.FAILED)).cancel)
    }

    @Test
    fun `a Pi job that has not finished is not a copy to remove from here`() {
        assertNull(copyOffers(DownloadState.NotDownloaded, job(HomeJobState.DOWNLOADING)).removeFromPi)
    }
}
