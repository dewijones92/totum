package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class Mpeg2FieldsTest {

    private val header = byteArrayOf(0, 0, 1, 0, 0, 0xF, 0xFF.toByte(), 0xF8.toByte())

    /** The last byte begins with whether the whole picture is of one moment. */
    private fun picture(ofOneMoment: Boolean, isLonger: Boolean = false) = header +
        byteArrayOf(0, 0, 1, 0xB5.toByte(), 0x8F.toByte(), 0xFF.toByte(), 0xF3.toByte()) +
        byteArrayOf(if (isLonger) 0x82.toByte() else 0x80.toByte()) +
        byteArrayOf(if (ofOneMoment) 0x80.toByte() else 0)

    private fun areIn(bytes: ByteArray) = Mpeg2Fields.areIn(ByteBuffer.wrap(bytes), bytes.size)

    @Test
    fun `a picture says whether it was taken in two halves`() {
        assertTrue(areIn(picture(ofOneMoment = false)))
        assertFalse(areIn(picture(ofOneMoment = true)))
    }

    @Test
    fun `a picture says whether it stays up for three halves`() {
        fun areThree(bytes: ByteArray) = Mpeg2Fields.areThreeIn(ByteBuffer.wrap(bytes), bytes.size)

        assertTrue(areThree(picture(ofOneMoment = true, isLonger = true)))
        assertFalse(areThree(picture(ofOneMoment = true)))
        assertFalse(areThree(header))
    }

    @Test
    fun `the same is not read out of what describes the whole film`() {
        val film = byteArrayOf(0, 0, 1, 0xB5.toByte(), 0x14, 0, 0, 0, 0)

        assertFalse(areIn(film + picture(ofOneMoment = true)))
        assertTrue(areIn(film + picture(ofOneMoment = false)))
    }

    @Test
    fun `an older film or a piece that broke off says nothing`() {
        assertFalse(areIn(header))
        assertFalse(areIn(ByteArray(0)))
        assertFalse(areIn(picture(ofOneMoment = false).copyOf(16)))
    }
}
