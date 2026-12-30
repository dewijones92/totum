package com.dewijones92.totum.common

public data class StatedLoudness(val absoluteLkfs: Double?, val relativeDb: Double?) {

    public val lufs: Double?
        get() = (absoluteLkfs?.takeUnless { it == 0.0 } ?: relativeDb?.takeUnless { it == 0.0 }?.plus(REFERENCE_LUFS))
            ?.takeIf { it in BELIEVABLE }

    public companion object {
        public const val REFERENCE_LUFS: Double = -14.0
        private val BELIEVABLE = -60.0..-0.1
    }
}

public fun List<StatedLoudness>.agreedLufs(): Double? {
    val stated = mapNotNull { it.lufs }
    val loudest = stated.maxOrNull() ?: return null
    return loudest.takeIf { loudest - stated.min() <= SAME_WITHIN_DB }
}

private const val SAME_WITHIN_DB = 1.0
