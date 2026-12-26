package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CastSeekFromCacheTest {

    private val fixtures = CastFixtures()
    private val port = TestPorts.free()
    private val cacheDir = Files.createTempDirectory("audio-cache").toFile()
    private val control = FakeCastControl()
    private val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var before: Diag.Sink? = null
    private val film: File = fixtures.tone("film.wav", FILM_SECONDS)

    @Before
    fun listen() {
        before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun stopListening() {
        Diag.sink = before ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun streams(cache: SegmentCache?) = PiStreams(
        ProcessedSound(weights = { null }),
        "http://pi:$port",
        port,
        audioCache = cache,
    )

    private fun played(streams: PiStreams): Pair<ChromecastPlayer, String> {
        val player = ChromecastPlayer("LG TV", control, streams)
        val cast = CastItem("film1", film.path, listening = true, durationMs = FILM_SECONDS * 1_000L)
        player.play(PlayRequest(cast.uri, "10.0.0.5", SoundSettings(), 0, picture = false, title = "Film", cast = cast))
        val base = control.loads.last().url.replace(
            "http://pi:$port",
            "http://127.0.0.1:$port"
        ).substringBeforeLast('/')
        return player to base
    }

    private fun keptSegments(): Int = cacheDir.walk().count { it.extension == "m4s" }

    private fun timedFetch(url: String): Long {
        val started = System.nanoTime()
        val got = fetch(url)
        assertEquals(url, 200, got.status)
        assertEquals("moof", String(got.body, 4, 4))
        return (System.nanoTime() - started) / NANOS_PER_MILLI
    }

    @Test
    fun `with the cache the whole film is kept once, then a skip forward or back is served from the cache`() {
        val streams = streams(SegmentCache(cacheDir, keepFreeBytes = 0))
        val (player, base) = played(streams)
        try {
            timedFetch("$base/audio/0.m4s")
            val until = System.currentTimeMillis() + WAIT_MS
            while (keptSegments() < SEGMENTS && System.currentTimeMillis() < until) Thread.sleep(50)
            assertTrue("kept ${keptSegments()} of $SEGMENTS", keptSegments() >= SEGMENTS)

            val forward = timedFetch("$base/audio/${SKIP_SEGMENTS + 40}.m4s")
            val back = timedFetch("$base/audio/${SKIP_SEGMENTS}.m4s")

            println("SEEKCACHE with cache: skip forward ${forward}ms, skip back ${back}ms")
            val served = lines.toList().filter { "seek served" in it }
            assertEquals(served.toString(), 2, served.size)
            assertTrue(served.toString(), served.all { "audio from cache" in it })
        } finally {
            player.stop()
            streams.release("film1")
        }
        assertEquals("the keep goes with the item", 0, keptSegments())
    }

    @Test
    fun `without the cache the same skip is a fresh run`() {
        val streams = streams(null)
        val (player, base) = played(streams)
        try {
            timedFetch("$base/audio/0.m4s")
            Thread.sleep(500)

            val forward = timedFetch("$base/audio/${SKIP_SEGMENTS + 40}.m4s")

            println("SEEKCACHE without cache: skip forward ${forward}ms")
            val served = lines.toList().filter { "seek served" in it }
            assertTrue(served.toString(), served.single().contains("fresh run"))
        } finally {
            player.stop()
            streams.release("film1")
        }
    }

    private companion object {
        const val FILM_SECONDS = 240
        const val SEGMENTS = 59
        const val SKIP_SEGMENTS = 7
        const val WAIT_MS = 60_000L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
