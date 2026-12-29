package com.dewijones92.totum.data.update

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One file in an APK: [content] says what it is, and its header and its packed bytes lie from [from] up to [until]. */
internal data class ApkEntry(val content: Content, val header: Header, val from: Long, val until: Long) {
    data class Content(val name: String, val crc: Int, val packed: Long, val size: Long, val method: Int)

    /** What else the header of a file says: the version it needs and its flags, and its time. */
    data class Header(val needsAndFlags: Int, val time: Int) {
        val saysMoreAfterTheBytes: Boolean get() = needsAndFlags and SIZES_COME_AFTER != 0
    }
}

internal data class ApkContents(val size: Long, val entries: List<ApkEntry>)

internal fun interface ApkBytes {
    @Throws(IOException::class)
    fun read(from: Long, count: Int): ByteArray
}

/** Reads which file is where from the list at the end of an APK. Null for one that this cannot read with certainty. */
@Throws(IOException::class)
internal fun contentsOf(size: Long, bytes: ApkBytes): ApkContents? {
    val tailFrom = maxOf(0L, size - TAIL)
    val tail = bytes.read(tailFrom, (size - tailFrom).toInt()).littleEndian()
    val end = (tail.limit() - END_BYTES downTo 0).firstOrNull { tail.getInt(it) == END_MARK } ?: return null
    val listBytes = tail.unsigned(end + END_LIST_BYTES)
    val listFrom = tail.unsigned(end + END_LIST_FROM)
    val from = listFrom - SIGNATURE_FOOTER
    if (listFrom + listBytes != tailFrom + end || listBytes > MOST_LIST_BYTES || from < 0) return null
    val count = (listBytes + SIGNATURE_FOOTER).toInt()
    val list = if (from >= tailFrom) {
        ByteArray(count).also { tail.duplicate().position((from - tailFrom).toInt()).get(it) }
    } else {
        bytes.read(from, count)
    }
    return runCatching { ApkContents(size, entriesIn(list.littleEndian(), listFrom)) }.getOrNull()
}

private fun entriesIn(list: ByteBuffer, listFrom: Long): List<ApkEntry> {
    val filesEnd = signatureFrom(list, listFrom) ?: listFrom
    val found = buildList {
        var at = SIGNATURE_FOOTER
        while (at < list.limit()) {
            require(list.getInt(at) == ENTRY_MARK)
            val name = ByteArray(list.short(at + NAME_BYTES))
            list.duplicate().position(at + ENTRY_BYTES).get(name)
            val content = ApkEntry.Content(
                name = String(name, Charsets.ISO_8859_1),
                crc = list.getInt(at + CRC),
                packed = list.unsigned(at + PACKED),
                size = list.unsigned(at + SIZE),
                method = list.short(at + METHOD),
            )
            val header = ApkEntry.Header(list.getInt(at + NEEDS_AND_FLAGS), list.getInt(at + TIME))
            add(ApkEntry(content, header, list.unsigned(at + STARTS_AT), until = 0))
            at += ENTRY_BYTES + name.size + list.short(at + EXTRA_BYTES) + list.short(at + NOTE_BYTES)
        }
    }.sortedBy { it.from }
    return found.mapIndexed { index, entry ->
        entry.copy(until = found.getOrNull(index + 1)?.from ?: filesEnd)
            .also { require(it.from + it.content.packed < it.until) }
    }
}

/** The signature of an APK lies between its files and the list of them, and ends in its own length and this mark. */
private fun signatureFrom(list: ByteBuffer, listFrom: Long): Long? {
    val mark = ByteArray(SIGNATURE_MARK.length).also { list.duplicate().position(Long.SIZE_BYTES).get(it) }
    if (String(mark, Charsets.ISO_8859_1) != SIGNATURE_MARK) return null
    return (listFrom - Long.SIZE_BYTES - list.getLong(0)).also { require(it in 0 until listFrom) }
}

private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)

private fun ByteBuffer.short(at: Int): Int = getShort(at).toUShort().toInt()

private fun ByteBuffer.unsigned(at: Int): Long = getInt(at).toUInt().toLong()

private const val TAIL = 128 * 1024L
private const val MOST_LIST_BYTES = 8 * 1024 * 1024L
private const val SIGNATURE_MARK = "APK Sig Block 42"
private const val SIGNATURE_FOOTER = 24

private const val END_MARK = 0x06054b50
private const val END_BYTES = 22
private const val END_LIST_BYTES = 12
private const val END_LIST_FROM = 16

private const val ENTRY_MARK = 0x02014b50
private const val ENTRY_BYTES = 46
private const val NEEDS_AND_FLAGS = 6
private const val SIZES_COME_AFTER = 0x0008_0000
private const val METHOD = 10
private const val TIME = 12
private const val CRC = 16
private const val PACKED = 20
private const val SIZE = 24
private const val NAME_BYTES = 28
private const val EXTRA_BYTES = 30
private const val NOTE_BYTES = 32
private const val STARTS_AT = 42
