package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.cast.CastFixtures
import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.FakeCastControl
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** A TV says its own name, so it can be the name of any device at home. */
class AFarTvBesideHomeDevicesTest {

    private val port = TestPorts.free()
    private val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port)
    private val tvs = FarTvs(Files.createTempDirectory("far-tvs").resolve("far-tvs.json").toFile(), pollWaitMs = 0)
    private val sound = CastFixtures().tone("one.wav", 2).path
    private val request =
        PlayRequest(sound, "x", SoundSettings(), 0, picture = false, "One", CastItem("one", sound, listening = true))

    private fun says(call: String, what: String): String =
        String((tvs.link.replyToGuest(FAR, call, what, FAR) as HttpReply.Bytes).body)

    private fun givenLast(): String =
        Regex("\"url\":\"([^\"]+)\"").findAll(says("poll", "after=0")).last().groupValues[1]

    private fun statusOf(address: String): Int {
        val path = "/c/" + address.substringAfter("/c/")
        return when (val reply = streams.serveSession(HttpRequest("GET", path, emptyMap(), "a test"))) {
            is HttpReply.Bytes -> reply.status
            is HttpReply.Stream -> reply.status
        }
    }

    @Test
    fun `a far TV and a device at home with one name play one thing, and neither ends the other's stream`() {
        says("hello", "name=Living+room")
        tvs.letIn(FAR, "1a", isMine = false)
        val found = runBlocking { FarTvSource(tvs, streams).find(fresh = true) }.single()
        assertEquals("Living room", found.target.label)
        assertTrue("a phone away from home may choose it", found.target.fromAnywhere)
        assertFalse("a phone says so before it sends a film", found.target.showsPictures)
        val far = found.kit().player
        val control = FakeCastControl()
        val home = ChromecastPlayer("Living room", control, streams)

        far.play(request)
        val given = givenLast()
        home.play(request)
        assertEquals(200, statusOf(given))

        far.stop()
        assertEquals(404, statusOf(given))
        assertEquals("the one at home plays on", 200, statusOf(control.loads.last().url))

        far.play(request)
        val again = givenLast()
        home.stop()
        assertEquals("the far one plays on", 200, statusOf(again))
    }

    private companion object {
        const val FAR = "tv-0a1b2c3d-1111-4222-8333-444455556666"
    }
}
