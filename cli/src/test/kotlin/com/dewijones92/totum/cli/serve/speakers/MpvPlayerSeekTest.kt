package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class MpvPlayerSeekTest {

    private class FakeMpvSocket(path: File, private val answer: (List<String>) -> String) : AutoCloseable {
        val commands = CopyOnWriteArrayList<List<String>>()
        private val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
            .apply { bind(UnixDomainSocketAddress.of(path.toPath())) }

        init {
            thread(isDaemon = true, name = "fake-mpv-ipc") {
                while (server.isOpen) {
                    runCatching {
                        server.accept().use { channel ->
                            val line = Channels.newInputStream(channel).bufferedReader().readLine()
                            val words = Json.parseToJsonElement(line).jsonObject["command"]!!.jsonArray
                                .map { it.jsonPrimitive.content }
                            commands += words
                            channel.write(ByteBuffer.wrap((answer(words) + "\n").toByteArray()))
                        }
                    }
                }
            }
        }

        override fun close() = server.close()
    }

    private val dir = Files.createTempDirectory("mpv-seek-test").toFile()
    private var player: MpvPlayer? = null
    private var fake: FakeMpvSocket? = null
    private val said = CopyOnWriteArrayList<String>()
    private val before = Diag.sink

    @After
    fun stop() {
        Diag.sink = before
        fake?.close()
        player?.stop()
    }

    private fun script(name: String, body: String): String =
        File(dir, name).apply {
            writeText("#!/bin/sh\n$body\n")
            setExecutable(true)
        }.path

    private fun recordingScript(name: String): String = script(
        name,
        """printf '%s\n' "${'$'}@" >> "${dir.path}/$name.runs"; echo --- >> "${dir.path}/$name.runs"; sleep 30""",
    )

    private fun runs(name: String): List<List<String>> {
        val file = File(dir, "$name.runs")
        if (!file.isFile) return emptyList()
        return file.readText().split("---\n").filter { it.isNotBlank() }.map { it.lines().filter(String::isNotEmpty) }
    }

    private fun waitForRuns(name: String, count: Int) {
        repeat(WAIT_TICKS) { if (runs(name).size < count) Thread.sleep(TICK_MS) }
        assertEquals("$name started $count time(s)", count, runs(name).size)
    }

    private val offered = CopyOnWriteArrayList<String>()
    private val done = CopyOnWriteArrayList<String>()

    private fun mpv(): MpvPlayer {
        Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
        val processed = ProcessedSound(recordingScript("ffmpeg")) { null }
        return MpvPlayer(
            "bar",
            dir,
            recordingScript("mpv"),
            processed,
            { _, url -> "$url?${offered.size}".also { offered += it } },
            { null },
            doneWith = {
                done += it
                null
            },
        ).also { player = it }
    }

    private fun listening(answer: (List<String>) -> String): FakeMpvSocket {
        fake?.close()
        return FakeMpvSocket(File(dir, "mpv-bar.sock"), answer).also { fake = it }
    }

    private fun request(sound: SoundSettings = SoundSettings(), startAtMs: Long = 0) =
        PlayRequest(
            "https://example.com/talk.mp3",
            "bluez_output.AA_BB.1",
            sound,
            startAtMs,
            picture = false,
            title = "T"
        )

    private val boosted = SoundSettings(boost = VolumeBoost.AUTO)

    private fun success(data: String = "null") = """{"data":$data,"request_id":0,"error":"success"}"""

    @Test
    fun `a seek on a processed item starts the sound pipeline again from the new place, since mpv reads a pipe`() {
        val p = mpv()
        p.play(request(boosted, startAtMs = 5_000))
        waitForRuns("ffmpeg", 1)
        val socket = listening { success() }

        p.seek(90_000)

        waitForRuns("ffmpeg", 2)
        val decode = runs("ffmpeg").last()
        assertEquals(listOf("-ss", "90.000"), decode.slice(decode.indexOf("-ss")..decode.indexOf("-ss") + 1))
        assertFalse("no seek was sent down a pipe: ${socket.commands}", socket.commands.any { it.first() == "seek" })
        assertTrue(said.toString(), said.any { "seek to 90000ms" in it && "pipe it cannot seek in" in it })
    }

    @Test
    fun `each start gives the address of the one before back, and a stop gives back the last`() {
        val p = mpv()
        p.play(request(boosted))
        waitForRuns("ffmpeg", 1)
        listening { success() }
        assertEquals(emptyList<String>(), done)

        p.seek(90_000)
        waitForRuns("ffmpeg", 2)
        assertEquals(offered.take(1), done)

        p.stop()
        p.stop()
        assertEquals(offered, done)
        assertEquals(2, done.size)
    }

    @Test
    fun `after that restart the position the deck reads follows the seek`() {
        val p = mpv()
        p.play(request(boosted))
        waitForRuns("ffmpeg", 1)
        listening { success() }
        p.seek(90_000)
        waitForRuns("ffmpeg", 2)

        listening { words -> if (words.last() == "time-pos") success("0.5") else success() }

        assertEquals(90_500L, p.positionMs)
    }

    @Test
    fun `a seek on a paused processed item restarts it paused, so it does not start playing by itself`() {
        val p = mpv()
        p.play(request(boosted))
        waitForRuns("ffmpeg", 1)
        listening { success() }
        p.pause(true)

        p.seek(60_000)

        waitForRuns("mpv", 2)
        assertTrue(runs("mpv").last().toString(), "--pause" in runs("mpv").last())
        assertFalse("--pause" in runs("mpv").first())
    }

    @Test
    fun `a seek on a stream mpv says is not seekable starts it again from there instead`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        val socket = listening { words -> if (words.last() == "seekable") success("false") else success() }

        p.seek(75_000)

        waitForRuns("mpv", 2)
        assertTrue(runs("mpv").last().toString(), "--start=75.0" in runs("mpv").last())
        assertFalse("mpv was not even asked: ${socket.commands}", socket.commands.any { it.first() == "seek" })
        assertTrue(said.toString(), said.any { "not seekable" in it })
    }

    @Test
    fun `a seek mpv refuses is logged with its reason and starts the item again from there`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        listening { words ->
            when (words.first()) {
                "seek" -> """{"request_id":0,"error":"invalid parameter"}"""
                else -> success("true")
            }
        }

        p.seek(75_000)

        waitForRuns("mpv", 2)
        assertTrue(runs("mpv").last().toString(), "--start=75.0" in runs("mpv").last())
        assertTrue(said.toString(), said.any { "answered \"invalid parameter\"" in it })
    }

    @Test
    fun `a seek mpv takes is left to mpv, with no restart`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        val socket = listening { success("true") }

        p.seek(90_000)

        assertEquals(listOf("seek", "90.0", "absolute"), socket.commands.single { it.first() == "seek" })
        assertEquals(1, runs("mpv").size)
        assertTrue(said.toString(), said.any { "mpv took the seek to 90000ms" in it })
    }

    private fun slowSeek(placeAfter: String): (List<String>) -> String = { words ->
        when {
            words.first() == "seek" -> {
                Thread.sleep(SLOWER_THAN_THE_ANSWER_WINDOW_MS)
                success()
            }
            words.last() == "time-pos" -> success(placeAfter)
            else -> success("true")
        }
    }

    @Test
    fun `a seek mpv is slow to answer but takes is not restarted, since a timeout is not a refusal`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        val socket = listening(slowSeek(placeAfter = "90.2"))

        p.seek(90_000)

        assertEquals(1, runs("mpv").size)
        assertTrue("mpv was asked to seek: ${socket.commands}", socket.commands.any { it.first() == "seek" })
        assertTrue(said.toString(), said.any { "no answer to the seek to 90000ms in time" in it && "near=true" in it })
        assertFalse(said.toString(), said.any { "started again from there" in it })
    }

    @Test
    fun `a seek that times out with the place nowhere near the target is started again from there`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        listening(slowSeek(placeAfter = "10.0"))

        p.seek(90_000)

        waitForRuns("mpv", 2)
        assertTrue(runs("mpv").last().toString(), "--start=90.0" in runs("mpv").last())
        assertTrue(said.toString(), said.any { "place never came near 90000ms" in it })
    }

    @Test
    fun `a seek mpv never answers at all, place included, is started again from there`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        listening {
            Thread.sleep(SLOWER_THAN_THE_ANSWER_WINDOW_MS)
            success()
        }

        p.seek(90_000)

        waitForRuns("mpv", 2)
        assertTrue(said.toString(), said.any { "place=no answer" in it })
    }

    @Test
    fun `an unprocessed item started part way reports where mpv is, without adding the start a second time`() {
        val p = mpv()
        p.play(request(startAtMs = 12_500))
        waitForRuns("mpv", 1)
        listening { words -> if (words.last() == "time-pos") success("12.5") else success() }

        assertEquals(12_500L, p.positionMs)
    }

    @Test
    fun `a volume or pause mpv refuses is logged, not silent`() {
        val p = mpv()
        p.play(request())
        waitForRuns("mpv", 1)
        listening { """{"request_id":0,"error":"property unavailable"}""" }

        p.volume(30)
        p.pause(true)

        assertTrue(said.toString(), said.any { "did not take volume=30" in it && "property unavailable" in it })
        assertTrue(said.toString(), said.any { "did not take pause=true" in it })
    }

    @Test
    fun `a seek with nothing playing says so`() {
        val p = mpv()

        p.seek(5_000)

        assertTrue(said.toString(), said.any { "seek to 5000ms ignored" in it })
    }

    private companion object {
        const val SLOWER_THAN_THE_ANSWER_WINDOW_MS = 700L
        const val WAIT_TICKS = 200
        const val TICK_MS = 50L
    }
}
