package com.dewijones92.totum.playback

internal sealed interface MatroskaHead {
    data class TracksFirst(val tracksAt: Long) : MatroskaHead

    data class TracksLate(val clusterAt: Long, val tracksAt: Long) : MatroskaHead

    data class Unreadable(val why: String) : MatroskaHead

    companion object {
        const val WINDOW_BYTES = 64 * 1024
        const val ID_EBML = 0x1A45DFA3L
        const val ID_SEGMENT = 0x18538067L
        const val ID_SEEK_HEAD = 0x114D9B74L
        const val ID_SEEK = 0x4DBBL
        const val ID_SEEK_ID = 0x53ABL
        const val ID_SEEK_POSITION = 0x53ACL
        const val ID_CLUSTER = 0x1F43B675L
        const val ID_TRACKS = 0x1654AE6BL
        const val TRUNCATED = -2L
        const val UNKNOWN_SIZE = -1L

        fun read(head: ByteArray, size: Int): MatroskaHead {
            val cursor = EbmlCursor(head, size)
            val segmentStart = segmentStart(cursor) ?: return Unreadable("the head is not an EBML header and a Segment")
            var namedTracks = UNKNOWN_SIZE
            while (true) {
                val at = cursor.pos
                val id = cursor.id()
                val length = cursor.length()
                if (id == TRUNCATED || length == TRUNCATED) {
                    return Unreadable("no Cluster or Tracks within the first $size bytes")
                }
                when (id) {
                    ID_TRACKS -> return TracksFirst(at.toLong())
                    ID_CLUSTER -> return late(segmentStart, at.toLong(), namedTracks)
                    ID_SEEK_HEAD -> namedTracks = maxOf(namedTracks, tracksNamedBy(head, cursor.pos, length, size))
                }
                if (length == UNKNOWN_SIZE || length > size - cursor.pos) {
                    return Unreadable("an element of $length bytes at $at runs past the first $size bytes")
                }
                cursor.pos += length.toInt()
            }
        }

        private fun segmentStart(cursor: EbmlCursor): Long? {
            if (cursor.id() != ID_EBML) return null
            val headerLength = cursor.length()
            if (headerLength < 0 || headerLength > cursor.size - cursor.pos) return null
            cursor.pos += headerLength.toInt()
            if (cursor.id() != ID_SEGMENT || cursor.length() == TRUNCATED) return null
            return cursor.pos.toLong()
        }

        private fun late(segmentStart: Long, clusterAt: Long, namedTracks: Long): MatroskaHead {
            if (namedTracks < 0) {
                return Unreadable(
                    "the first Cluster is at $clusterAt and no SeekHead names the Tracks"
                )
            }
            val tracksAt = segmentStart + namedTracks
            return if (tracksAt > clusterAt) {
                TracksLate(clusterAt, tracksAt)
            } else {
                Unreadable("the SeekHead names the Tracks at $tracksAt, before the first Cluster at $clusterAt")
            }
        }

        private fun tracksNamedBy(head: ByteArray, start: Int, length: Long, size: Int): Long {
            val end = if (length == UNKNOWN_SIZE || length > size - start) size else start + length.toInt()
            val cursor = EbmlCursor(head, end, start)
            while (cursor.pos < end) {
                val id = cursor.id()
                val entryLength = cursor.length()
                if (id == TRUNCATED || entryLength < 0 || entryLength > end - cursor.pos) return UNKNOWN_SIZE
                if (id == ID_SEEK) {
                    val position = tracksPositionIn(head, cursor.pos, cursor.pos + entryLength.toInt())
                    if (position >= 0) return position
                }
                cursor.pos += entryLength.toInt()
            }
            return UNKNOWN_SIZE
        }

        private fun tracksPositionIn(head: ByteArray, start: Int, end: Int): Long {
            val cursor = EbmlCursor(head, end, start)
            var namedId = UNKNOWN_SIZE
            var position = UNKNOWN_SIZE
            while (cursor.pos < end) {
                val id = cursor.id()
                val length = cursor.length()
                if (id == TRUNCATED || length < 0 || length > end - cursor.pos) break
                when (id) {
                    ID_SEEK_ID -> namedId = cursor.unsigned(length.toInt())
                    ID_SEEK_POSITION -> position = cursor.unsigned(length.toInt())
                }
                cursor.pos += length.toInt()
            }
            return if (namedId == ID_TRACKS) position else UNKNOWN_SIZE
        }
    }
}

internal class EbmlCursor(private val bytes: ByteArray, val size: Int, var pos: Int = 0) {
    fun id(): Long {
        val length = widthAt() ?: return MatroskaHead.TRUNCATED
        if (length > MAX_ID_BYTES) return MatroskaHead.TRUNCATED
        val value = unsigned(length)
        pos += length
        return value
    }

    fun length(): Long {
        val width = widthAt() ?: return MatroskaHead.TRUNCATED
        var value = (bytes[pos].toInt() and BYTE_MASK and (BYTE_MASK shr width)).toLong()
        for (i in 1 until width) value = (value shl BITS_PER_BYTE) or (bytes[pos + i].toLong() and BYTE_MASK.toLong())
        pos += width
        val allOnes = (1L shl (VALUE_BITS_PER_BYTE * width)) - 1
        return if (value == allOnes) MatroskaHead.UNKNOWN_SIZE else value
    }

    fun unsigned(width: Int): Long {
        var value = 0L
        for (i in 0 until width) value = (value shl BITS_PER_BYTE) or (bytes[pos + i].toLong() and BYTE_MASK.toLong())
        return value
    }

    private fun widthAt(): Int? {
        if (pos >= size) return null
        val first = bytes[pos].toInt() and BYTE_MASK
        if (first == 0) return null
        val width = Integer.numberOfLeadingZeros(first) - LEADING_INT_BITS + 1
        return if (pos + width > size) null else width
    }

    private companion object {
        const val BYTE_MASK = 0xFF
        const val MAX_ID_BYTES = 4
        const val BITS_PER_BYTE = 8
        const val VALUE_BITS_PER_BYTE = 7
        const val LEADING_INT_BITS = 24
    }
}
