package com.dewijones92.totum.domain

public data class PictureRung(val height: Int, val fps: Int? = null) {
    public val text: String get() = fps?.let { "${height}p$it" } ?: "${height}p"
}

public data class PictureCeiling(val height: Int, val fps: Int? = null) {
    public val text: String get() = PictureRung(height, fps).text

    public fun tighter(other: PictureCeiling?): PictureCeiling {
        if (other == null) return this
        val frames = listOfNotNull(fps, other.fps).minOrNull()
        return PictureCeiling(minOf(height, other.height), frames)
    }

    public fun <T> admits(rungs: List<T>, rungOf: (T) -> PictureRung): List<T> {
        val underHeight = rungs.filter { rungOf(it).height <= height }
        val frameCap = fps ?: return underHeight
        val byHeight = underHeight.groupBy { rungOf(it).height }
        return underHeight.filter { rung ->
            val atHeight = byHeight.getValue(rungOf(rung).height)
            val within = atHeight.filter { (rungOf(it).fps ?: 0) <= frameCap }
            val keep = within.ifEmpty { listOf(atHeight.minBy { rungOf(it).fps ?: 0 }) }
            rung in keep
        }
    }
}

public object PictureLadder {
    public fun stepDown(
        offered: List<PictureRung>,
        playing: PictureRung,
        held: PictureCeiling? = null,
        heightOnly: Boolean = false,
    ): PictureCeiling? {
        val playingFps = playing.fps.takeUnless { heightOnly }
        val lowerFps = playingFps?.let { current ->
            offered.filter { it.height == playing.height }
                .mapNotNull { it.fps }
                .filter { it < current }
                .maxOrNull()
        }
        if (lowerFps != null) return PictureCeiling(playing.height, lowerFps)
        val lowerHeight = offered.map { it.height }.filter { it < playing.height }.maxOrNull() ?: return null
        return PictureCeiling(lowerHeight, held?.fps)
    }
}
