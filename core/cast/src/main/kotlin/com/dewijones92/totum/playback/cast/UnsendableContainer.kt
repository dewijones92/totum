@file:Suppress("MagicNumber")

package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.Sounds

internal class UnsendableContainer(val name: String, val hasPicture: Boolean, val sound: String? = null) {

    companion object {
        fun of(head: ByteArray): UnsendableContainer? = when {
            head.has(FLV, at = 0) -> UnsendableContainer("FLV", head.u8(4) and FLV_HAS_VIDEO != 0)
            head.has(RIFF, at = 0) && head.has(AVI, at = 8) -> UnsendableContainer("AVI", aviHasVideo(head))
            head.has(ASF, at = 0) -> UnsendableContainer("WMV", head.holds(ASF_VIDEO_STREAM))
            head.has(PROGRAM_STREAM, at = 0) ->
                UnsendableContainer("MPEG-PS", VIDEO_STREAM_IDS.any { head.holds(START_CODE + it.toByte()) })
            isPackets(head, TS_PACKET, lead = 0) -> transport("MPEG-TS", head, TS_PACKET, lead = 0)
            isPackets(head, M2TS_PACKET, M2TS_LEAD) -> transport("M2TS", head, M2TS_PACKET, M2TS_LEAD)
            else -> null
        }

        private fun aviHasVideo(head: ByteArray): Boolean =
            head.indices.any { head.has(AVI_STREAM_HEADER, it) && head.has(AVI_VIDEO, it + 8) }

        private fun transport(name: String, head: ByteArray, packet: Int, lead: Int): UnsendableContainer {
            val streams = (lead..head.size - TS_PACKET step packet).firstNotNullOfOrNull { streamTypesAt(head, it) }
            return UnsendableContainer(
                name,
                hasPicture = streams?.any { it in TS_VIDEO_TYPES } ?: true,
                sound = streams?.firstNotNullOfOrNull(Sounds::ofTransport),
            )
        }

        private fun isPackets(head: ByteArray, packet: Int, lead: Int): Boolean =
            head.size >= packet * PACKETS_TO_BE_SURE &&
                (0 until PACKETS_TO_BE_SURE).all { head.u8(lead + it * packet) == TS_SYNC }

        private fun streamTypesAt(head: ByteArray, packet: Int): List<Int>? {
            val end = packet + TS_PACKET
            val startsATable = head.u8(packet + 1) and 0x40 != 0
            val adaptation = if (head.u8(packet + 3) and 0x20 != 0) 1 + head.u8(packet + 4) else 0
            val pointer = packet + 4 + adaptation
            val table = pointer + 1 + head.u8(pointer)
            if (!startsATable || table + PMT_FIXED > end || head.u8(table) != PMT_TABLE) return null
            val last = minOf(end, table + 3 + head.u12(table + 1) - CRC)
            var at = table + PMT_FIXED + head.u12(table + 10)
            val types = mutableListOf<Int>()
            while (at + PMT_STREAM <= last) {
                types += head.u8(at)
                at += PMT_STREAM + head.u12(at + 3)
            }
            return types.takeIf { it.isNotEmpty() }
        }

        private fun ByteArray.u8(at: Int): Int = if (at in indices) this[at].toInt() and 0xFF else 0

        private fun ByteArray.u12(at: Int): Int = ((u8(at) and 0x0F) shl 8) or u8(at + 1)

        private fun ByteArray.has(mark: ByteArray, at: Int): Boolean =
            at + mark.size <= size && mark.indices.all { this[at + it] == mark[it] }

        private fun ByteArray.holds(mark: ByteArray): Boolean = (0..size - mark.size).any { has(mark, it) }

        private fun bytesOf(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        private val FLV = "FLV".toByteArray()
        private const val FLV_HAS_VIDEO = 1
        private val RIFF = "RIFF".toByteArray()
        private val AVI = "AVI ".toByteArray()
        private val AVI_STREAM_HEADER = "strh".toByteArray()
        private val AVI_VIDEO = "vids".toByteArray()
        private val ASF = bytesOf("3026B2758E66CF11A6D900AA0062CE6C")
        private val ASF_VIDEO_STREAM = bytesOf("C0EF19BC4D5BCF11A8FD00805F5C442B")
        private val PROGRAM_STREAM = bytesOf("000001BA")
        private val START_CODE = bytesOf("000001")
        private val VIDEO_STREAM_IDS = 0xE0..0xEF
        private const val TS_SYNC = 0x47
        private const val TS_PACKET = 188
        private const val M2TS_PACKET = 192
        private const val M2TS_LEAD = 4
        private const val PACKETS_TO_BE_SURE = 5
        private const val PMT_TABLE = 2
        private const val PMT_FIXED = 12
        private const val PMT_STREAM = 5
        private const val CRC = 4
        private val TS_VIDEO_TYPES = setOf(0x01, 0x02, 0x10, 0x1B, 0x20, 0x24, 0x33, 0x42, 0xD1, 0xEA)
    }
}
