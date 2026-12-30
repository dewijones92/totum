package com.dewijones92.totum.playback.cast

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** How a decoder lays its sound out, beside the usual 16 bits. */
@Suppress("MagicNumber")
public enum class PcmKind(internal val bytes: Int) { BITS_8(1), BITS_16(2), BITS_24(3), BITS_32(4), FLOAT(4) }

public object PcmTo16Bit {

    public fun of(pcm: ByteBuffer, kind: PcmKind): ByteBuffer {
        if (kind == PcmKind.BITS_16) return pcm
        val from = pcm.slice().order(ByteOrder.nativeOrder())
        val count = from.remaining() / kind.bytes
        val to = ByteBuffer.allocateDirect(count * PcmKind.BITS_16.bytes).order(ByteOrder.nativeOrder())
        repeat(count) { n -> to.putShort(sample(from, n * kind.bytes, kind)) }
        return to.apply { flip() }
    }

    private fun sample(from: ByteBuffer, at: Int, kind: PcmKind): Short = when (kind) {
        PcmKind.BITS_8 -> ((from.get(at).toInt() and BYTE) - MIDDLE_OF_8 shl BYTE_BITS).toShort()
        PcmKind.BITS_16 -> from.getShort(at)
        PcmKind.BITS_24 -> from.getShort(at + if (from.order() == ByteOrder.LITTLE_ENDIAN) 1 else 0)
        PcmKind.BITS_32 -> (from.getInt(at) shr TOP_HALF).toShort()
        PcmKind.FLOAT -> (from.getFloat(at).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }

    private const val BYTE = 0xFF
    private const val MIDDLE_OF_8 = 128
    private const val BYTE_BITS = 8
    private const val TOP_HALF = 16
}
