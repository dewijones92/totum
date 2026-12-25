package com.dewijones92.totum.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real parser, which is the same one in every older app: the home server's own line changes nothing for it. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class AnyPlayerReadsAPlaylistThatRanOutTest {

    private fun parsed(text: String) =
        HlsPlaylistParser().parse(Uri.parse("https://home.test/index.m3u8"), text.byteInputStream()) as HlsMediaPlaylist

    @Test
    fun theLineThatSaysThereIsNoMoreRoomIsPassedOverAndKept() {
        val before = parsed(PLAYLIST)
        val ranOut = parsed("$PLAYLIST$NO_MORE_ROOM\n")

        assertEquals(before.segments.map { it.url to it.durationUs }, ranOut.segments.map { it.url to it.durationUs })
        assertEquals(before.durationUs, ranOut.durationUs)
        assertFalse("it must not look like the end of the film", ranOut.hasEndTag)
        assertFalse(NO_MORE_ROOM in before.tags)
        assertTrue(NO_MORE_ROOM in ranOut.tags)
    }

    private companion object {
        const val PLAYLIST = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXTINF:6.016000,\nindex0.ts\n#EXTINF:5.984000,\nindex1.ts\n"
    }
}
