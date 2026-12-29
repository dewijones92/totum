package com.dewijones92.totum.video

import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureLadder
import com.dewijones92.totum.domain.PictureRung
import java.util.Collections

internal class PictureCeilings(
    private val choices: StreamChoices,
    private val maxHeight: () -> Int,
    private val deviceCeiling: (VideoResolver.Resolved) -> PictureCeiling?,
    link: () -> LinkNow?,
    clockMs: () -> Long,
    private val failed: PicturesThatFailed = PicturesThatFailed(),
) {
    private val linkCeilings = LinkCeilings(link, clockMs)

    private val judged: MutableMap<String, PictureCeiling> = Collections.synchronizedMap(
        object : LinkedHashMap<String, PictureCeiling>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PictureCeiling>): Boolean =
                size > MAX_REMEMBERED
        },
    )

    fun ofTheJudge(mediaId: String): PictureCeiling? = judged[mediaId]

    fun ofTheLink(mediaId: String): PictureCeiling? = linkCeilings.of(mediaId).takeIf { choices.height == null }

    fun held(mediaId: String): PictureCeiling? {
        val link = ofTheLink(mediaId)
        return judged[mediaId]?.tighter(link) ?: link
    }

    fun forget(mediaId: String): PictureCeiling? {
        val before = held(mediaId)
        judged.remove(mediaId)
        linkCeilings.forget(mediaId)
        return before
    }

    fun wouldStart(resolved: VideoResolver.Resolved): VideoQuality? =
        under(resolved, linkCeilingAt(resolved, linkCeilings::atStart))

    fun starts(resolved: VideoResolver.Resolved): VideoQuality? =
        under(resolved, linkCeilingAt(resolved, linkCeilings::settle))

    fun playsUnderWhatIsHeld(resolved: VideoResolver.Resolved): VideoQuality? =
        under(resolved, ofTheLink(resolved.item.id.value))

    /** What [resolved] offers, without the pictures that a decoder here failed on. */
    fun showable(resolved: VideoResolver.Resolved): List<VideoQuality> =
        failed.leftOf(resolved.item.id.value, resolved.qualities)

    fun offered(resolved: VideoResolver.Resolved): List<LinkRung> {
        val cap = maxHeight()
        return showable(resolved).filter { it.height <= cap }.flatMap { it.frameRateRungs }.map { it.onTheLink }
    }

    fun lowerForTheJudge(
        mediaId: String,
        offered: List<LinkRung>,
        playing: PictureRung,
        heightOnly: Boolean,
    ): PictureCeiling? =
        PictureLadder.stepDown(offered.map { it.rung }, playing, judged[mediaId], heightOnly)
            ?.also { judged[mediaId] = it }

    fun lowerForTheLink(
        mediaId: String,
        offered: List<LinkRung>,
        playing: PictureRung,
        kbps: Int?,
    ): PictureCeiling? =
        LinkCarries.lowerAfterStalls(offered, playing, kbps)?.let { linkCeilings.lower(mediaId, it) }

    private fun under(resolved: VideoResolver.Resolved, link: PictureCeiling?): VideoQuality? {
        val others = withoutTheLink(resolved)
        return choices.qualityFrom(showable(resolved), maxHeight(), link?.tighter(others) ?: others)
    }

    private fun withoutTheLink(resolved: VideoResolver.Resolved): PictureCeiling? {
        val device = deviceCeiling(resolved)
        return judged[resolved.item.id.value]?.tighter(device) ?: device
    }

    private fun linkCeilingAt(
        resolved: VideoResolver.Resolved,
        decide: (mediaId: String, offered: List<LinkRung>, wouldPlay: LinkRung?) -> PictureCeiling?,
    ): PictureCeiling? {
        if (choices.height != null) return null
        val offered = offered(resolved)
        return decide(
            resolved.item.id.value,
            withoutTheLink(resolved)?.admits(offered) { it.rung } ?: offered,
            under(resolved, link = null)?.onTheLink,
        )
    }

    private companion object {
        const val MAX_REMEMBERED = 200
    }
}
