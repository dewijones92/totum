package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.NoOriginal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CastControlTest {

    private val dir = Files.createTempDirectory("castcontrol").toFile()

    private fun helper(body: String): File = File(dir, "helper.sh").also { it.writeText(body) }

    private fun control(script: File) = PyCastControl("tv.local", "LG TV", python = "/bin/sh", helper = script.path)

    @Test
    fun `a Chromecast is sent our pieces and no file, and AirPlay by the same helper takes a file`() {
        assertEquals(NoOriginal.THIS_WAY_CANNOT_CARRY_IT, PyCastControl("tv.local", "LG TV").takesNone)
        assertNull(PyCastControl("tv.local", "LG TV", format = CastFormat.HLS).takesNone)
    }

    @Test
    fun `a Chromecast that failed to answer once is tried again, not given up on for ever`() = runBlocking {
        val counter = File(dir, "runs")
        val control = control(
            helper(
                """
                n=${'$'}(cat "${counter.path}" 2>/dev/null || echo 0); n=${'$'}((n+1)); echo ${'$'}n > "${counter.path}"
                if [ "${'$'}n" = 1 ]; then
                  echo '{"event":"error","message":"no Chromecast answered at tv.local"}'
                  exit 2
                fi
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                cat > /dev/null
                """.trimIndent()
            )
        )

        assertFalse("the first helper says it cannot find the TV", control.reachable())
        assertTrue("a new helper that connects is reachable", control.reachable())
    }

    @Test
    fun `a stale end from the item before does not end the one that is loading`() {
        val ended = CopyOnWriteArrayList<Boolean>()
        val latch = CountDownLatch(1)
        val control = control(
            helper(
                """
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                while read line; do
                  case "${'$'}line" in
                    *'"cmd":"load"'*)
                      echo '{"event":"status","state":"IDLE","idle":"CANCELLED","positionMs":9000,"durationMs":null,"contentId":"https://old"}'
                      echo '{"event":"status","state":"IDLE","idle":"INTERRUPTED","positionMs":9000,"durationMs":null}'
                      ;;
                    *'"cmd":"pause"'*)
                      echo '{"event":"status","state":"IDLE","idle":"FINISHED","positionMs":60000,"durationMs":60000,"contentId":"https://new"}'
                      ;;
                  esac
                done
                """.trimIndent()
            )
        )
        control.onEnded = { failed ->
            ended += failed
            latch.countDown()
        }

        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)

        Thread.sleep(SETTLE_MS)
        assertTrue("the stale ends of the old item ended nothing: ${ended.toList()}", ended.isEmpty())
        control.pause(true)
        assertTrue("the real end of the new item arrives", latch.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals("and only that one counted", listOf(false), ended.toList())
        control.stop()
    }

    private fun recordingHelper(log: File, extraEvents: String = "") = helper(
        """
        echo '{"event":"ready","name":"LG TV","model":"webOS"}'
        $extraEvents
        while read line; do echo "${'$'}line" >> "${log.path}"; done
        """.trimIndent()
    )

    private fun sent(log: File): List<String> =
        if (log.exists()) log.readLines().map { it.substringAfter("\"cmd\":\"").substringBefore('"') } else emptyList()

    private fun waitUntil(condition: () -> Boolean) {
        repeat(WAIT_TICKS) { if (!condition()) Thread.sleep(TICK_MS) }
    }

    @Test
    fun `a receiver that says PAUSED reads as paused, and one that says BUFFERING as neither`() {
        val told = CopyOnWriteArrayList<Boolean>()
        val control = control(
            helper(
                """
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                while read line; do
                  case "${'$'}line" in
                    *'"cmd":"load"'*)
                      echo '{"event":"status","state":"PLAYING","idle":null,"positionMs":1000,"durationMs":60000}'
                      echo '{"event":"status","state":"BUFFERING","idle":null,"positionMs":2000,"durationMs":60000}'
                      ;;
                    *'"cmd":"volume"'*)
                      echo '{"event":"status","state":"PAUSED","idle":null,"positionMs":3000,"durationMs":60000}'
                      ;;
                  esac
                done
                """.trimIndent()
            )
        )
        control.onPlaysNow = { told += it }
        runBlocking { control.reachable() }

        control.load("https://new", "audio/mpeg", "New", 0, picture = false)
        waitUntil { control.reading()?.positionMs == 2_000L }
        assertEquals("buffering is neither", null, control.reading()?.playsNow)
        assertEquals(listOf(true), told.toList())

        control.volume(20)
        waitUntil { told.size == 2 }
        assertEquals("paused by its own remote", false, control.reading()?.playsNow)
        assertEquals(listOf(true, false), told.toList())
        control.stop()
    }

    @Test
    fun `playing through the Chromecast player sends the helper a load and no volume`() {
        val log = File(dir, "sent.log")
        val control = control(recordingHelper(log))
        val streams = PiStreams(ProcessedSound("ffmpeg-not-run") { null }, null, 0)
        val player = ChromecastPlayer("LG TV", control, streams)

        runBlocking { control.reachable() }
        player.play(PlayRequest("https://example.com/talk.mp3", "10.0.0.5", SoundSettings(), 0, false, "Talk"))
        player.play(PlayRequest("https://example.com/two.mp3", "10.0.0.5", SoundSettings(), 0, false, "Two"))
        waitUntil { sent(log).size >= 3 }

        assertEquals(listOf("load", "stop", "load"), sent(log))

        player.volume(25)
        waitUntil { sent(log).size >= 4 }
        assertEquals(listOf("load", "stop", "load", "volume"), sent(log))
        control.stop()
    }

    @Test
    fun `a seek is sent to the helper and logged, and one with no helper running says it was not sent`() {
        val log = File(dir, "sent.log")
        val control = control(recordingHelper(log))
        val said = CopyOnWriteArrayList<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
        try {
            control.seek(5_000)
            assertTrue(said.toString(), said.any { "seek to 5000ms sent=false" in it && "no helper" in it })

            runBlocking { control.reachable() }
            control.seek(6_000)
            waitUntil { sent(log).isNotEmpty() }

            assertEquals(listOf("seek"), sent(log))
            assertTrue(said.toString(), said.any { "seek to 6000ms sent=true" in it })
        } finally {
            Diag.sink = before
            control.stop()
        }
    }

    @Test
    fun `a stop with nothing loaded is not sent, because the TV has no session to stop`() {
        val log = File(dir, "sent.log")
        val control = control(recordingHelper(log))
        runBlocking { control.reachable() }

        control.stop()
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)
        waitUntil { sent(log).isNotEmpty() }

        assertEquals(listOf("load"), sent(log))
        control.stop()
        waitUntil { sent(log).size >= 2 }
        assertEquals(listOf("load", "stop"), sent(log))
    }

    @Test
    fun `handing the TV back sends the helper a release, which is not a stop`() {
        val log = File(dir, "sent.log")
        val said = """{"event":"handback","quit":true,"why":"quit the receiver app Totum launched"}"""
        val control = control(recordingHelper(log, "echo '$said'"))
        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)
        control.stop()

        control.release()
        waitUntil { sent(log).size >= 3 }

        assertEquals(listOf("load", "stop", "release"), sent(log))
        control.stop()
    }

    @Test
    fun `a lost connection drops the helper, tells the player, and the next reach starts a fresh one`() {
        val counter = File(dir, "runs")
        val control = control(
            helper(
                """
                n=${'$'}(cat "${counter.path}" 2>/dev/null || echo 0); n=${'$'}((n+1)); echo ${'$'}n > "${counter.path}"
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                if [ "${'$'}n" = 1 ]; then
                  while read line; do
                    case "${'$'}line" in *'"cmd":"load"'*) echo '{"event":"connection","state":"LOST"}' ;; esac
                  done
                fi
                cat > /dev/null
                """.trimIndent()
            )
        )
        val lost = CopyOnWriteArrayList<String>()
        val latch = CountDownLatch(1)
        control.onLost = { reason ->
            lost += reason
            latch.countDown()
        }
        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)

        assertTrue("the loss reached the player", latch.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(1, lost.size)
        assertTrue(lost.single(), lost.single().contains("LOST"))
        assertTrue("a fresh helper connects", runBlocking { control.reachable() })
        assertEquals("2", counter.readText().trim())
    }

    @Test
    fun `a helper that dies while it plays is a loss, the place it reached is kept, and a fresh one starts`() {
        val counter = File(dir, "runs")
        val control = control(
            helper(
                """
                n=${'$'}(cat "${counter.path}" 2>/dev/null || echo 0); n=${'$'}((n+1)); echo ${'$'}n > "${counter.path}"
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                if [ "${'$'}n" = 1 ]; then
                  read line
                  echo '{"event":"status","state":"PLAYING","idle":null,"positionMs":90000,"durationMs":600000}'
                  exit 1
                fi
                cat > /dev/null
                """.trimIndent()
            )
        )
        val lost = CopyOnWriteArrayList<String>()
        val ended = CopyOnWriteArrayList<Boolean>()
        val latch = CountDownLatch(1)
        control.onEnded = { ended += it }
        control.onLost = { reason ->
            lost += reason
            latch.countDown()
        }
        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)

        assertTrue("the player was told that the helper died", latch.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(1, lost.size)
        assertTrue(lost.single(), "exit 1" in lost.single())
        assertEquals("the item did not end", emptyList<Boolean>(), ended.toList())
        assertEquals(90_000L, control.reading()?.positionMs)
        assertTrue("a fresh helper connects", runBlocking { control.reachable() })
        assertEquals("2", counter.readText().trim())
        control.release()
    }

    @Test
    fun `a helper that goes with nothing loaded is no loss`() {
        val log = File(dir, "sent.log")
        val lost = CopyOnWriteArrayList<String>()
        val control = control(
            helper(
                """
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                read line; echo "${'$'}line" >> "${log.path}"
                read line; echo "${'$'}line" >> "${log.path}"
                """.trimIndent()
            )
        )
        control.onLost = { lost += it }
        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)
        control.stop()

        waitUntil { sent(log).size == 2 }
        Thread.sleep(SETTLE_MS)

        assertEquals(listOf("load", "stop"), sent(log))
        assertEquals(emptyList<String>(), lost.toList())
    }

    @Test
    fun `a helper that ends because the device was handed back is no loss, though an item was loaded`() {
        val log = File(dir, "sent.log")
        val lost = CopyOnWriteArrayList<String>()
        val control = control(
            helper(
                """
                echo '{"event":"ready","name":"LG TV","model":"webOS"}'
                read line; echo "${'$'}line" >> "${log.path}"
                echo '{"event":"status","state":"PLAYING","idle":null,"positionMs":90000,"durationMs":600000}'
                read line; echo "${'$'}line" >> "${log.path}"
                exit 0
                """.trimIndent()
            )
        )
        control.onLost = { lost += it }
        runBlocking { control.reachable() }
        control.load("https://new", "audio/mpeg", "New", 0, picture = false)
        waitUntil { control.reading()?.positionMs == 90_000L }

        control.release()
        waitUntil { sent(log).size == 2 }
        Thread.sleep(SETTLE_MS)

        assertEquals(listOf("load", "release"), sent(log))
        assertEquals(emptyList<String>(), lost.toList())
    }

    @Test
    fun `a connection that comes back or is still connecting is not a loss`() {
        val log = File(dir, "sent.log")
        val control = control(
            recordingHelper(
                log,
                """
                echo '{"event":"connection","state":"CONNECTING"}'
                echo '{"event":"connection","state":"CONNECTED"}'
                """.trimIndent()
            )
        )
        val lost = CopyOnWriteArrayList<String>()
        control.onLost = { lost += it }

        runBlocking { control.reachable() }
        Thread.sleep(SETTLE_MS)

        assertTrue(lost.toList().toString(), lost.isEmpty())
        control.stop()
    }

    @Test
    fun `a release with no helper running is not an error`() {
        control(helper("exit 0")).release()
    }

    @Test
    fun `the volume the device reports is remembered, and unknown until it does`() {
        val log = File(dir, "sent.log")
        val control = control(recordingHelper(log, """sleep 2; echo '{"event":"volume","percent":1}'"""))

        runBlocking { control.reachable() }
        assertEquals(null, control.volumePercent())
        waitUntil { control.volumePercent() != null }

        assertEquals(1, control.volumePercent())
    }

    private companion object {
        const val WAIT_TICKS = 100
        const val TICK_MS = 50L
        const val WAIT_S = 10L
        const val SETTLE_MS = 700L
    }
}
