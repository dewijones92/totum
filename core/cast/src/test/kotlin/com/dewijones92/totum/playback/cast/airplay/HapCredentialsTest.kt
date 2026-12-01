package com.dewijones92.totum.playback.cast.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HapCredentialsTest {

    @Test
    fun `round-trips pyatv 4-part hex wire format and never leaks keys in toString`() {
        val creds = HapCredentials(
            ltpk = ByteArray(32) { 0xAB.toByte() },
            ltsk = ByteArray(32) { 0xCD.toByte() },
            atvId = "AA:BB:CC:DD:EE:FF".toByteArray(Charsets.US_ASCII),
            clientId = "AABBCCDD-EEFF-CAFE-BABE-AABBCCDDEEFF".toByteArray(Charsets.US_ASCII),
        )

        val wire = creds.toWireString()
        assertEquals(4, wire.split(':').size)
        val parsed = HapCredentials.parse(wire)
        assertEquals(creds, parsed)
        assertEquals(creds.hashCode(), parsed.hashCode())

        val printable = creds.toString()
        assertFalse(printable.contains("abab"))
        assertFalse(printable.contains("cdcd"))
        assertFalse(printable.contains("AABBCCDD"))
    }

    @Test
    fun `parse rejects malformed credential strings`() {
        assertNull(HapCredentials.parse(""))
        assertNull(HapCredentials.parse("ab:cd:ef"))
        assertNull(HapCredentials.parse("ab:cd:ef:01")) // ltpk/ltsk too short
        assertNull(HapCredentials.parse("${"zz".repeat(32)}:${"cd".repeat(32)}:01:02"))
        assertNull(HapCredentials.parse("${"ab".repeat(32)}:${"cd".repeat(32)}:abc:02")) // odd length
    }
}
