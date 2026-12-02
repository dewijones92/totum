package com.dewijones92.totum.playback.cast.airplay

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

@Suppress("TooManyFunctions", "MagicNumber")
public object Bplist {

    private val MAGIC = "bplist00".toByteArray(Charsets.US_ASCII)
    private const val TRAILER_SIZE = 32
    private const val HEADER_SIZE = 8
    private const val MIN_SIZE = HEADER_SIZE + TRAILER_SIZE
    private const val SMALL_COUNT_MAX = 14
    private const val EXTENDED_COUNT_MARKER = 0x0F
    private const val BYTE_MASK = 0xFF
    private const val HIGH_NIBBLE_SHIFT = 4
    private const val LOW_NIBBLE_MASK = 0x0F
    private const val MAX_UINT8 = 0xFFL
    private const val MAX_UINT16 = 0xFFFFL
    private const val MAX_UINT32 = 0xFFFF_FFFFL

    private const val MARKER_FALSE = 0x08
    private const val MARKER_TRUE = 0x09
    private const val TYPE_INT = 0x1
    private const val TYPE_REAL = 0x2
    private const val TYPE_DATE = 0x3
    private const val TYPE_DATA = 0x4
    private const val TYPE_ASCII = 0x5
    private const val TYPE_UTF16 = 0x6
    private const val TYPE_UID = 0x8
    private const val TYPE_ARRAY = 0xA
    private const val TYPE_DICT = 0xD

    public fun encode(root: Any): ByteArray {
        val objects = mutableListOf<Any>()
        val refs = IdentityTable()
        fun collect(value: Any): Int {
            val existing = refs.find(value)
            if (existing >= 0) return existing
            val id = objects.size
            objects += value
            refs.put(value, id)
            when (value) {
                is List<*> -> value.forEach { elem -> collect(requireNotNull(elem) { "null in bplist list" }) }
                is Map<*, *> -> {
                    value.keys.forEach { k -> collect(k.toString()) }
                    value.values.forEach { v -> collect(requireNotNull(v) { "null value in bplist map" }) }
                }
            }
            return id
        }
        val topId = collect(root)
        val refSize = intByteWidth(objects.size.toLong())

        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        val offsets = LongArray(objects.size)
        for (index in objects.indices) {
            offsets[index] = out.size().toLong()
            writeObject(out, objects[index], refs, refSize)
        }

        val offsetTableOffset = out.size().toLong()
        val offsetIntSize = intByteWidth(offsetTableOffset)
        for (offset in offsets) {
            writeBigEndian(out, offset, offsetIntSize)
        }

        // 32-byte trailer
        out.write(ByteArray(6))
        out.write(offsetIntSize)
        out.write(refSize)
        writeBigEndian(out, objects.size.toLong(), 8)
        writeBigEndian(out, topId.toLong(), 8)
        writeBigEndian(out, offsetTableOffset, 8)
        return out.toByteArray()
    }

    public fun decode(bytes: ByteArray): Any {
        ensureBplist(bytes.size >= MIN_SIZE) { "bplist too short (${bytes.size} bytes)" }
        ensureBplist(MAGIC.indices.all { bytes[it] == MAGIC[it] }) { "not a bplist00 payload" }
        val trailer = ByteBuffer.wrap(bytes, bytes.size - TRAILER_SIZE, TRAILER_SIZE)
            .slice()
            .order(ByteOrder.BIG_ENDIAN)
        trailer.position(6)
        val offsetIntSize = trailer.get().toInt() and BYTE_MASK
        val objectRefSize = trailer.get().toInt() and BYTE_MASK
        val numObjects = trailer.long
        val topObject = trailer.long
        val offsetTableOffset = trailer.long

        ensureBplist(offsetIntSize in setOf(1, 2, 4, 8) && objectRefSize in setOf(1, 2, 4, 8)) {
            "invalid bplist sizes offset=$offsetIntSize ref=$objectRefSize"
        }
        ensureBplist(numObjects > 0 && topObject in 0 until numObjects) {
            "invalid bplist counts objects=$numObjects top=$topObject"
        }
        val tableEnd = offsetTableOffset + numObjects * offsetIntSize
        ensureBplist(offsetTableOffset >= HEADER_SIZE && tableEnd <= bytes.size - TRAILER_SIZE) {
            "bplist offset table out of range"
        }

        val offsets = LongArray(numObjects.toInt()) { idx ->
            readUnsigned(bytes, (offsetTableOffset + idx.toLong() * offsetIntSize).toInt(), offsetIntSize)
        }
        return DecodeContext(bytes, offsets, objectRefSize).read(topObject.toInt(), depth = 0)
    }

