package com.dewijones92.totum.extractors

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import com.dewijones92.totum.common.Diag

/**
 * A DVD puts four bytes of its own before each piece of Dolby sound: the number of the track, how many frames begin in
 * the piece, and where the first one does. Media3 1.11.1 leaves them in the sound, and takes all tracks and subtitles
 * for one sound. Here the four become a part of the header, which is skipped, and only the first Dolby track is given.
 *
 * By its source, Media3 1.12 skips the four bytes, but still mixes the tracks: `ADvdsDolbyArrivesWholeTest` tells.
 */
@UnstableApi
internal class DvdDolby(inner: Extractor) : DelegatingExtractor(inner) {
    private var form: Form = Form.Unknown

    private sealed interface Form {
        data object Unknown : Form

        /** As some recorders write it: a piece begins with a frame and not with four bytes. */
        data object Bare : Form

        data class Dvd(val track: Int) : Form
    }

    override fun init(output: ExtractorOutput) {
        form = Form.Unknown
        super.init(output)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        super.read(OnePacket(input), seekPosition)

    /** `PsExtractor` peeks at the four bytes that say what a packet is, and then reads the whole of it at once. */
    private inner class OnePacket(private val source: ExtractorInput) : ExtractorInput by source {
        private var hasFourBytes = false

        override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (!source.peekFully(target, offset, length, allowEndOfInput)) return false
            if (length == START.size && START.indices.all { target[offset + it] == START[it] }) {
                val piece = nextPiece()
                source.resetPeekPosition()
                source.advancePeekPosition(length)
                hasFourBytes = piece != null && isKept(piece)
                if (piece != null && isOfAnother(piece)) target[offset + length - 1] = PADDING
            }
            return true
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int) {
            source.readFully(target, offset, length)
            if (hasFourBytes) target[offset + HEADER_LENGTH_AT] = (target[offset + HEADER_LENGTH_AT] + OWN).toByte()
        }

        private fun peeked(count: Int) = ByteArray(count).also { source.peekFully(it, 0, count) }

        /** What the packet begins with, or null for one too small to have the four bytes and any sound. */
        private fun nextPiece(): Piece? {
            val head = peeked(HEADER_LENGTH_AT + 1 - START.size)
            val header = head.last().toInt() and BYTE
            val size = head.twoAt(0) - (HEADER_LENGTH_AT + 1 - LENGTH_ENDS_AT) - header
            if (size <= OWN || header + OWN > LONGEST_HEADER) return null
            source.advancePeekPosition(header)
            val own = peeked(OWN)
            val first = own.twoAt(2)
            val left = size - OWN - (first - 1)
            val isThere = first > 0 && left > 0 && run {
                source.advancePeekPosition(first - 1)
                peeked(minOf(SYNC.size, left)).isSync()
            }
            return Piece(own[0].toInt() and BYTE, own.isSync(), first == 0, isThere)
        }
    }

    /** [track] is only that when the stream is of a DVD. */
    private class Piece(
        val track: Int,
        val isAFrame: Boolean,
        val hasNoStart: Boolean,
        val firstIsThere: Boolean,
    )

    private fun isKept(piece: Piece): Boolean {
        if (form == Form.Unknown) form = formOf(piece)
        return (form as? Form.Dvd)?.track == piece.track && (piece.hasNoStart || piece.firstIsThere)
    }

    private fun isOfAnother(piece: Piece) = (form as? Form.Dvd)?.let { it.track != piece.track } == true

    private fun formOf(piece: Piece): Form = when {
        piece.isAFrame -> Form.Bare
        piece.track in DOLBY && piece.firstIsThere -> Form.Dvd(piece.track)
        else -> Form.Unknown
    }.also {
        if (it is Form.Dvd) {
            Diag.log("dvd", "dewidebug Dolby as on a DVD: track ${it.track - DOLBY.first + 1} is given, no other")
        }
    }

    private companion object {
        /** A packet of the first private stream, which has the Dolby sound. */
        val START = byteArrayOf(0, 0, 1, 0xBD.toByte())
        const val PADDING = 0xBE.toByte()
        val SYNC = byteArrayOf(0x0B, 0x77)
        val DOLBY = 0x80..0x87

        /** How many bytes a DVD puts before the sound. */
        const val OWN = 4
        const val LENGTH_ENDS_AT = 6
        const val HEADER_LENGTH_AT = 8

        /** What `PsExtractor` has room for. */
        const val LONGEST_HEADER = 64
        const val BYTE = 0xFF

        fun ByteArray.twoAt(at: Int) = (this[at].toInt() and BYTE shl Byte.SIZE_BITS) or (this[at + 1].toInt() and BYTE)
        fun ByteArray.isSync() = SYNC.indices.all { it >= size || this[it] == SYNC[it] }
    }
}
