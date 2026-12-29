package com.dewijones92.totum.playback.cast

import java.nio.ByteBuffer

/**
 * Old TV pictures were taken in two halves, every other line of them a fiftieth of a second later. Shown as one
 * picture, all that moves has the edge of a comb.
 */
public object Mpeg2Fields {

    /** Whether the picture in this packet says that it was taken so. */
    public fun areIn(packet: ByteBuffer, size: Int): Boolean =
        extensionIn(packet, size)?.let { packet.whole(it + LAST) and TOP_BIT == 0 } == true

    /** Whether the picture stays up for three halves and not two, which makes 30 pictures a second out of 24. */
    public fun areThreeIn(packet: ByteBuffer, size: Int): Boolean =
        extensionIn(packet, size)?.let { packet.whole(it + LAST - 1) and ONCE_MORE != 0 } == true

    private fun extensionIn(packet: ByteBuffer, size: Int): Int? =
        (0..minOf(size, HEADERS) - EXTENSION).firstOrNull { isExtension(packet, it) }

    private fun isExtension(packet: ByteBuffer, at: Int): Boolean =
        packet.whole(at) == 0 && packet.whole(at + 1) == 0 && packet.whole(at + 2) == 1 &&
            packet.whole(at + CODE) == EXTENSION_CODE && packet.whole(at + CODE + 1) ushr HALF_BYTE == OF_A_PICTURE

    private fun ByteBuffer.whole(at: Int) = get(at).toInt() and BYTE

    private const val HEADERS = 1_024
    private const val EXTENSION = 9
    private const val CODE = 3
    private const val LAST = 8
    private const val EXTENSION_CODE = 0xB5
    private const val OF_A_PICTURE = 8
    private const val HALF_BYTE = 4
    private const val TOP_BIT = 0x80
    private const val ONCE_MORE = 0x02
    private const val BYTE = 0xFF
}
