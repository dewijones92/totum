package com.dewijones92.totum.playback.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class CastSourceUnreachableTest {

    private val port = ServerSocket(0).use { it.localPort }
    private val closedPort = ServerSocket(0).use { it.localPort }
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv()
    private val origins = mutableListOf<RangeOrigin>()
    private var engine: () -> AudioEngine = { FakeAudioEngine() }
    private val server by lazy {
        CastStreamServer(
            engines = { engine() },
            skipSilence = { false },
            host = host,
            tvs = tv,
            tools = null,
            port = port,
        )
    }

    @After
    fun tidy() {
        server.stopAll()
        origins.forEach { it.close() }
    }

    private fun get(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))

    private fun asked(item: CastItem): Pair<Int, ByteArray> = get(server.urlFor(item)!!)

    @Test
    fun `a picture source that refuses the connection is a problem the TV is told about, not a quiet sound only`() {
        val (status, _) = asked(CastItem("film", "http://127.0.0.1:$closedPort/film.mp4", durationMs = 4_000))

        assertEquals("the TV is not handed a manifest for a source nobody can read", 502, status)
        val told = tv.unreachable.single()
        assertEquals("film", told.first)
        assertTrue(told.second, told.second.contains("127.0.0.1:$closedPort"))
        assertTrue(told.second, told.second.contains("could not be reached"))
        assertTrue(told.second, told.second.contains("the connection was refused"))
    }

    @Test
    fun `asking again for the manifest does not tell the TV twice, nor wait for another connection`() {
        val url = server.urlFor(CastItem("film", "http://127.0.0.1:$closedPort/film.mp4", durationMs = 4_000))!!

        repeat(3) { assertEquals(502, get(url).first) }

        assertEquals(1, tv.unreachable.size)
    }

    @Test
    fun `a source that answers is never called unreachable, even if it has nothing to give`() {
        val origin = RangeOrigin(emptyMap()).also { origins += it }

        val (status, manifest) = asked(CastItem("film", origin.url("missing.mp4"), durationMs = 4_000))

        assertEquals(200, status)
        assertTrue(String(manifest), String(manifest).contains("contentType=\"audio\""))
        assertTrue(tv.unreachable.toString(), tv.unreachable.isEmpty())
    }

    @Test
    fun `a picture that cannot be reached while the sound comes from elsewhere keeps the sound`() {
        val origin = RangeOrigin(emptyMap()).also { origins += it }

        val (status, _) = asked(
            CastItem(
                "film",
                "http://127.0.0.1:$closedPort/film.mp4",
                separateAudioUrl = origin.url("sound.m4a"),
                durationMs = 4_000,
            ),
        )

        assertEquals(200, status)
        assertTrue(tv.unreachable.toString(), tv.unreachable.isEmpty())
    }

    @Test
    fun `an input the sound engine cannot open is told at once, not after three tries`() {
        engine = {
            object : AudioEngine by FakeAudioEngine() {
                override fun transcode(plan: TranscodePlan, sink: TranscodeSink) {
                    throw SourceUnreachable("192.0.2.7:8799", "ffmpeg could not open it: Connection timed out")
                }
            }
        }
        val url = server.urlFor(CastItem("talk", "https://example.com/talk.mp3", listening = true))!!
        val base = url.substringBeforeLast('/')

        val (status, _) = get("$base/audio/0.m4s")

        assertEquals(502, status)
        val told = tv.unreachable.single()
        assertEquals("talk", told.first)
        assertTrue(told.second, told.second.contains("192.0.2.7:8799"))
        assertTrue(told.second, told.second.contains("Connection timed out"))
    }

    @Test
    fun `a sound failure that is not about reaching the source still takes three to be told`() {
        engine = {
            object : AudioEngine by FakeAudioEngine() {
                override fun transcode(plan: TranscodePlan, sink: TranscodeSink) {
                    throw IOException("no encoder output")
                }
            }
        }
        val url = server.urlFor(CastItem("talk", "https://example.com/talk.mp3", listening = true))!!
        val base = url.substringBeforeLast('/')

        get("$base/audio/0.m4s")

        assertTrue(tv.unreachable.toString(), tv.unreachable.isEmpty())
        assertTrue(tv.failures.toString(), tv.failures.isEmpty())
    }

    @Test
    fun `only a failure to connect is unreachable, a slow or unhelpful answer is not`() {
        fun reach(e: Throwable) = SourceReach.unreachable("https://media.example.com:8443/a.mp4?key=SECRET", e)

        assertEquals(
            "the connection was refused",
            reach(ConnectException("Connection refused"))!!.how,
        )
        assertEquals(
            "the connection timed out after ${SourceReach.CONNECT_TIMEOUT_SECONDS}s",
            reach(SocketTimeoutException("Connect timed out"))!!.how,
        )
        assertEquals("the host name was not found", reach(UnknownHostException("media.example.com"))!!.how)
        assertEquals("the network is unreachable", reach(ConnectException("Network is unreachable"))!!.how)
        assertNull("slow but reachable", reach(SocketTimeoutException("Read timed out")))
        assertNull("it answered", reach(IOException("source answered 404 for bytes 0-100")))
        assertNull(reach(IOException("outer", SocketTimeoutException("Read timed out"))))
        assertEquals(
            "the connection was refused",
            reach(IOException("outer", ConnectException("Connection refused")))!!.how,
        )
    }

    @Test
    fun `the reason names the host and port, never the rest of the address`() {
        val why = SourceReach.unreachable(
            "https://media.example.com:8443/a.mp4?api_key=SECRET",
            ConnectException("Connection refused"),
        )!!.reason

        assertTrue(why, why.contains("media.example.com:8443"))
        assertTrue(why, !why.contains("SECRET") && !why.contains("a.mp4"))
        assertEquals(
            "media.example.com",
            SourceReach.unreachable("https://media.example.com/a.mp4", ConnectException("refused"))!!.hostPort,
        )
    }
}
