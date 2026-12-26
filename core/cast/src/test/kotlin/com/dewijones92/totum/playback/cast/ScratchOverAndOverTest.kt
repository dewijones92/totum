package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue

class ScratchOverAndOverTest {
    private val dir = Files.createTempDirectory("over").toFile()
    private val said = ConcurrentLinkedQueue<String>()

    private fun once(film: File): Pair<Boolean, String> {
        said.clear()
        val port = ServerSocket(0).use { it.localPort }
        val server = CastStreamServer(
            engines = { FakeAudioEngine() },
            skipSilence = { false },
            host = FakeCastHost("http://pi:$port"),
            tvs = FakeCastTv(CastScreen("Good TV", setOf(VideoCodecFamily.HEVC, VideoCodecFamily.AVC), 2160, true)),
            tools = null,
            port = port,
        )
        val origin = RangeOrigin(mapOf("film.mp4" to film))
        try {
            val url = server.urlFor(CastItem("remote", origin.url("film.mp4"), durationMs = 6_000), CastFormat.HLS)!!
            val here = url.replace("http://pi:$port", "http://127.0.0.1:$port")
            val master = fetchFrom(here)
            val video = fetchFrom(here.substringBeforeLast('/') + "/hls-video.m3u8")
            val good = String(video.second).lines().count { it.startsWith("#EXT-X-BYTERANGE:") } == 3
            return good to "port $port, origin ${origin.port}, master ${master.first} ${master.second.size} bytes, " +
                "video ${video.first} ${video.second.size} bytes"
        } finally {
            server.stopAll()
            origin.close()
        }
    }

    @Test
    fun `over and over`() {
        val film = File(dir, "film.mp4").also {
            it.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/avc-fragmented-sidx.mp4")).readBytes())
        }
        Diag.sink = Diag.Sink { _, tag, message, error -> said += "$tag $message ${error?.stackTraceToString()?.take(900) ?: ""}" }
        val until = System.currentTimeMillis() + 240_000
        var times = 0
        var bad = 0
        var samePort = 0
        while (System.currentTimeMillis() < until && bad < 12) {
            times++
            val (good, what) = runCatching { once(film) }.getOrElse { false to "threw ${it.stackTraceToString().take(900)}" }
            if (!good) {
                bad++
                val ports = Regex("port (\\d+), origin (\\d+)").find(what)?.groupValues
                if (ports != null && ports[1] == ports[2]) samePort++
                println("=> time $times: $what\n   " + said.joinToString("\n   "))
            }
        }
        println("=> $bad bad of $times, $samePort of them with one port for both")
        assertEquals(0, bad)
    }
}
