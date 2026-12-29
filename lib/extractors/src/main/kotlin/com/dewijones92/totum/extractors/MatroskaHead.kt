package com.dewijones92.totum.extractors

internal sealed interface MatroskaHead {
    data class TracksFirst(val tracksAt: Long) : MatroskaHead

    data class TracksLate(val clusterAt: Long, val tracksAt: Long) : MatroskaHead

    data class Unreadable(val why: String) : MatroskaHead

    data object NeedMore : MatroskaHead

    companion object {
        const val FIRST_WINDOW_BYTES = 4 * 1024
        const val WINDOW_GROWTH = 4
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
        private const val NOT_MATROSKA = -3L

        fun read(head: ByteArray, size: Int, complete: Boolean = true): MatroskaHead {
            val cursor = EbmlCursor(head, size)
            val segmentStart = segmentStart(cursor)
            if (segmentStart < 0) return withoutSegment(segmentStart, complete, size)
            var namedTracks = UNKNOWN_SIZE
            while (true) {
                val at = cursor.pos
                val id = cursor.id()
                if (id == ID_TRACKS) return TracksFirst(at.toLong())
                if (id == ID_CLUSTER) return late(segmentStart, at.toLong(), namedTracks)
                val length = if (id == TRUNCATED) TRUNCATED else cursor.length()
                if (length == TRUNCATED) return needMore(complete, "no Cluster or Tracks within the first $size bytes")
                if (id == ID_SEEK_HEAD) namedTracks = maxOf(namedTracks, tracksNamedBy(head, cursor.pos, length, size))
                if (length == UNKNOWN_SIZE) return Unreadable("an element of unknown size at $at")
                if (length > size - cursor.pos) {
                    return needMore(complete, "an element of $length bytes at $at runs past the first $size bytes")
                }
                cursor.pos += length.toInt()
            }
        }

        private fun withoutSegment(segmentStart: Long, complete: Boolean, size: Int): MatroskaHead =
            if (segmentStart == NOT_MATROSKA) {
                Unreadable("the head is not an EBML header and a Segment")
            } else {
                needMore(complete, "the EBML header and Segment run past the first $size bytes")
            }

        private fun needMore(complete: Boolean, why: String): MatroskaHead = if (complete) Unreadable(why) else NeedMore

        private fun segmentStart(cursor: EbmlCursor): Long {
            val ebml = cursor.id()
            if (ebml == TRUNCATED) return TRUNCATED
            if (ebml != ID_EBML) return NOT_MATROSKA
            val headerLength = cursor.length()
            if (headerLength == TRUNCATED || headerLength > cursor.size - cursor.pos) return TRUNCATED
            if (headerLength < 0) return NOT_MATROSKA
            cursor.pos += headerLength.toInt()
            val segment = cursor.id()
            if (segment == TRUNCATED || cursor.length() == TRUNCATED) return TRUNCATED
            return if (segment == ID_SEGMENT) cursor.pos.toLong() else NOT_MATROSKA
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
