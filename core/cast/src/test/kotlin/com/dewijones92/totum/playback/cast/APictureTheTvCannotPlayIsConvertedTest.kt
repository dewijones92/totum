package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class APictureTheTvCannotPlayIsConvertedTest {

    private val port = TestPorts.free()
    private val dir = Files.createTempDirectory("cast-converted").toFile()
    private val clock = WorkClock()
    private val tv = FakeCastTv(CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true))
    private var speed: (ConvertPlan, Long) -> Double = { _, _ -> 10.0 }
    private val source = PictureProbe("video/hevc", 3840, 2160, 60_000_000)
    private val pictures = FakePictures { FakePictureEngine(source, clock) { plan, atUs -> speed(plan, atUs) } }
    private val server = serverWith(pictures)

    private val silent = object : AudioEngine by FakeAudioEngine() {
        override fun probe(): AudioProbe = throw NoSoundInIt(60_000_000, "a film from before the talkies")
    }

    private fun serverWith(
        pictures: PictureEngines?,
        sound: () -> AudioEngine = { FakeAudioEngine(durationUs = 60_000_000) },
    ) = CastStreamServer(
        engines = { sound() },
        skipSilence = { false },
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

    private fun film(name: String) = CastItem(
        "film",
        File(dir, name).also { file ->
            file.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/$name")).use { it.readBytes() })
        }.path,
    )

    private fun get(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))

    private fun sent(item: CastItem, from: CastStreamServer = server): Pair<String, String> {
        val url = checkNotNull(from.urlFor(item))
        return url.substringBeforeLast('/') to String(get(url).second)
    }

    private val card get() = tv.told.single { it.itemId == "film" }

    @Test
    fun `a film that the TV cannot show arrives as plain H264, and the card says from what and why`() {
        val (base, manifest) = sent(film("hvc1-320x180.mp4"))

        assertTrue(manifest, "avc1.42001F" in manifest && "height=\"1080\"" in manifest)
        assertEquals("ftyp", String(get("$base/video/init.mp4").second, 4, 4))
        assertEquals("moof", String(get("$base/video/14.m4s").second, 4, 4))
        val picture = card.picture as Part.Sent
        assertEquals(1080, picture.what.height)
        val made = picture.made as Made.Converted
        assertEquals("HEVC" to 2160, made.from.codec to made.from.height)
        assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, made.why.reason)
        assertTrue(tv.refused.toString(), tv.refused.isEmpty())
    }

    @Test
    fun `where nothing converts, as on the Pi, its sound goes alone as before`() {
        server.stopAll()
        val pi = serverWith(null)
        try {
            val (_, manifest) = sent(film("hvc1-320x180.mp4"), pi)

            assertFalse(manifest, "contentType=\"video\"" in manifest)
            assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, (card.picture as Part.LeftOut).why.reason)
        } finally {
            pi.stopAll()
        }
    }

    @Test
    fun `what the TV can show is never converted`() {
        val (_, manifest) = sent(film("avc-bframes-moov-faststart.mp4"))

        assertTrue(manifest, "contentType=\"video\"" in manifest)
        assertTrue(pictures.opened.isEmpty())
    }

    @Test
    fun `a TV that refuses it all the same gets it converted, then smaller, then its sound, and then it ends`() {
        val item = film("avc-bframes-moov-faststart.mp4")
        val said = mutableListOf<String?>()
        val heights = mutableListOf<String?>()
        repeat(4) {
            heights += Regex("height=\"(\\d+)\"").find(sent(item).second)?.groupValues?.get(1)
            said += server.refusedThere("film")
        }

        assertEquals(listOf("converted", "converted", "sound only", null), said)
        assertEquals(listOf("1080", "480", null), heights.drop(1))
        assertEquals(Reason.REFUSED, (card.picture as Part.LeftOut).why.reason)
    }

    @Test
    fun `a refused film that is started afresh goes as it is again, and once refused it stays converted`() {
        val item = film("avc-bframes-moov-faststart.mp4")
        fun height() = Regex("height=\"(\\d+)\"").find(sent(item).second)?.groupValues?.get(1)
        val original = height()
        assertEquals("converted", server.refusedThere("film"))
        assertEquals("1080", height())

        assertEquals("started afresh", original, height())
        assertEquals(1, pictures.opened.size)
        assertEquals("converted", server.refusedThere("film"))
        assertEquals("1080", height())
        assertEquals(720, server.stepDown("film")?.toHeight)
        assertEquals("720", height())
    }

    @Test
    fun `a phone that is too slow sends the sound alone, and the card says that it is too slow`() {
        speed = { _, _ -> 0.3 }

        val (_, manifest) = sent(film("hvc1-320x180.mp4"))

        assertFalse(manifest, "contentType=\"video\"" in manifest)
        assertEquals(Reason.TOO_SLOW, (card.picture as Part.LeftOut).why.reason)
        assertTrue(pictures.opened.all { (it as FakePictureEngine).closed })
    }

    @Test
    fun `a phone that falls behind later on asks to send it again, and it comes one step lower`() {
        val again = CopyOnWriteArrayList<String>()
        server.onFallingBehind = { again += it }
        speed = { plan, atUs -> if (plan.shape.rung == 1080 && atUs > 8_000_000) 0.5 else 5.0 }
        val item = film("hvc1-320x180.mp4")

        val (base, _) = sent(item)
        repeat(12) { get("$base/video/$it.m4s") }
        assertEquals(listOf("film"), again.toList())

        assertTrue("height=\"720\"" in sent(item).second)
    }

    @Test
    fun `a TV that keeps stalling gets a smaller one`() {
        val item = film("hvc1-320x180.mp4")
        sent(item)

        assertEquals(720, server.stepDown("film")?.toHeight)
        assertTrue("height=\"720\"" in sent(item).second)
        assertEquals(480, server.stepDown("film")?.toHeight)
        assertTrue("height=\"480\"" in sent(item).second)
        assertNull(server.stepDown("film"))
    }

    /** The same film, said to be in ten bits where a player looks for that. */
    private fun inTenBits() = film("avc-bframes-moov-faststart.mp4").also { item ->
        val file = File(item.uri)
        val bytes = file.readBytes()
        val name = "avcC".toByteArray()
        val at = (0..bytes.size - name.size).first { from -> name.indices.all { bytes[from + it] == name[it] } }
        bytes[at + name.size + 1] = 0x6E
        file.writeBytes(bytes)
    }

    @Test
    fun `H264 in ten bits is converted at once, and the card says that many show it black`() {
        val (_, manifest) = sent(inTenBits())

        assertTrue(manifest, "avc1.42001F" in manifest && "avc1.6E" !in manifest)
        val made = (card.picture as Part.Sent).made as Made.Converted
        assertEquals(Reason.OFTEN_STAYS_BLACK, made.why.reason)
    }

    @Test
    fun `from a phone that is too slow for it, it goes as it is`() {
        speed = { _, _ -> 0.3 }

        val (_, manifest) = sent(inTenBits())

        assertTrue(manifest, "avc1.6E" in manifest)
        assertTrue("${card.picture}", card.picture is Part.Sent)
    }

    @Test
    fun `way by way it is converted first too, unless the device lists ten bits`() {
        val shows = { url: String -> server.sendsPicture(url) ?: true }
        val item = inTenBits()
        val plain = TakesFiles { TakesFile.As(it.type) }
        val listsThem = object : TakesFiles by plain {
            override fun listsTheBitsOf(file: FileKind) = file.bits == 10
        }

        val first = server.walk(WantedThere(item, "TV", CastFormat.HLS, plain, shows)).load("Film", 0)
        assertEquals(CastFormat.HLS.mime, first?.contentType)
        val original = server.walk(WantedThere(item, "Other", CastFormat.HLS, listsThem, shows)).load("Film", 0)
        assertEquals("video/mp4", original?.contentType)
    }

    @Test
    fun `a picture that must be converted is not made ready while another one plays`() {
        val shows = { url: String -> server.sendsPicture(url) ?: true }
        val takes = TakesFiles { TakesFile.As(it.type) }
        fun walk(early: Boolean) =
            server.walk(WantedThere(inTenBits(), "TV", CastFormat.HLS, takes, shows, early = early))

        assertNull("two converters at once are too slow", walk(early = true).url)
        assertNotNull(walk(early = false).load("Film", 0))
    }

    @Test
    fun `a device that is tried way by way gets it after the original was refused`() {
        val takes = TakesFiles { TakesFile.As(it.type) }
        val shows = { url: String -> server.sendsPicture(url) ?: true }
        val item = film("hvc1-320x180.mp4")
        val walk = server.walk(WantedThere(item, "TV", CastFormat.HLS, takes, shows))
        val original = checkNotNull(walk.load("Film", 5_000))
        assertEquals("video/mp4", original.contentType)
        get(original.url)

        val converted = (checkNotNull(original.ifRefused).invoke(5_000) as NextWay.Go).what

        assertEquals(CastFormat.HLS.mime, converted.contentType)
        val base = converted.url.substringBeforeLast('/')
        assertTrue("avc1.42001F" in String(get(converted.url).second))
        assertEquals(15, String(get("$base/hls-video.m3u8").second).lines().count { it.startsWith("#EXTINF") })
        assertEquals("moof", String(get("$base/video/3.m4s").second, 4, 4))
        assertEquals(Reason.REFUSED, ((card.picture as Part.Sent).made as Made.Converted).why.reason)
        assertEquals(1080, (card.picture as Part.Sent).what.height)

        val smaller = (checkNotNull(converted.ifRefused).invoke(5_000) as NextWay.Go).what
        assertTrue("x480" in String(get(smaller.url).second))
        assertEquals(480, (card.picture as Part.Sent).what.height)

        val last = (checkNotNull(smaller.ifRefused).invoke(5_000) as NextWay.Go).what
        assertFalse(last.picture)
    }

    @Test
    fun `a film without any sound goes with silence as long as its picture, and the card says it has none`() {
        server.stopAll()
        val theatre = serverWith(pictures) { silent }
        try {
            val (base, manifest) = sent(film("hvc1-320x180.mp4"), theatre)

            assertTrue(manifest, "avc1.42001F" in manifest && "mediaPresentationDuration=\"PT60" in manifest)
            assertEquals("moof", String(get("$base/audio/14.m4s").second, 4, 4))
            assertEquals(Part.NotThere, card.sound)
        } finally {
            theatre.stopAll()
        }
    }

    @Test
    fun `with neither a sound nor a picture that can go there is nothing to play, and it says so`() {
        server.stopAll()
        val pi = serverWith(null) { silent }
        try {
            val url = checkNotNull(pi.urlFor(film("hvc1-320x180.mp4")))

            assertTrue(get(url).first >= 500)
        } finally {
            pi.stopAll()
        }
    }
}
