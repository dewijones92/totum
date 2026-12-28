package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.playback.cast.airplay.AirPlayFiles
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class APhotoReachesATvTest {

    private val port = TestPorts.free()
    private val dir = Files.createTempDirectory("cast-photo").toFile()
    private val clock = WorkClock()
    private val tv = FakeCastTv()
    private val photo = File(dir, "boat.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, 1, 2, 3)) }
    private val pictures =
        FakePictures { FakePictureEngine(PictureProbe("image/jpeg", 1920, 1080, UNKNOWN_US), clock) }
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { true },
        host = FakeCastHost("http://pi:$port"),
        tvs = tv,
        tools = null,
        port = port,
        later = { _, _ -> },
        now = clock::now,
        pictures = pictures,
    )

    @After
    fun tidy() {
        server.stopAll()
        dir.deleteRecursively()
    }

    private fun get(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))

    private fun sentTo(takes: TakesFiles): CastLoad {
        val shows = { url: String -> server.sendsPicture(url) ?: true }
        val wanted = WantedThere(Stills.itemOf(photo), "TV", CastFormat.HLS, takes, shows)
        return checkNotNull(server.walk(wanted).load("A boat", startAtMs = 0))
    }

    private fun assertIsAFilmOfAnHour(load: CastLoad) {
        assertEquals(CastFormat.HLS.mime, load.contentType)
        assertTrue(load.picture)
        val base = load.url.substringBeforeLast('/')
        assertTrue("avc1.42001F" in String(get(load.url).second))
        assertEquals(900, String(get("$base/hls-video.m3u8").second).lines().count { it.startsWith("#EXTINF") })
        assertEquals("moof", String(get("$base/video/2.m4s").second, 4, 4))
        assertEquals("moof", String(get("$base/audio/2.m4s").second, 4, 4))
    }

    private val card get() = tv.told.single()

    @Test
    fun `a TV that takes photos gets the photo itself`() {
        val load = sentTo(TakesFiles { TakesFile.As(it.type) })

        assertEquals("image/jpeg", load.contentType)
        assertEquals(photo.readBytes().toList(), get(load.url).second.toList())
        assertEquals(Made.AsItIs, (card.picture as Part.Sent).made)
        assertEquals(Part.NotThere, card.sound)
        assertTrue(pictures.opened.isEmpty())
    }

    @Test
    fun `one that refuses it after all gets a film of it`() {
        val load = sentTo(TakesFiles { TakesFile.As(it.type) })
        get(load.url)

        assertIsAFilmOfAnHour((checkNotNull(load.ifRefused).invoke(0) as NextWay.Go).what)
    }

    @Test
    fun `where a photo cannot go, as over AirPlay, a film of it goes at once, and its card names no sound`() {
        assertIsAFilmOfAnHour(sentTo(TakesFiles { AirPlayFiles.takes(it) }))

        assertTrue((card.picture as Part.Sent).made is Made.Converted)
        assertEquals(Part.NotThere, card.sound)
    }

    @Test
    fun `only a photo on this device is one`() {
        assertEquals("image/jpeg", Stills.typeOf("file:///photos/boat.JPG"))
        assertNull(Stills.typeOf("/films/boat.mp4"))
        assertNull(Stills.typeOf("https://pictures.example/boat.jpg"))
    }
}
