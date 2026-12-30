package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.targets.CannotBeSent
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.ScreenControl
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvOnALink
import com.dewijones92.totum.playback.cast.tv.TvTeller
import com.dewijones92.totum.playback.cast.tv.whyItFailed

/** A Totum TV far from the Pi. It has minutes of sound in hand, so a silence says nothing about what it plays. */
internal class FarTvControl private constructor(
    private val tv: String,
    private val tvs: FarTvs,
    private val there: ScreenControl,
) : TvOnALink(there) {

    constructor(tv: String, tvs: FarTvs) : this(
        tv,
        tvs,
        ScreenControl(
            tv,
            tvs.link,
            tvs.listeners,
            FarTvs.TAG,
            tvs.clock,
            wordsFor = { TvFailure.read(it).whyItFailed(TvTeller.THE_HOME_SERVER) },
            heardWithinMs = FarTvs.HEARD_WITHIN_MS,
        ).listening(),
    )

    @Volatile private var lostAt: CastReading? = null

    override var onLost: (reason: String) -> Unit = {}

    init {
        there.onLost = { reason ->
            lostAt = there.reading()
            Diag.log(FarTvs.TAG, "dewidebug $tv: lost; its place is where it was last heard, ${lostAt?.positionMs}ms")
            onLost(reason)
        }
    }

    override val showsPictures: Boolean get() = false

    override val whySoundOnly: String get() = SOUND_ONLY

    override val whyUnreachable: String get() = "📺 Open Totum TV on the TV, then try again"

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean): Unit =
        load(CastLoad(url, contentType, title, startAtMs, picture))

    override fun load(what: CastLoad) {
        val path = tvs.give(tv, what.url) ?: throw CannotBeSent(NOT_FROM_THE_PI)
        there.load(
            CastLoad(
                path,
                what.contentType,
                what.title,
                what.startAtMs,
                what.picture,
                playWhatYouCan = what.playWhatYouCan,
            ),
        )
    }

    override val outOfTouch: Boolean get() = there.reading()?.let { it.isOld() && it !== lostAt } == true

    override fun reading(): CastReading? {
        val last = there.reading()
        return when {
            last == null || !last.playing || !last.isOld() -> last
            last === lostAt -> last.standingStillAt(last.positionMs)
            else -> last.standingStillAt(last.positionAt(tvs.clock()))
        }
    }

    private fun CastReading.isOld(): Boolean = tvs.clock() - atMs > OLD_AFTER_MS

    private fun CastReading.standingStillAt(positionMs: Long) =
        CastReading(positionMs, durationMs, playing = false, atMs = tvs.clock(), isOwnGuess = true, rate = rate)

    companion object {
        const val OLD_AFTER_MS = 15_000L
        const val NOT_FROM_THE_PI = "its address is not one a TV away from home can fetch"
        const val SOUND_ONLY = "📶 Only the sound for now: films straight from home come later"
    }
}
