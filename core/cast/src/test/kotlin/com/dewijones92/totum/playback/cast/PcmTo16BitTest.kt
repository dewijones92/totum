package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmTo16BitTest {

    private fun pcm(bytes: Int, fill: ByteBuffer.() -> Unit): ByteBuffer =
        ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder()).apply(fill).apply { flip() }

    private fun samples(from: ByteBuffer, kind: PcmKind): List<Int> {
        val to = PcmTo16Bit.of(from, kind).asShortBuffer()
        return List(to.remaining()) { to.get(it).toInt() }
    }

    private fun ByteBuffer.put24(value: Int) {
        val bytes = listOf(value, value shr 8, value shr 16).map { it.toByte() }
        (if (order() == ByteOrder.LITTLE_ENDIAN) bytes else bytes.reversed()).forEach(::put)
    }

    @Test
    fun `every layout says the same quiet, half and full sound`() {
        val eight = pcm(3) { listOf(128, 192, 0).forEach { put(it.toByte()) } }
        val twentyFour = pcm(9) { listOf(0, 0x400000, -0x800000).forEach { put24(it) } }
        val thirtyTwo = pcm(12) { listOf(0, 0x40000000, Int.MIN_VALUE).forEach { putInt(it) } }
        val float = pcm(12) { listOf(0f, 0.5f, -1f).forEach { putFloat(it) } }

        assertEquals(listOf(0, 16384, -32768), samples(eight, PcmKind.BITS_8))
        assertEquals(listOf(0, 16384, -32768), samples(twentyFour, PcmKind.BITS_24))
        assertEquals(listOf(0, 16384, -32768), samples(thirtyTwo, PcmKind.BITS_32))
        assertEquals(listOf(0, 16383, -32767), samples(float, PcmKind.FLOAT))
    }

    @Test
    fun `a float louder than full stays at full, and 16 bits are left alone`() {
        assertEquals(listOf(32767, -32767), samples(pcm(8) { putFloat(3f).putFloat(-3f) }, PcmKind.FLOAT))
        val usual = pcm(4) { putShort(5).putShort(-5) }
        assertSame(usual, PcmTo16Bit.of(usual, PcmKind.BITS_16))
    }
}
