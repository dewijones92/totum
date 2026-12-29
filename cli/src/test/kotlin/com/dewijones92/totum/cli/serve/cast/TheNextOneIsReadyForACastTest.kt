package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

class TheNextOneIsReadyForACastTest {

    private val port = TestPorts.free()
    private val fixtures = CastFixtures()
    private val control = FakeCastControl().apply { format = CastFormat.HLS }
    private val lines = CopyOnWriteArrayList<String>()
    private val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000)
    private val player = ChromecastPlayer("TV", control, streams)
    private val one = ask(fixtures.tone("one.wav", 9))
    private val two = ask(fixtures.tone("two.wav", 9))

    private fun ask(file: File) = PlayRequest(
        file.path,
        "10.0.0.5",
        SoundSettings(boost = VolumeBoost.AUTO),
        startAtMs = 0,
        picture = false,
        title = file.name,
        cast = CastItem(file.name, file.path, durationMs = 9_000, listening = true),
    )

    @Before
    fun hear() {
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun tidy() {
        player.stop()
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun timesOpened(request: PlayRequest) = lines.count { "TV|${request.title} -> " in it }

    private fun makeReady(request: PlayRequest) {
        val before = isReady()
        player.makeReady(request)
        val until = System.currentTimeMillis() + 30_000
        while (isReady() == before && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals(lines.joinToString("\n"), before + 1, isReady())
    }

    private fun isReady() = lines.count { " is ready for TV " in it }

    private fun status(url: String): Int {
        val local = URL(url.replace("http://pi:", "http://127.0.0.1:"))
        return (local.openConnection() as HttpURLConnection).run { responseCode.also { disconnect() } }
    }

    @Test
    fun `it is opened while the other plays on, and nothing is opened again when it plays`() {
        player.play(one)
        makeReady(two)
        val playing = control.loads.single().url
        assertEquals("the one that plays is left alone", 200, status(playing))

        player.play(two)

        assertEquals(1, timesOpened(two))
        val next = control.loads.last().url
        assertTrue("$playing $next", next != playing)
        assertEquals(200, status(next))
        assertEquals(404, status(playing))
    }

    @Test
    fun `with another boost it is made anew, and the one with the old boost is never played`() {
        player.play(one)
        makeReady(two)
        val louder = two.copy(sound = SoundSettings(boost = VolumeBoost.OFF, skipSilence = true))
        makeReady(louder)

        player.play(louder)

        assertEquals(2, timesOpened(two))
        assertEquals(200, status(control.loads.last().url))
    }

    @Test
    fun `when it is stopped nothing stays ready`() {
        player.play(one)
        makeReady(two)

        player.stop()
        player.play(two)

        assertEquals("it is opened when it is asked for", 2, timesOpened(two))
    }
}
