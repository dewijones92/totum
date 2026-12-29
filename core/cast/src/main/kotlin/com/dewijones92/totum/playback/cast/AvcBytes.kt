@file:Suppress("MagicNumber")

package com.dewijones92.totum.playback.cast

import java.io.ByteArrayOutputStream

/** H.264 as an encoder gives it (start codes), made into what an MP4 holds (lengths, and the parameters apart). */
internal object AvcBytes {
    private const val SPS = 7
    private const val PPS = 8
    private const val DELIMITER = 9

    class Parameters(val sps: List<ByteArray>, val pps: List<ByteArray>) {
        val complete: Boolean get() = sps.isNotEmpty() && pps.isNotEmpty()

        private val all: List<List<Byte>> get() = (sps + pps).map(ByteArray::toList)

        fun sameAs(other: Parameters): Boolean = all == other.all
    }

    fun units(bytes: ByteArray): List<ByteArray> {
        val starts = ArrayList<Int>()
        var at = 0
        while (at + 2 < bytes.size) {
            if (bytes[at].toInt() == 0 && bytes[at + 1].toInt() == 0 && bytes[at + 2].toInt() == 1) {
                starts += at + 3
                at += 3
            } else {
                at++
            }
        }
        return starts.mapIndexed { i, from ->
            var to = starts.getOrNull(i + 1)?.minus(3) ?: bytes.size
            while (to > from && bytes[to - 1].toInt() == 0) to--
            bytes.copyOfRange(from, to)
        }.filter { it.isNotEmpty() }
    }

    fun parametersIn(units: List<ByteArray>): Parameters =
        Parameters(units.filter { kindOf(it) == SPS }, units.filter { kindOf(it) == PPS })

    /** Without the parameters, which stand in the head of the MP4, unless [ahead] names other ones. */
    fun sample(units: List<ByteArray>, ahead: Parameters? = null): ByteArray {
        val picture = units.filterNot { kindOf(it) == SPS || kindOf(it) == PPS || kindOf(it) == DELIMITER }
        return joined(ahead?.let { it.sps + it.pps }.orEmpty() + picture)
    }

    fun config(parameters: Parameters): ByteArray {
        val sps = parameters.sps.first()
        val profile = sps[1].toInt() and 0xFF
        val head = byteArrayOf(1, sps[1], sps[2], sps[3], 0xFF.toByte(), (0xE0 or parameters.sps.size).toByte())
        val body = parameters.sps.map { u16(it.size) + it } + byteArrayOf(parameters.pps.size.toByte()) +
            parameters.pps.map { u16(it.size) + it }
        // From the High profile on, the record also says: 4:2:0, 8 bits for light and for colour.
        val high = if (profile >= 100) byteArrayOf(0xFD.toByte(), 0xF8.toByte(), 0xF8.toByte(), 0) else ByteArray(0)
        return (listOf(head) + body + high).flat()
    }

    private fun joined(units: List<ByteArray>): ByteArray =
        units.flatMap { listOf(u32(it.size.toLong()), it) }.flat()

    private fun List<ByteArray>.flat(): ByteArray =
        ByteArrayOutputStream(sumOf { it.size }).also { all -> forEach { all.write(it) } }.toByteArray()

    private fun kindOf(unit: ByteArray): Int = unit[0].toInt() and 0x1F
}
