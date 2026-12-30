package com.dewijones92.totum.playback

import androidx.media3.datasource.cache.Cache
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class AStreamIsOfferedToTheItemThatPlaysItTest {

    private fun address(
        stream: String,
        itag: Int = 251,
        length: Long = 5_000_000,
        mime: String = "audio%2Fwebm",
        signedAt: Int = 1,
        extra: String = "",
    ) = "https://rr$signedAt---sn-x.googlevideo.com/videoplayback?expire=$signedAt&id=$stream&itag=$itag" +
        "&clen=$length&mime=$mime&n=n$signedAt$extra"

    private val noCache = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cache::class.java)) { _, _, _ ->
        error("nothing is read here")
    } as Cache
    private val noFill = TeeFill(noCache) { error("nothing is fetched here") }

    private fun opens(url: String) = PlaybackTee.noteOpen(url, noFill)

    @Test
    fun `a sound whose address carries YouTube's own stream id is offered to the video it plays for`() {
        val sound = address("o-one")
        PlaybackTee.handed("video-one", sound, null)

        opens(sound)

        assertTrue(PlaybackTee.canTee("video-one"))
        assertTrue("video-one" in PlaybackTee.teeableNow.value)
        assertFalse("nothing is filed under the address's id", PlaybackTee.canTee("o-one"))
    }

    @Test
    fun `the sound that rides beside a picture is offered, the picture is not`() {
        val picture = address("o-two", itag = 248, mime = "video%2Fwebm")
        val sound = address("o-two")
        PlaybackTee.handed("video-two", picture, sound)

        opens(picture)
        assertFalse(PlaybackTee.canTee("video-two"))

        opens(sound)
        assertTrue(PlaybackTee.canTee("video-two"))
    }

    @Test
    fun `the same stream signed again still belongs to its item`() {
        PlaybackTee.handed("video-three", address("o-three", signedAt = 1), null)

        opens(address("o-three", signedAt = 2))

        assertTrue(PlaybackTee.canTee("video-three"))
    }

    @Test
    fun `a stream of the same length and format but another id is not taken for the item's own`() {
        PlaybackTee.handed("video-four", address("o-four"), null)

        opens(address("o-other"))

        assertFalse(PlaybackTee.canTee("video-four"))
    }

    @Test
    fun `another format, another length or a dubbed track of the same video is not taken for the one it plays`() {
        PlaybackTee.handed("video-five", address("o-five"), null)

        opens(address("o-five", itag = 140))
        opens(address("o-five", length = 5_000_001))
        opens(address("o-five", extra = "&xtags=acont%3Ddubbed%3Alang%3Dde"))

        assertFalse(PlaybackTee.canTee("video-five"))
    }

    @Test
    fun `the next item, handed over early, is offered only once its own sound opens`() {
        PlaybackTee.handed("playing", address("o-playing"), null)
        PlaybackTee.handed("up-next", address("o-next"), null)

        opens(address("o-playing"))
        assertTrue(PlaybackTee.canTee("playing"))
        assertFalse(PlaybackTee.canTee("up-next"))

        opens(address("o-next"))
        assertTrue(PlaybackTee.canTee("up-next"))
    }

    @Test
    fun `a stream the player was never handed is offered to nobody, whatever its address says`() {
        opens(address("video-six"))

        assertFalse(PlaybackTee.canTee("video-six"))
    }

    @Test
    fun `a podcast is still not offered`() {
        val episode = "https://feeds.test/ep/12.mp3?mime=audio%2Fmpeg"
        PlaybackTee.handed("episode", episode, null)

        opens(episode)

        assertFalse(PlaybackTee.canTee("episode"))
    }

    @Test
    fun `a poorer sound than a download would take is not offered, and the reason is told`() {
        val poor = address("o-seven", itag = 249)
        PlaybackTee.handed("video-seven", poor, null)

        opens(poor)

        assertFalse(PlaybackTee.canTee("video-seven"))
        assertTrue(PlaybackTee.whyNotTeeable("video-seven"), "itag 249" in PlaybackTee.whyNotTeeable("video-seven"))
    }

    @Test
    fun `the offer follows what plays now, from a good sound to a levelled one and back`() {
        val good = address("o-eight")
        val levelled = address("o-eight", length = 5_000_100, extra = "&xtags=drc%3D1")
        PlaybackTee.handed("video-eight", good, null)
        PlaybackTee.handed("video-eight", levelled, null)

        opens(good)
        assertTrue(PlaybackTee.canTee("video-eight"))

        opens(levelled)
        assertFalse(PlaybackTee.canTee("video-eight"))
        assertFalse("video-eight" in PlaybackTee.teeableNow.value)

        opens(good)
        assertTrue(PlaybackTee.canTee("video-eight"))
    }
}
