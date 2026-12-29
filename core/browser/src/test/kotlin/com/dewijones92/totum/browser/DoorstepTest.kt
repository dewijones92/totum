package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class DoorstepTest {
    private fun Doorstep.port() = checkNotNull(place).substringAfter(':').toInt()

    private fun Doorstep.says(asked: String): String = Socket("127.0.0.1", port()).use {
        it.getOutputStream().write(asked.toByteArray())
        it.getInputStream().readBytes().decodeToString()
    }

    @Test
    fun `it gives the same blank page whatever is asked, and repeats nothing of it`() {
        val doorstep = Doorstep().apply { stand() }
        val asked = listOf(
            "GET / HTTP/1.1\r\nHost: ${doorstep.place}\r\n\r\n",
            "GET /secret?word=secret HTTP/1.1\r\nHost: secret.example\r\nCookie: secret\r\n\r\n",
            "POST /secret HTTP/1.1\r\nContent-Length: 6\r\n\r\nsecret",
            "secret",
        )
        val said = asked.map { doorstep.says(it) }.toSet()
        assertEquals(1, said.size)
        val (head, body) = said.single().split("\r\n\r\n")
        assertEquals("<!doctype html>", body)
        assertTrue(head.startsWith("HTTP/1.1 200 OK") && "Content-Length: ${body.length}" in head)
    }

    @Test
    fun `when it cannot start it says so, and is tried again`() {
        val before = BrowserLog.count(Happened.DOORSTEP_FAILED)
        var tries = 0
        val doorstep = Doorstep {
            if (++tries == 1) throw IOException("made up") else ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        }
        assertEquals(null, doorstep.stand())
        assertEquals(before + 1, BrowserLog.count(Happened.DOORSTEP_FAILED))
        val place = doorstep.stand()
        assertNotNull(place)
        assertEquals("it stays where it is", place, doorstep.stand())
        assertEquals(2, tries)
    }

    @Test
    fun `connections that ask nothing do not shut it for good`() {
        val doorstep = Doorstep().apply { stand() }
        val silent = List(Doorstep.MOST_AT_ONCE * 2) { Socket("127.0.0.1", doorstep.port()) }
        try {
            assertTrue(doorstep.says("GET / HTTP/1.1\r\n\r\n").endsWith("<!doctype html>"))
        } finally {
            silent.forEach(Socket::close)
        }
    }

    @Test
    fun `when nothing can be accepted it waits a little instead of trying at full speed`() {
        val before = BrowserLog.count(Happened.DOORSTEP_FAILED)
        val broken = object : ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) {
            override fun accept(): Socket = throw IOException("no handles left, made up")
        }
        Doorstep { broken }.stand()
        Thread.sleep(LOOKS_MS)
        broken.close()
        val times = BrowserLog.count(Happened.DOORSTEP_FAILED) - before
        assertTrue("it failed $times times", times in 1..MOST_TIMES)
    }

    private companion object {
        const val LOOKS_MS = 1_200L
        const val MOST_TIMES = 5
    }
}
