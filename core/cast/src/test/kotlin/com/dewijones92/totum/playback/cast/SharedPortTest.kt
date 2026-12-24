package com.dewijones92.totum.playback.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files

class SharedPortTest {

    private class PortAwareHost : CastHostPort {
        override val vpnInTheWay = false
        override fun baseUrl(port: Int): String = "http://127.0.0.1:$port"
        override fun hold(active: Boolean) = Unit
    }

    private val taken = ServerSocket(0)
    private val dir = Files.createTempDirectory("shared-port").toFile()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = PortAwareHost(),
        tvs = FakeCastTv(),
        tools = null,
        port = taken.localPort,
        sharesFrom = listOf(dir),
    )

    @After
    fun tidy() {
        server.stopAll()
        taken.close()
    }

    @Test
    fun `a picture is shared at the port the server really bound when the preferred port was busy`() {
        val file = File(dir, "holiday.jpg").apply { writeBytes(ByteArray(32) { it.toByte() }) }

        val url = server.sharePicture(file)!!

        val bound = server.start()
        assertNotEquals("the preferred port was held by someone else", taken.localPort, bound)
        assertTrue("$url should carry port $bound", url.startsWith("http://127.0.0.1:$bound/p/"))
        val connection = URL(url).openConnection() as HttpURLConnection
        assertEquals(200, connection.responseCode)
        assertEquals(file.readBytes().toList(), connection.inputStream.use { it.readBytes() }.toList())
    }

    @Test
    fun `the screen page is advertised at the bound port too`() {
        val address = server.serveScreens()!!

        assertEquals("http://127.0.0.1:${server.start()}", address)
    }
}
