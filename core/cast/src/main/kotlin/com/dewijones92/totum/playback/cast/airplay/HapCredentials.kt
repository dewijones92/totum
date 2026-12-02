package com.dewijones92.totum.playback.cast.airplay

public class HapCredentials(
    public val ltpk: ByteArray,
    public val ltsk: ByteArray,
    public val atvId: ByteArray,
    public val clientId: ByteArray,
) {
    public fun toWireString(): String = listOf(ltpk, ltsk, atvId, clientId).joinToString(":") { bytes ->
        bytes.joinToString("") { "%02x".format(it) }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HapCredentials) return false
        return ltpk.contentEquals(other.ltpk) &&
            ltsk.contentEquals(other.ltsk) &&
            atvId.contentEquals(other.atvId) &&
            clientId.contentEquals(other.clientId)
    }

    override fun hashCode(): Int {
        var result = ltpk.contentHashCode()
        result = HASH_PRIME * result + ltsk.contentHashCode()
        result = HASH_PRIME * result + atvId.contentHashCode()
        result = HASH_PRIME * result + clientId.contentHashCode()
        return result
    }

    override fun toString(): String = "HapCredentials(redacted)"

    public companion object {
        private const val PARTS = 4
        private const val KEY_BYTES = 32
        private const val HASH_PRIME = 31
        private const val HEX_RADIX = 16

        public fun parse(raw: String): HapCredentials? {
            val parts = raw.trim().split(':')
            if (parts.size != PARTS || parts.any { it.isEmpty() || it.length % 2 != 0 }) return null
            val decoded = parts.map { decodeHex(it) ?: return null }
            if (decoded[0].size != KEY_BYTES || decoded[1].size != KEY_BYTES) return null
            return HapCredentials(
                ltpk = decoded[0],
                ltsk = decoded[1],
                atvId = decoded[2],
                clientId = decoded[3],
            )
        }

        private fun decodeHex(hex: String): ByteArray? {
            val out = ByteArray(hex.length / 2)
            for (i in out.indices) {
                val byte = hex.substring(i * 2, i * 2 + 2).toIntOrNull(HEX_RADIX) ?: return null
                out[i] = byte.toByte()
            }
            return out
        }
    }
}