    private inline fun ensureBplist(condition: Boolean, message: () -> String) {
        if (!condition) throw IOException(message())
    }

    public fun decodeAny(bytes: ByteArray): Any {
        if (bytes.size >= HEADER_SIZE && MAGIC.indices.all { bytes[it] == MAGIC[it] }) {
            return decode(bytes)
        }
        val text = bytes.toString(Charsets.UTF_8).trimStart()
        if (text.startsWith("<")) {
            return decodeXmlPlist(bytes)
        }
        throw IOException("unrecognized plist payload (${bytes.size} bytes)")
    }

    private fun writeObject(out: ByteArrayOutputStream, value: Any, refs: IdentityTable, refSize: Int) {
        when (value) {
            is Boolean -> out.write(if (value) MARKER_TRUE else MARKER_FALSE)
            is Byte, is Short, is Int, is Long -> writeInt(out, (value as Number).toLong())
            is Float, is Double -> writeReal(out, (value as Number).toDouble())
            is ByteArray -> {
                writeTypeAndCount(out, TYPE_DATA, value.size)
                out.write(value)
            }
            is String -> writeString(out, value)
            is List<*> -> writeArray(out, value, refs, refSize)
            is Map<*, *> -> writeDict(out, value, refs, refSize)
            else -> throw IllegalArgumentException("Unsupported bplist type: ${value::class.java.name}")
        }
    }

    private fun writeArray(out: ByteArrayOutputStream, list: List<*>, refs: IdentityTable, refSize: Int) {
        writeTypeAndCount(out, TYPE_ARRAY, list.size)
        list.forEach { elem ->
            writeBigEndian(out, refs.find(requireNotNull(elem)).toLong(), refSize)
        }
    }

    private fun writeDict(out: ByteArrayOutputStream, map: Map<*, *>, refs: IdentityTable, refSize: Int) {
        writeTypeAndCount(out, TYPE_DICT, map.size)
        map.keys.forEach { k -> writeBigEndian(out, refs.find(k.toString()).toLong(), refSize) }
        map.values.forEach { v -> writeBigEndian(out, refs.find(requireNotNull(v)).toLong(), refSize) }
    }

    private fun writeInt(out: ByteArrayOutputStream, value: Long) {
        val (widthCode, bytes) = when {
            value < 0L -> 3 to 8
            value <= MAX_UINT8 -> 0 to 1
            value <= MAX_UINT16 -> 1 to 2
            value <= MAX_UINT32 -> 2 to 4
            else -> 3 to 8
        }
        out.write((TYPE_INT shl HIGH_NIBBLE_SHIFT) or widthCode)
        writeBigEndian(out, value, bytes)
    }

    private fun writeReal(out: ByteArrayOutputStream, value: Double) {
        out.write((TYPE_REAL shl HIGH_NIBBLE_SHIFT) or 3)
        writeBigEndian(out, java.lang.Double.doubleToRawLongBits(value), 8)
    }

