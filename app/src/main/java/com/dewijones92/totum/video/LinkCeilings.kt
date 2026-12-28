package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.PictureCeiling
import java.util.Collections

data class LinkNow(val kbps: Int, val stalledLately: Boolean)

internal val VideoQuality.onTheLink: LinkRung get() = LinkRung(rung, LinkCarries.kbpsOf(videoUrl.value, height))

class LinkCeilings(
    private val link: () -> LinkNow?,
    private val clockMs: () -> Long,
) {
    private class Held(val ceiling: PictureCeiling, val atMs: Long)

    private val held: MutableMap<String, Held> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Held>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Held>): Boolean = size > MAX_HELD
        },
    )

    fun of(mediaId: String): PictureCeiling? =
        held[mediaId]?.takeIf { clockMs() - it.atMs < HOLDS_MS }?.ceiling

    fun forStart(mediaId: String, offered: List<LinkRung>, wouldPlay: LinkRung?): PictureCeiling? {
        of(mediaId)?.let { return it }
        val now = link() ?: return null
        if (wouldPlay == null || LinkCarries.fits(wouldPlay.kbps, now.kbps)) return null
        val keepsUp = now.kbps >= wouldPlay.kbps && !now.stalledLately
        val height = maxOf(LinkCarries.best(offered, now.kbps)?.rung?.height ?: 0, FLOOR)
        if (keepsUp || height >= wouldPlay.rung.height) return null
        val ceiling = PictureCeiling(height, wouldPlay.rung.fps)
        held[mediaId] = Held(ceiling, clockMs())
        Diag.log(
            "playback",
            "$mediaId starts at ${ceiling.text} or lower, not ${wouldPlay.text}: the link measured ${now.kbps}kbps" +
                "${if (now.stalledLately) " and playback stalled lately" else ""} " +
                "[offered=${offered.joinToString { it.text }}; a measured speed alone never goes below ${FLOOR}p]",
        )
        return ceiling
    }

    private companion object {
        const val MAX_HELD = 200
        const val HOLDS_MS = 600_000L
        const val FLOOR = 480
    }
}
