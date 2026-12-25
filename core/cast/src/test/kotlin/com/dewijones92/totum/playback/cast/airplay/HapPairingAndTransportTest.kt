package com.dewijones92.totum.playback.cast.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HapPairingAndTransportTest {

    @Test
    fun `full HAP pair-setup M1-M6 and pair-verify M1-M4 with multi-frame encrypted RTSP exchange`() {
        FakeAirPlayServer(pin = "7391").use { server ->
            val credentials = AirPlayPairingSession("127.0.0.1", server.port).use { pairing ->
                pairing.begin()
                pairing.finish("7391")
            }

            assertArrayEquals(server.serverAuthPub, credentials.ltpk)
            assertArrayEquals(server.serverId, credentials.atvId)
            assertEquals(credentials, HapCredentials.parse(credentials.toWireString()))

            HapTransport("127.0.0.1", server.port).use { transport ->
                val shared = transport.pairVerify(credentials)
                assertEquals(32, shared.size)

                // Send a large (>1024 byte) encrypted payload to verify multi-frame HAP chunking.
                val bigMap = mapOf(
                    "streams" to listOf(mapOf("type" to 130)),
                    "padding" to "X".repeat(2_500),
                )
                val resp = transport.exchange(
                    method = "SETUP",
                    uri = "rtsp://127.0.0.1/1",
                    headers = mapOf("Content-Type" to AirPlayProtocol.BINARY_PLIST_MIME),
                    body = Bplist.encode(bigMap),
                )
                assertEquals(200, resp.statusCode)
                val reply = Bplist.decode(resp.body) as Map<*, *>
                val streams = reply["streams"] as List<*>
                val first = streams[0] as Map<*, *>
                assertEquals(FakeAirPlayServer.STREAM_ID.toLong(), first["streamID"])
            }
        }
    }

    @Test
    fun `a question asked just as the session closes is a lost connection, not a crash`() {
        FakeAirPlayServer(pin = "7391").use { server ->
            val transport = HapTransport("127.0.0.1", server.port)
            transport.connect()
            transport.close()

            assertThrows(IOException::class.java) { transport.exchange("POST", "/feedback") }
        }
    }

    @Test
    fun `pair-setup rejects wrong PIN cleanly`() {
        FakeAirPlayServer(pin = "4829").use { server ->
            AirPlayPairingSession("127.0.0.1", server.port).use { pairing ->
                pairing.begin()
                assertThrows(IOException::class.java) {
                    pairing.finish("0000")
                }
            }
            assertTrue(server.pairedClients.isEmpty())
        }
    }
}