    private fun writeString(out: ByteArrayOutputStream, text: String) {
        val ascii = text.all { it.code in 0..127 }
        if (ascii) {
            writeTypeAndCount(out, TYPE_ASCII, text.length)
            out.write(text.toByteArray(Charsets.US_ASCII))
        } else {
            writeTypeAndCount(out, TYPE_UTF16, text.length)
            out.write(text.toByteArray(Charsets.UTF_16BE))
        }
    }

    private fun writeTypeAndCount(out: ByteArrayOutputStream, typeNibble: Int, count: Int) {
        if (count <= SMALL_COUNT_MAX) {
            out.write((typeNibble shl HIGH_NIBBLE_SHIFT) or count)
        } else {
            out.write((typeNibble shl HIGH_NIBBLE_SHIFT) or EXTENDED_COUNT_MARKER)
            writeInt(out, count.toLong())
        }
    }

    private fun intByteWidth(maxValue: Long): Int = when {
        maxValue <= MAX_UINT8 -> 1
        maxValue <= MAX_UINT16 -> 2
        maxValue <= MAX_UINT32 -> 4
        else -> 8
    }

    private fun writeBigEndian(out: ByteArrayOutputStream, value: Long, width: Int) {
        for (shift in (width - 1) * 8 downTo 0 step 8) {
            out.write(((value ushr shift) and MAX_UINT8).toInt())
        }
    }

    private class DecodeContext(
        private val bytes: ByteArray,
        private val offsets: LongArray,
        private val refSize: Int,
    ) {
        private val cache = arrayOfNulls<Any>(offsets.size)

        @Suppress("CyclomaticComplexMethod")
        fun read(index: Int, depth: Int): Any {
            ensureBplist(depth <= MAX_DEPTH) { "bplist nesting too deep" }
            cache[index]?.let { return it }
            val offset = offsets[index].toInt()
            ensureBplist(offset in HEADER_SIZE until (bytes.size - TRAILER_SIZE)) {
                "bplist object offset out of range: $offset"
            }
            val marker = bytes[offset].toInt() and BYTE_MASK
            val type = marker ushr HIGH_NIBBLE_SHIFT
            val info = marker and LOW_NIBBLE_MASK
            val decoded: Any = when (type) {
                0x0 -> when (marker) {
                    MARKER_FALSE -> false
                    MARKER_TRUE -> true
                    else -> Unit
                }
                TYPE_INT -> decodeInt(bytes, offset + 1, info)
                TYPE_REAL -> decodeReal(bytes, offset + 1, info)
                TYPE_DATE -> java.lang.Double.longBitsToDouble(readSigned(bytes, offset + 1, 8))
                TYPE_DATA -> {
                    val (count, start) = readCount(bytes, offset, info)
                    bytes.copyOfRange(start, start + count)
                }
                TYPE_ASCII -> {
                    val (count, start) = readCount(bytes, offset, info)
                    String(bytes, start, count, Charsets.US_ASCII)
                }
                TYPE_UTF16 -> {
                    val (charCount, start) = readCount(bytes, offset, info)
                    String(bytes, start, charCount * 2, Charsets.UTF_16BE)
                }
                TYPE_UID -> readUnsigned(bytes, offset + 1, info + 1)
                TYPE_ARRAY -> readArray(offset, info, depth)
                TYPE_DICT -> readDict(offset, info, depth)
                else -> throw IOException("unsupported bplist marker 0x${marker.toString(16)}")
            }
            cache[index] = decoded
            return decoded
        }

        private fun readArray(offset: Int, info: Int, depth: Int): List<Any> {
            val (count, start) = readCount(bytes, offset, info)
            return List(count) { i ->
                val ref = readUnsigned(bytes, start + i * refSize, refSize).toInt()
                read(ref, depth + 1)
            }
        }

        private fun readDict(offset: Int, info: Int, depth: Int): Map<String, Any> {
            val (count, start) = readCount(bytes, offset, info)
            val map = LinkedHashMap<String, Any>(count)
            val valBase = start + count * refSize
            for (i in 0 until count) {
                val keyRef = readUnsigned(bytes, start + i * refSize, refSize).toInt()
                val valRef = readUnsigned(bytes, valBase + i * refSize, refSize).toInt()
                map[read(keyRef, depth + 1).toString()] = read(valRef, depth + 1)
            }
            return map
        }
    }

