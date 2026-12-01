package com.dewijones92.totum.playback.cast.airplay

import java.io.ByteArrayOutputStream
import java.io.IOException

public object Tlv8 {

    public const val TAG_METHOD: Int = 0x00
    public const val TAG_IDENTIFIER: Int = 0x01
    public const val TAG_SALT: Int = 0x02
    public const val TAG_PUBLIC_KEY: Int = 0x03
    public const val TAG_PROOF: Int = 0x04
    public const val TAG_ENCRYPTED_DATA: Int = 0x05
    public const val TAG_STATE: Int = 0x06
    public const val TAG_ERROR: Int = 0x07
    public const val TAG_RETRY_DELAY: Int = 0x08
    public const val TAG_CERTIFICATE: Int = 0x09
    public const val TAG_SIGNATURE: Int = 0x0A
    public const val TAG_PERMISSIONS: Int = 0x0B
    public const val TAG_FRAGMENT_DATA: Int = 0x0C
    public const val TAG_FRAGMENT_LAST: Int = 0x0D
    public const val TAG_FLAGS: Int = 0x13

    private const val MAX_CHUNK = 255
    private const val BYTE_MASK = 0xFF
    private const val HEX_RADIX = 16

    public fun encode(items: List<Pair<Int, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((tag, value) in items) {
            if (value.isEmpty()) {
                out.write(tag and BYTE_MASK)
                out.write(0)
            } else {
                var offset = 0
                while (offset < value.size) {
                    val len = (value.size - offset).coerceAtMost(MAX_CHUNK)
                    out.write(tag and BYTE_MASK)
                    out.write(len)
                    out.write(value, offset, len)
                    offset += len
                }
            }
        }
        return out.toByteArray()
    }

    public fun encode(map: Map<Int, ByteArray>): ByteArray = encode(map.entries.map { it.key to it.value })

    public fun decode(bytes: ByteArray): Map<Int, ByteArray> {
        val result = LinkedHashMap<Int, ByteArrayOutputStream>()
        var offset = 0
        while (offset < bytes.size) {
            if (offset + 2 > bytes.size) {
                throw IOException("truncated TLV8 header at offset $offset")
            }
            val tag = bytes[offset].toInt() and BYTE_MASK
            val len = bytes[offset + 1].toInt() and BYTE_MASK
            offset += 2
            if (offset + len > bytes.size) {
                throw IOException("truncated TLV8 value for tag 0x${tag.toString(HEX_RADIX)} (need $len bytes)")
            }
            val stream = result.getOrPut(tag) { ByteArrayOutputStream() }
            stream.write(bytes, offset, len)
            offset += len
        }
        return result.mapValues { it.value.toByteArray() }
    }
}
