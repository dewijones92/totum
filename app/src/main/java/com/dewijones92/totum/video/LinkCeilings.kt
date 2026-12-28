package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.PictureCeiling
import java.util.Collections

data class LinkNow(val kbps: Int, val stalledLately: Boolean)

internal val VideoQuality.onTheLink: LinkRung get() = LinkRung(rung, LinkCarries.kbpsOf(videoUrl.value, height))

internal class LinkCeilings(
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

    fun lower(mediaId: String, to: LinkRung): PictureCeiling =
        PictureCeiling(to.rung.height, to.rung.fps).also { held[mediaId] = Held(it, clockMs()) }

    fun forget(mediaId: String): PictureCeiling? = held.remove(mediaId)?.ceiling

    fun atStart(mediaId: String, offered: List<LinkRung>, wouldPlay: LinkRung?): PictureCeiling? =
        judged(of(mediaId), offered, wouldPlay, link())

    fun settle(mediaId: String, offered: List<LinkRung>, wouldPlay: LinkRung?): PictureCeiling? {
        val now = link()
        val last = held[mediaId]?.ceiling
        val before = of(mediaId)
        val ceiling = judged(before, offered, wouldPlay, now)
        val measured = now?.let { "the link measured ${it.kbps}kbps" } ?: "the link's speed is not known"
        if (ceiling == null && forget(mediaId) != null) {
            val old = "it is over ${HOLDS_MS / MS_PER_MIN} minutes old"
            Diag.log(
                "playback",
                "$mediaId: the link's ceiling ${last?.text} is dropped, so ${wouldPlay?.text} may play: " +
                    "$measured, ${if (before == null) old else "which carries it"}",
            )
        } else if (ceiling != null && ceiling != before) {
            held[mediaId] = Held(ceiling, clockMs())
            Diag.log(
                "playback",
                "$mediaId starts at ${ceiling.text} or lower, not ${wouldPlay?.text}: $measured and playback " +
                    "stalled lately [link's ceiling before=${before?.text ?: "none"} " +
                    "offered=${offered.joinToString { it.text }}]",
            )
        }
        return ceiling
    }

    private fun judged(
        before: PictureCeiling?,
        offered: List<LinkRung>,
        wouldPlay: LinkRung?,
        now: LinkNow?,
    ): PictureCeiling? {
        if (wouldPlay == null || now == null) return before
        if (LinkCarries.fits(wouldPlay.kbps, now.kbps)) return null
        if (!now.stalledLately && before == null) return null
        val best = LinkCarries.best(offered, now.kbps)?.takeIf { it.kbps < wouldPlay.kbps } ?: return before
        return PictureCeiling(best.rung.height, best.rung.fps)
    }

    private companion object {
        const val MAX_HELD = 200
        const val HOLDS_MS = 600_000L
        const val MS_PER_MIN = 60_000L
    }
}
