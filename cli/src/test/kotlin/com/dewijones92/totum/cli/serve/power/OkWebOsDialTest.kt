package com.dewijones92.totum.cli.serve.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket

class OkWebOsDialTest {

    private fun whyNot(open: () -> WebOsLine): String {
        val failure = runCatching { open().close() }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
        return failure!!.message.orEmpty()
    }

    @Test
    fun `a TV that finishes TLS and then says nothing is given up on in time, and the reason says how far it got`() {
        SilentAfterTls().use { mute ->
            val dial = OkWebOsDial(listOf(mute.url), connectMs = 2_000, patientMs = 3_000)

            assertEquals(
                "could not connect (${mute.url}: no answer within 2000ms, its certificate came and nothing after it)",
                whyNot { dial.open(null) },
            )
            assertEquals(
                "could not connect (${mute.url}: no answer within 3000ms, its certificate came and nothing after it)",
                whyNot { dial.openPatiently(null) },
            )
        }
    }

    @Test
    fun `a TV that takes the connection and does not even start TLS is told apart`() {
        ServerSocket(0).use { deaf ->
            val url = "wss://127.0.0.1:${deaf.localPort}"
            val said = whyNot { OkWebOsDial(listOf(url), connectMs = 1_000).open(null) }

            assertTrue(said, "not even its certificate came" in said || "timed out" in said.lowercase())
        }
    }
}
