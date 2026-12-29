package com.dewijones92.totum.extractors

import java.io.ByteArrayOutputStream

/** An `.mpg` taken apart into its packets and put together in another way, with nothing of Media3. */
object MpgBytes {
    const val DOLBY = 0xBD
    const val PADDING = 0xBE
    const val OWN = 4
    private const val PACK = 0xBA
    private const val END = 0xB9
    private const val PACK_BYTES = 14
    private const val LENGTH_ENDS_AT = 6
    private const val HEADER = 9

    class Packet(val bytes: ByteArray) {
        val code get() = bytes.at(3)
        private val from get() = HEADER + bytes.at(HEADER - 1)
        val inside get() = bytes.copyOfRange(from, bytes.size)

        fun with(inside: ByteArray): Packet {
            val made = bytes.copyOfRange(0, from) + inside
            val length = made.size - LENGTH_ENDS_AT
            made[4] = (length shr 8).toByte()
            made[5] = length.toByte()
            return Packet(made)
        }
    }

    /** With a header that has no time in it. */
    fun packet(code: Int, inside: ByteArray) =
        Packet(byteArrayOf(0, 0, 1, code.toByte(), 0, 0, 0x81.toByte(), 0, 0)).with(inside)

    fun packets(film: ByteArray): List<Packet> = buildList {
        var at = 0
        while (at < film.size) {
            val size = when (film.at(at + 3)) {
                PACK -> PACK_BYTES + (film.at(at + PACK_BYTES - 1) and 7)
                END -> film.size - at
                else -> LENGTH_ENDS_AT + (film.at(at + 4) shl 8 or film.at(at + 5))
            }
            add(Packet(film.copyOfRange(at, at + size)))
            at += size
        }
    }

    fun film(packets: List<Packet>): ByteArray =
        ByteArrayOutputStream().also { film -> packets.forEach { film.write(it.bytes) } }.toByteArray()

    /** The sound alone of a film from a DVD with one track. */
    fun dolbyOf(film: ByteArray): ByteArray =
        film(packets(film).filter { it.code == DOLBY }.map { Packet(it.inside.drop(OWN).toByteArray()) })

    /** As a recorder writes it that puts nothing before the sound. */
    fun bare(film: ByteArray): ByteArray =
        film(packets(film).map { if (it.code == DOLBY) it.with(it.inside.drop(OWN).toByteArray()) else it })

    /** The same film with a second Dolby track, and with subtitles, in the same stream. */
    fun withMore(film: ByteArray): ByteArray = film(
        packets(film).flatMap {
            if (it.code != DOLBY) return@flatMap listOf(it)
            val second = it.inside.also { inside -> inside[0]++ }
            val subtitle = ByteArray(SUBTITLE_BYTES) { at -> (at + FIRST_SUBTITLE).toByte() }
            listOf(it, it.with(second), it.with(subtitle))
        },
    )

    private const val FIRST_SUBTITLE = 0x20
    private const val SUBTITLE_BYTES = 90

    private fun ByteArray.at(index: Int) = this[index].toInt() and 0xFF
}
