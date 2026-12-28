package com.dewijones92.totum.domain

public data class LinkRung(val rung: PictureRung, val kbps: Int) {
    public constructor(height: Int, kbps: Int, fps: Int? = null) : this(PictureRung(height, fps), kbps)

    public val text: String get() = "${rung.text}=${kbps}kbps"
}

public object LinkCarries {
    private const val PICTURE_PARTS = 3
    private const val LINK_PARTS = 4

    public fun fits(kbps: Int, measuredKbps: Int): Boolean =
        kbps.toLong() * LINK_PARTS <= measuredKbps.toLong() * PICTURE_PARTS

    public fun best(offered: List<LinkRung>, measuredKbps: Int): LinkRung? =
        offered.filter { fits(it.kbps, measuredKbps) }.maxWithOrNull(TALLEST_THEN_LIGHTEST)
            ?: offered.minByOrNull { it.kbps }

    public fun lowerAfterStalls(offered: List<LinkRung>, playing: PictureRung, measuredKbps: Int?): LinkRung? {
        val lower = offered.filter { it.rung.height < playing.height }
        if (measuredKbps == null) return lower.maxWithOrNull(TALLEST_THEN_LIGHTEST)
        return best(lower, measuredKbps)
    }

    public fun usualKbps(height: Int?): Int = when {
        height == null -> FULL_HD_KBPS
        height >= UHD -> UHD_KBPS
        height >= QHD -> QHD_KBPS
        height >= FULL_HD -> FULL_HD_KBPS
        height >= HD -> HD_KBPS
        height >= SD -> SD_KBPS
        else -> LOW_KBPS
    }

    public fun kbpsOf(url: String?, height: Int?): Int {
        val bytes = url?.let { said(it, "clen") }?.toLongOrNull()
        val seconds = url?.let { said(it, "dur") }?.toDoubleOrNull()
        if (bytes == null || seconds == null || seconds <= 0) return usualKbps(height)
        return (bytes * BITS_PER_BYTE / seconds / BITS_PER_KBIT).toInt().coerceAtLeast(1)
    }

    private fun said(url: String, name: String): String? =
        Regex("""[?&]$name=([^&]+)""").find(url)?.groupValues?.get(1)

    private val TALLEST_THEN_LIGHTEST = compareBy<LinkRung> { it.rung.height }.thenByDescending { it.kbps }

    private const val UHD = 2160
    private const val QHD = 1440
    private const val FULL_HD = 1080
    private const val HD = 720
    private const val SD = 480
    private const val UHD_KBPS = 16_000
    private const val QHD_KBPS = 9_000
    private const val FULL_HD_KBPS = 4_000
    private const val HD_KBPS = 2_500
    private const val SD_KBPS = 1_200
    private const val LOW_KBPS = 700
    private const val BITS_PER_BYTE = 8.0
    private const val BITS_PER_KBIT = 1_000.0
}
