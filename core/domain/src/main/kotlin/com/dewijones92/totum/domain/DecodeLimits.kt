package com.dewijones92.totum.domain

public data class DecodeCandidate(val codec: String?, val rung: PictureRung)

public class DecodeLimits(private val ttlMs: Long = TTL_MS) {

    private data class Entry(val family: String, val height: Int, val fps: Int, val band: Int, val atMs: Long)

    private val entries = mutableListOf<Entry>()

    @Synchronized
    public fun noteStarved(codec: String?, rung: PictureRung, speed: Float, nowMs: Long) {
        val entry = Entry(familyOf(codec), rung.height, fpsOf(rung), speedBand(speed), nowMs)
        entries.removeAll { it.sameKeyAs(entry) }
        entries += entry
        if (entries.size > MAX_ENTRIES) entries.removeAt(0)
    }

    @Synchronized
    public fun refuses(codec: String?, rung: PictureRung, speed: Float, nowMs: Long): Boolean =
        refusedBy(codec, rung, speed, nowMs) != null

    @Synchronized
    public fun ceilingFor(candidates: List<DecodeCandidate>, speed: Float, nowMs: Long): PictureCeiling? {
        val allowed = candidates.filter { refusedBy(it.codec, it.rung, speed, nowMs) == null }
        if (allowed.size == candidates.size) return null
        val best = allowed.maxWithOrNull(compareBy({ it.rung.height }, { fpsOf(it.rung) }))
        if (best == null) {
            val lowest = candidates.minWithOrNull(compareBy({ it.rung.height }, { fpsOf(it.rung) })) ?: return null
            return PictureCeiling(lowest.rung.height, lowest.rung.fps)
        }
        val fastestBelow = allowed.filter { it.rung.height <= best.rung.height }.maxOf { fpsOf(it.rung) }
        val capped = fpsOf(best.rung) < fastestBelow
        return PictureCeiling(best.rung.height, best.rung.fps.takeIf { capped })
    }

    @Synchronized
    public fun explain(speed: Float, nowMs: Long): String {
        val live = entries.filter { nowMs - it.atMs <= ttlMs }
        if (live.isEmpty()) return "none"
        val band = speedBand(speed)
        return live.joinToString(", ") {
            "${it.family} ${it.height}p${it.fps}@${it.band}x" + if (it.band <= band) " (applies at ${speed}x)" else ""
        }
    }

    @Synchronized
    public fun export(): String = entries.joinToString("\n") {
        "${it.family}|${it.height}|${it.fps}|${it.band}|${it.atMs}"
    }

    private fun refusedBy(codec: String?, rung: PictureRung, speed: Float, nowMs: Long): Entry? {
        val family = familyOf(codec)
        val band = speedBand(speed)
        return entries.firstOrNull {
            nowMs - it.atMs <= ttlMs && it.family == family && it.band <= band &&
                rung.height >= it.height && fpsOf(rung) >= it.fps
        }
    }

    private fun Entry.sameKeyAs(other: Entry) =
        family == other.family && height == other.height && fps == other.fps && band == other.band

    public companion object {
        public const val TTL_MS: Long = 30L * 24 * 60 * 60 * 1_000
        private const val MAX_ENTRIES = 64
        private const val DEFAULT_FPS = 30
        private const val BAND_ONE_UP_TO = 1.25f
        private const val BAND_TWO_UP_TO = 2.0f
        private const val FIELDS = 5
        private const val BAND_NORMAL = 1
        private const val BAND_DOUBLE = 2
        private const val BAND_FASTER = 3

        public fun restore(text: String, ttlMs: Long = TTL_MS): DecodeLimits {
            val limits = DecodeLimits(ttlMs)
            text.lineSequence().forEach { line ->
                val parts = line.split('|')
                if (parts.size != FIELDS) return@forEach
                val field = parts.iterator()
                val family = field.next()
                val height = field.next().toIntOrNull() ?: return@forEach
                val fps = field.next().toIntOrNull() ?: return@forEach
                val band = field.next().toIntOrNull() ?: return@forEach
                val atMs = field.next().toLongOrNull() ?: return@forEach
                if (family.isBlank()) return@forEach
                limits.entries += Entry(family, height, fps, band, atMs)
            }
            return limits
        }

        public fun speedBand(speed: Float): Int = when {
            speed <= BAND_ONE_UP_TO -> BAND_NORMAL
            speed <= BAND_TWO_UP_TO -> BAND_DOUBLE
            else -> BAND_FASTER
        }

        public fun familyOf(codec: String?): String =
            codec?.substringBefore('.')?.lowercase()?.takeIf { it.isNotBlank() } ?: "?"

        private fun fpsOf(rung: PictureRung): Int = rung.fps ?: DEFAULT_FPS
    }
}
