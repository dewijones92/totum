package com.dewijones92.totum.playback.cast.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class Tlv8Test {

    @Test
    fun `encodes and decodes simple tags and empty values`() {
        val wire = Tlv8.encode(
            listOf(
                Tlv8.TAG_METHOD to byteArrayOf(0x00),
                Tlv8.TAG_STATE to byteArrayOf(0x01),
                Tlv8.TAG_IDENTIFIER to ByteArray(0),
            ),
        )

        val parsed = Tlv8.decode(wire)
        assertArrayEquals(byteArrayOf(0x00), parsed[Tlv8.TAG_METHOD])
        assertArrayEquals(byteArrayOf(0x01), parsed[Tlv8.TAG_STATE])
        assertArrayEquals(ByteArray(0), parsed[Tlv8.TAG_IDENTIFIER])
    }

    @Test
    fun `splits values longer than 255 bytes into consecutive chunks and reassembles on decode`() {
        val bigPublicKey = ByteArray(384) { (it * 7 and 0xFF).toByte() }
        val wire = Tlv8.encode(
            listOf(
                Tlv8.TAG_STATE to byteArrayOf(0x03),
                Tlv8.TAG_PUBLIC_KEY to bigPublicKey,
                Tlv8.TAG_PROOF to ByteArray(64) { 0x5A },
            ),
        )

        // 3 bytes for STATE + (2+255) + (2+129) for PUBLIC_KEY + (2+64) for PROOF = 457 bytes.
        assertEquals(3 + 257 + 131 + 66, wire.size)
        assertEquals(Tlv8.TAG_PUBLIC_KEY, wire[3].toInt() and 0xFF)
        assertEquals(255, wire[4].toInt() and 0xFF)
        assertEquals(Tlv8.TAG_PUBLIC_KEY, wire[3 + 257].toInt() and 0xFF)
        assertEquals(129, wire[3 + 258].toInt() and 0xFF)

        val decoded = Tlv8.decode(wire)
        assertArrayEquals(byteArrayOf(0x03), decoded[Tlv8.TAG_STATE])
        assertArrayEquals(bigPublicKey, decoded[Tlv8.TAG_PUBLIC_KEY])
        assertArrayEquals(ByteArray(64) { 0x5A }, decoded[Tlv8.TAG_PROOF])
    }

    @Test
    fun `rejects truncated TLV streams`() {
        assertThrows(IOException::class.java) { Tlv8.decode(byteArrayOf(0x06)) }
        assertThrows(IOException::class.java) { Tlv8.decode(byteArrayOf(0x06, 0x05, 0x01, 0x02)) }
    }
}
