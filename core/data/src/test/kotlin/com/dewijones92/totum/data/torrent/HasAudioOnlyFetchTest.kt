package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.toPlayable
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.TorrentIds
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HasAudioOnlyFetchTest {

    private fun playable(id: String, source: SourceId) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = source,
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private val jellyfinFilm = JellyfinItem(
        id = "94effbb4000000000000000000000001",
        name = "Heat",
        kind = JellyfinKind.MOVIE,
        year = 1995,
        runtimeMs = 170 * 60_000L,
        container = "mkv",
    ).toPlayable(HttpUrl.of("https://totum.example/fetch/jellyfin/stream/94effbb4000000000000000000000001.mkv"))

    private val jellyfinEpisode = JellyfinItem(
        id = "0123456789abcdef0123456789abcdef",
        name = "Mr Wolf",
        kind = JellyfinKind.EPISODE,
        seriesName = "Bluey",
        seasonNumber = 1,
        episodeNumber = 4,
        container = "mkv",
    ).toPlayable(HttpUrl.of("https://totum.example/fetch/jellyfin/stream/0123456789abcdef0123456789abcdef.mkv"))

    @Test
    fun `a Jellyfin film has no audio-only fetch, because its bytes live on the home server`() {
        assertFalse(jellyfinFilm.hasAudioOnlyFetch)
    }

    @Test
    fun `a Jellyfin episode has none either, whatever series it belongs to`() {
        assertFalse(jellyfinEpisode.hasAudioOnlyFetch)
    }

    @Test
    fun `a torrent still has none`() {
        assertFalse(playable("torrent:abc:0", TorrentIds.SOURCE).hasAudioOnlyFetch)
    }

    @Test
    fun `what cannot be downloaded has none, a file on the phone or a karaoke song`() {
        assertFalse(playable("karaoke:tin-boat", KaraokeIds.SOURCE).hasAudioOnlyFetch)
        assertFalse(playable("phone:audio:42", SourceId("phone")).hasAudioOnlyFetch)
    }

    @Test
    fun `a podcast episode and a video from elsewhere still do`() {
        assertTrue(playable("feed-ep-1", SourceId("feed")).hasAudioOnlyFetch)
        assertTrue(playable("yt:abc", SourceId("youtube:chan")).hasAudioOnlyFetch)
    }
}
