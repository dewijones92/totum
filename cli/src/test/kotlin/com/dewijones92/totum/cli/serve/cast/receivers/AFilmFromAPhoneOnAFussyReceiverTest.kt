package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.FfmpegAudioEngine
import com.dewijones92.totum.cli.serve.cast.PiCastTvs
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.AudioEngine
import com.dewijones92.totum.playback.cast.AudioProbe
import com.dewijones92.totum.playback.cast.AudioRequest
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastHostPort
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.NoSoundInIt
import com.dewijones92.totum.playback.cast.Stills
import com.dewijones92.totum.playback.cast.WantedThere
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/** What a phone adds to what the Pi does: a TV that shows nothing but H.264 gets a picture of every film. */
class AFilmFromAPhoneOnAFussyReceiverTest {

    private val media by lazy { File(wanted("TOTUM_FUSSY_MEDIA")) }
    private val port = TestPorts.free()
    private val work by lazy { File(wanted("TOTUM_RECEIVER_OUT"), "work-phone") }
    private val taste = Taste("a plain TV", setOf("mp4", "mov", "hls"), setOf("h264"), setOf("aac"))
    private val control = FussyReceiver(taste)
    private val there = OriginalFirst(taste.name, control)
    private val phone by lazy {
        CastStreamServer(
            engines = ::soundOf,
            skipSilence = { false },
            host = object : CastHostPort {
                override val vpnInTheWay = false
                override fun baseUrl(port: Int) = "http://127.0.0.1:$port"
                override fun hold(active: Boolean) = Unit
            },
            tvs = PiCastTvs(),
            tools = piMediaTools(work),
            port = port,
            pictures = FfmpegPictures,
        )
    }

    @Before
    fun theMediaIsHere() = assumeTrue("no media was made for this", System.getenv("TOTUM_FUSSY_MEDIA") != null)

    @After
    fun tidy() {
        if (System.getenv("TOTUM_FUSSY_MEDIA") != null) phone.stopAll()
    }

    private fun soundOf(request: AudioRequest): AudioEngine {
        val ffmpeg = FfmpegAudioEngine(request.label, request.source, SoundSettings(), null, ProcessedSound())
        return object : AudioEngine by ffmpeg {
            override fun probe(): AudioProbe {
                if (Looked.at(request.source).sound == null) throw NoSoundInIt(FILM_US, "a silent film")
                return ffmpeg.probe()
            }
        }
    }

    private fun send(item: CastItem): Pair<String, Looked>? {
        val ended = CopyOnWriteArrayList<Boolean>()
        there.onEnded = { ended += it }
        control.refused.clear()
        val shows = { url: String -> phone.sendsPicture(url) ?: true }
        val walk = phone.walk(WantedThere(item, taste.name, CastFormat.HLS, there, shows))
        there.load(checkNotNull(walk.load(item.mediaId, startAtMs = 0)))
        val from = System.currentTimeMillis()
        while (control.plays == null && ended.isEmpty() && System.currentTimeMillis() - from < LIMIT_MS) {
            Thread.sleep(LOOK_MS)
        }
        println("fussy phone: ${item.mediaId} -> ${control.plays?.second ?: "nothing"}; refused ${control.refused}")
        return control.plays
    }

    private fun film(name: String) = CastItem(name, File(media, name).path)

    private fun whatIsWrongWith(name: String): String? {
        val (url, looked) = send(film(name)) ?: return "it does not play: ${there.whyFailed?.why}"
        return if (looked.picture == null) "it has no picture" else Watched.whatIsWrong(url, looked, SECONDS)
    }

    @Test
    fun `every film arrives with a picture that moves and a sound that is heard`() {
        val films = media.list().orEmpty().filter { it.substringBefore('-') in PICTURES && "." in it }.sorted()
        assertTrue("$films", films.size >= FILMS)

        assertEquals(emptyMap<String, String>(), films.associateWith(::whatIsWrongWith).filterValues { it != null })
    }

    @Test
    fun `a flash and its beep still come together after the picture is converted`() {
        val (url, looked) = checkNotNull(send(film("in-step.mkv")))
        assertEquals("h264", looked.picture)

        val told = said(
            "ffmpeg", "-hide_banner", "-nostdin", "-nostats", "-i", url,
            "-vf", "blackdetect=d=0.3:pix_th=0.2", "-af", "silencedetect=n=-30dB:d=0.3", "-f", "null", "-",
        )
        fun times(pattern: String) =
            Regex("""$pattern: ?([\d.]+)""").findAll(told).map { it.groupValues[1].toDouble() }.toList()
        val flashes = times("black_end").take(FLASHES)
        val beeps = times("silence_end").take(FLASHES)
        assertEquals("$flashes and $beeps", FLASHES, minOf(flashes.size, beeps.size))
        flashes.zip(beeps).forEach { (flash, beep) ->
            assertTrue("flashes at $flashes, beeps at $beeps", abs(flash - beep) < TOGETHER_S)
        }
    }

    @Test
    fun `a film that never had a sound comes with silence, so that the TV does not wait for one`() {
        val (url, looked) = checkNotNull(send(film("silent-hevc.mkv")))

        assertEquals("h264" to "aac", looked.picture to looked.sound)
        assertTrue(Watched.whatIsWrong(url, looked, SECONDS).orEmpty().startsWith("the sound is silent"))
    }

    @Test
    fun `a photo comes as a film, on a TV that does not take photos`() {
        val photo = File(work.apply { mkdirs() }, "boat.jpg")
        said("ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i", "testsrc2=s=640x360", "-frames:v", "1", photo.path)

        val played = send(Stills.itemOf(photo))

        assertNotNull("refused ${control.refused}", played)
        assertEquals("h264" to "aac", played?.second?.picture to played?.second?.sound)
        assertTrue("${control.refused}", control.refused.isNotEmpty())
    }

    private companion object {
        const val SECONDS = 6.0
        const val FILM_US = 6_000_000L
        const val LIMIT_MS = 90_000L
        const val LOOK_MS = 100L
        const val FLASHES = 3
        const val TOGETHER_S = 0.12
        const val FILMS = 13
        val PICTURES = setOf("h264", "hevc", "mpeg2", "mpeg4", "wmv.wmv", "vp9")
    }
}
