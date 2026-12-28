package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

class TvRendererTellsTest {
    private val tv = TvAmongOtherApps(FRIEND)
    private val friend = AnotherDevice(FRIEND, tv)
    private val told = CopyOnWriteArrayList<HttpRequest>()
    private val listener = CastHttpServer(
        handle = {
            told += it
            HttpReply.Bytes(200, "text/plain", ByteArray(0))
        },
        address = InetAddress.getByName(FRIEND),
        mostBody = 64 * 1024,
    )
    private val listens = listener.start(0)

    @After
    fun close() {
        tv.close()
        listener.stop()
    }

    private fun subscribe(
        at: String = "http://$FRIEND:$listens/told",
        service: String = "AVTransport",
        by: AnotherDevice = friend,
    ) = by.ask(
        "SUBSCRIBE",
        "/$service/events",
        mapOf("CALLBACK" to "<$at>", "NT" to "upnp:event", "TIMEOUT" to "Second-300"),
    )

    private fun lastTold() = told.last().body!!.toString(Charsets.UTF_8)

    @Test
    fun `a listener is told how it is, and then each change, counted`() {
        val answer = subscribe()
        assertEquals(200, answer.status)
        assertEquals("Second-300", answer.headers["timeout"])

        eventually("the first event") { told.size == 1 }
        val first = told.single()
        assertEquals("NOTIFY" to "/told", first.method to first.path)
        assertEquals("0" to answer.headers["sid"], first.header("seq") to first.header("sid"))
        assertTrue(lastTold(), "NO_MEDIA_PRESENT" in lastTold())

        friend.plays()
        eventually("it hears that it plays") { "PLAYING" in lastTold() }
        assertTrue(lastTold(), "film.mp4" in lastTold())
        assertEquals("${told.size - 1}", told.last().header("seq"))
    }

    @Test
    fun `another listener hears that something plays, but not what`() {
        val stranger = AnotherDevice("127.0.0.3", tv)
        val theirs = CopyOnWriteArrayList<String>()
        val server = CastHttpServer(
            handle = {
                theirs += it.body!!.toString(Charsets.UTF_8)
                HttpReply.Bytes(200, "text/plain", ByteArray(0))
            },
            address = InetAddress.getByName(stranger.address),
            mostBody = 64 * 1024,
        )
        try {
            assertEquals(200, subscribe("http://${stranger.address}:${server.start(0)}/", by = stranger).status)
            friend.plays()

            eventually("it hears that it plays") { theirs.lastOrNull().orEmpty().contains("PLAYING") }
            assertFalse("$theirs", theirs.any { "film" in it })
        } finally {
            server.stop()
        }
    }

    @Test
    fun `it calls nobody but the one who asked`() {
        listOf("http://127.0.0.9:$listens/", "https://$FRIEND/", "http://printer.example/", "nonsense").forEach {
            assertEquals(it, 412, subscribe(it).status)
        }
    }

    @Test
    fun `there is room for a few listeners from each device`() {
        repeat(RendererEvents.MOST_FROM_ONE) { assertEquals(200, subscribe().status) }

        assertEquals(503, subscribe().status)
    }

    @Test
    fun `a listener stays by asking again, ends by saying so, and is nobody else's to end`() {
        val sid = mapOf("SID" to subscribe().headers.getValue("sid"))
        val path = "/AVTransport/events"
        val stranger = AnotherDevice("127.0.0.3", tv)

        assertEquals(200, friend.ask("SUBSCRIBE", path, sid).status)
        assertEquals(412, stranger.ask("SUBSCRIBE", path, sid).status)
        assertEquals(412, stranger.ask("UNSUBSCRIBE", path, sid).status)
        assertEquals(200, friend.ask("UNSUBSCRIBE", path, sid).status)
        assertEquals(412, friend.ask("SUBSCRIBE", path, sid).status)
    }

    @Test
    fun `a listener that does not ask again is forgotten`() {
        val sid = mapOf("SID" to subscribe().headers.getValue("sid"))

        tv.later(301_000)

        assertEquals(412, friend.ask("SUBSCRIBE", "/AVTransport/events", sid).status)
    }

    @Test
    fun `the volume is told too`() {
        subscribe(service = "RenderingControl")
        eventually("the volume as it is") { told.isNotEmpty() && "&quot;30&quot;" in lastTold() }

        friend.rendering("SetVolume", "DesiredVolume" to "55")

        eventually("the new one") { "&quot;55&quot;" in lastTold() }
    }

    @Test
    fun `the volume is told too when it is changed at the TV itself`() {
        subscribe(service = "RenderingControl")
        eventually("the volume as it is") { told.isNotEmpty() && "&quot;30&quot;" in lastTold() }
        tv.later(0)

        tv.player.volume(70)
        tv.later(0)

        eventually("the new one") { "&quot;70&quot;" in lastTold() }
    }

    private companion object {
        const val FRIEND = "127.0.0.2"
    }
}
