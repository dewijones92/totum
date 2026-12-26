package com.dewijones92.totum.domain

/**
 * How much room the downloads are taking, and how much is left.
 *
 * Needed rather than nice: the queue downloads everything in it automatically, so the app
 * fills a disk on its own, quietly, without anyone asking it to. A number that only
 * appears once the phone complains is a number that arrived too late.
 */
public data class StorageUsage(
    public val itemCount: Int,
    public val usedBytes: Long,
    /** Free space on the volume the downloads live on; null if it can't be read. */
    public val freeBytes: Long?,
) {
    public companion object {
        public val Empty: StorageUsage = StorageUsage(itemCount = 0, usedBytes = 0, freeBytes = null)
    }
}

public const val BYTES_PER_MB: Long = 1_000_000L
public const val BYTES_PER_GB: Long = 1_000_000_000L

/**
 * Bytes as a short human string, "1.96 GB", counted in thousands as Android's own settings count them.
 * Whole numbers below a megabyte, since "0.4 MB" reads worse than "412 KB". A limit shown with this is
 * itself a round number of [BYTES_PER_MB] or [BYTES_PER_GB], so that what is shown is what is kept to.
 */
public fun formatBytes(bytes: Long): String = when {
    bytes < BYTES_PER_KB -> sizeText(bytes, "B")
    bytes < BYTES_PER_MB -> sizeText(bytes / BYTES_PER_KB, "KB")
    bytes < BYTES_PER_GB -> sizeText(rounded(bytes, BYTES_PER_MB, TENTHS), "MB")
    else -> sizeText(rounded(bytes, BYTES_PER_GB, HUNDREDTHS), "GB")
}

/** A number and its unit, with a space between them at which no line ever ends. */
public fun sizeText(amount: Any, unit: String): String = "$amount\u00A0$unit"

private const val BYTES_PER_KB = 1_000L

/** Decimals are dropped when they say nothing: "5 MB" reads better than "5.0 MB". */
private fun rounded(bytes: Long, unit: Long, steps: Double): String {
    val scaled = Math.round(bytes.toDouble() / unit * steps) / steps
    return if (scaled == scaled.toLong().toDouble()) scaled.toLong().toString() else scaled.toString()
}

private const val TENTHS = 10.0
private const val HUNDREDTHS = 100.0
