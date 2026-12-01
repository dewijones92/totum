package com.dewijones92.totum.playback.cast.discovery

public object AirPlayFeatures {

    private const val VIDEO_V1_BIT: Long = 1L shl 0
    private const val VIDEO_V2_BIT: Long = 1L shl 49
    private const val UPPER_WORD_SHIFT: Int = 32
    private const val LOWER_WORD_MASK: Long = 0xFFFF_FFFFL
    private const val HEX_RADIX: Int = 16

    // AirPlay status flags indicating mandatory PIN / HAP pairing:
    // 0x0008 PINRequired, 0x0080 OneTimePairingRequired,
    // 0x0100 DeviceWasSetupForHKAccessControl, 0x0200 SupportsHomeKitPairingAndAccessControl.
    private const val PAIRING_FLAGS_MASK: Long = 0x0008L or 0x0080L or 0x0100L or 0x0200L

    public fun featureBits(features: String?): Long? {
        if (features.isNullOrBlank()) return null
        val parts = features.split(',')
        if (parts.isEmpty() || parts.size > 2) return null
        val low = parseHexWord(parts[0]) ?: return null
        val high = if (parts.size > 1) parseHexWord(parts[1]) ?: return null else 0L
        return (low and LOWER_WORD_MASK) or (high shl UPPER_WORD_SHIFT)
    }

    public fun videoSupport(features: String?): Pair<Boolean, Boolean>? {
        val bits = featureBits(features) ?: return null
        return ((bits and VIDEO_V1_BIT) != 0L) to ((bits and VIDEO_V2_BIT) != 0L)
    }

    public fun takesVideo(features: String?): Boolean? =
        videoSupport(features)?.let { (v1, v2) -> v1 || v2 }

    public fun routeName(features: String?): String {
        val (v1, v2) = videoSupport(features) ?: return "unknown"
        return when {
            v1 -> "video-v1"
            v2 -> "video-v2"
            else -> "no-video"
        }
    }

    public fun requiresPairing(flags: String?): Boolean {
        val parsed = parseFlags(flags) ?: return false
        return (parsed and PAIRING_FLAGS_MASK) != 0L
    }

    private fun parseHexWord(raw: String): Long? {
        val clean = raw.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty()) return null
        return clean.toULongOrNull(HEX_RADIX)?.toLong()
    }

    private fun parseFlags(raw: String?): Long? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return if (clean.startsWith("0x", ignoreCase = true)) {
            clean.substring(2).toULongOrNull(HEX_RADIX)?.toLong()
        } else {
            clean.toULongOrNull()?.toLong()
        }
    }
}
