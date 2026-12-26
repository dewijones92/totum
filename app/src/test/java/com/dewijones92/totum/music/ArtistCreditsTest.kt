package com.dewijones92.totum.music

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.music.ArtistLink
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.ui.common.MusicPage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which song YouTube Music is asked about when its artist is gone to. All names are made up. */
class ArtistCreditsTest {

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=$VIDEO_ID")
    private val catalogue = FakeYouTubeMusicCatalogue(
        radioBatches = listOf(
            RadioBatch(
                songs = listOf(
                    MusicSong(
                        videoId = VIDEO_ID,
                        title = "Tin boat",
                        artist = SEVERAL,
                        album = null,
                        durationSeconds = null,
                        thumbnailUrl = null,
                        watchUrl = watch,
                        artists = listOf(ArtistLink("Nobody", "UCone"), ArtistLink("Noone", "UCtwo")),
                    ),
                ),
                continuation = null,
            ),
        ),
    )
    private val credits = ArtistCredits(catalogue)

    private fun song(id: String, url: HttpUrl?, author: String = SEVERAL) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("music"),
        title = "Tin boat",
        publishedAt = null,
        duration = null,
        author = author,
        mediaUrl = url,
        contentKind = MediaContentKind.MUSIC,
    )

    @Test
    fun `a song of YouTube with several artists is asked about once, and offers each of them`() = runTest {
        val song = song(VIDEO_ID, watch)

        assertTrue(credits.needsAsking(song))
        val page = credits.pageFor(song)
        credits.pageFor(song)

        assertEquals(listOf("Nobody", "Noone"), (page as MusicPage.ArtistChoice).artists.map { it.name })
        assertEquals(listOf(RadioSeed.forSong(VIDEO_ID)), catalogue.radioRequests.map { it.first })
    }

    @Test
    fun `a song that is not of YouTube is never asked about`() = runTest {
        val onThePhone = song("phone:audio:7.abc", url = null)

        assertFalse(credits.needsAsking(onThePhone))
        assertEquals(MusicPage.Artist(null, SEVERAL), credits.pageFor(onThePhone))
        assertEquals(emptyList<Any>(), catalogue.radioRequests)
    }

    @Test
    fun `a song with one artist needs no asking`() = runTest {
        val alone = song(VIDEO_ID, watch, author = "Nobody")

        assertFalse(credits.needsAsking(alone))
        assertEquals(MusicPage.Artist(null, "Nobody"), credits.pageFor(alone))
        assertEquals(emptyList<Any>(), catalogue.radioRequests)
    }

    private companion object {
        const val VIDEO_ID = "madeUpSong1"
        const val SEVERAL = "Nobody & Noone"
    }
}
