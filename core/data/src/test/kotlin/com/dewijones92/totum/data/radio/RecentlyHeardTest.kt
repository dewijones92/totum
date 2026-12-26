package com.dewijones92.totum.data.radio

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentlyHeardTest {

    private fun listen(id: String, at: Long, heardMs: Long) = StatEvent.Listen(
        at = at,
        playId = "$id-$at",
        itemId = id,
        title = "a song",
        kind = ListenKind.MUSIC,
        heardMs = heardMs,
        durationMs = 200_000,
    )

    @Test
    fun `the latest play decides, and a listen too short to count is a skip`() {
        val heard = RecentlyHeard.from(
            listOf(
                listen("a", at = 1, heardMs = 5_000),
                listen("a", at = 9, heardMs = 180_000),
                listen("b", at = 2, heardMs = 180_000),
                listen("b", at = 8, heardMs = 5_000),
            ),
        )

        assertEquals(SongPlay(9, skipped = false), heard.lastPlay("a"))
        assertEquals(SongPlay(8, skipped = true), heard.lastPlay("b"))
        assertEquals(null, heard.lastPlay("never"))
        assertEquals(2, heard.size)
    }

    private fun song(id: String, title: String, artist: String) = MusicSong(
        id,
        title,
        artist = artist,
        album = null,
        durationSeconds = null,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    @Test
    fun `hearing a song's track rests its video, and not another artist's cover`() {
        val track = listen("track", at = 5, heardMs = 180_000)
            .copy(title = "Do I Wanna Knit?", author = "Arctic Magpies")
        val older = track.copy(at = 3, itemId = "live", title = "Do I Wanna Knit? (Live)")
        val heard = RecentlyHeard.from(listOf(older, track))
        val rest = RadioRest(heardDays = 7, skippedDays = 14)

        val video = song("video", "Do I Wanna Knit? (Official Video)", "Arctic Magpies")
        assertEquals(SongPlay(5, skipped = false), heard.lastPlay(video))
        assertEquals(true, heard.rests(video, rest, nowMs = 1_000))
        assertEquals(false, heard.rests(song("cover", "Do I Wanna Knit?", "Dora Lipka"), rest, nowMs = 1_000))
    }
}