    private fun decodeInt(bytes: ByteArray, start: Int, power: Int): Long {
        val width = 1 shl power
        return when (width) {
            1, 2, 4 -> readUnsigned(bytes, start, width)
            8 -> readSigned(bytes, start, 8)
            16 -> readSigned(bytes, start + 8, 8)
            else -> throw IOException("unsupported bplist int width $width")
        }
    }

    private fun decodeReal(bytes: ByteArray, start: Int, power: Int): Double = when (1 shl power) {
        4 -> java.lang.Float.intBitsToFloat(readUnsigned(bytes, start, 4).toInt()).toDouble()
        8 -> java.lang.Double.longBitsToDouble(readSigned(bytes, start, 8))
        else -> throw IOException("unsupported bplist real width ${1 shl power}")
    }

    private fun readCount(bytes: ByteArray, markerOffset: Int, info: Int): Pair<Int, Int> {
        if (info < EXTENDED_COUNT_MARKER) return info to (markerOffset + 1)
        val intMarker = bytes[markerOffset + 1].toInt() and BYTE_MASK
        if ((intMarker ushr HIGH_NIBBLE_SHIFT) != TYPE_INT) {
            throw IOException("expected bplist int for extended length, got 0x${intMarker.toString(16)}")
        }
        val power = intMarker and LOW_NIBBLE_MASK
        val width = 1 shl power
        val count = decodeInt(bytes, markerOffset + 2, power).toInt()
        return count to (markerOffset + 2 + width)
    }

    private fun readUnsigned(bytes: ByteArray, offset: Int, width: Int): Long {
        var result = 0L
        for (i in 0 until width) {
            result = (result shl 8) or (bytes[offset + i].toLong() and MAX_UINT8)
        }
        return result
    }

    private fun readSigned(bytes: ByteArray, offset: Int, width: Int): Long = readUnsigned(bytes, offset, width)

    private fun decodeXmlPlist(bytes: ByteArray): Any {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", false)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        val root = doc.documentElement
        val firstChild = elementChildren(root).firstOrNull()
            ?: throw IOException("empty XML plist")
        return parseXmlNode(firstChild)
    }

    private fun parseXmlNode(element: Element): Any = when (element.tagName) {
        "dict" -> {
            val children = elementChildren(element)
            val map = LinkedHashMap<String, Any>()
            var i = 0
            while (i + 1 < children.size) {
                val key = children[i].textContent.orEmpty()
                val value = parseXmlNode(children[i + 1])
                map[key] = value
                i += 2
            }
            map
        }
        "array" -> elementChildren(element).map(::parseXmlNode)
        "string", "date" -> element.textContent.orEmpty()
        "integer" -> element.textContent.trim().toLong()
        "real" -> element.textContent.trim().toDouble()
        "true" -> true
        "false" -> false
        "data" -> Base64.getMimeDecoder().decode(element.textContent.trim())
        else -> element.textContent.orEmpty()
    }

    private fun elementChildren(parent: Element): List<Element> {
        val list = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) list += node as Element
        }
        return list
    }

    private class IdentityTable {
        private val entries = mutableListOf<Pair<Any, Int>>()

        fun find(value: Any): Int {
            for ((existing, id) in entries) {
                if (sameKey(existing, value)) return id
            }
            return -1
        }

        fun put(value: Any, id: Int) {
            entries += value to id
        }

        private fun sameKey(a: Any, b: Any): Boolean = when {
            a === b -> true
            a is String && b is String -> a == b
            a is Boolean && b is Boolean -> a == b
            a is Number && b is Number && a::class == b::class -> a == b
            else -> false
        }
    }

    private const val MAX_DEPTH = 64
}
