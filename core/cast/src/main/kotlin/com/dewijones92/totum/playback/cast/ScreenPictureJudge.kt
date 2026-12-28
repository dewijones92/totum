package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.playback.cast.CastStallJudge.Kind

public data class ScreenStep(val to: LinkRung, val up: Boolean, val why: String)

public class ScreenPictureJudge(
    private val now: () -> Long = System::currentTimeMillis,
    private val note: (String) -> Unit = {},
) {
    private class Seen(val atMs: Long, val positionMs: Long, val aheadMs: Long)

    private val stalls = CastStallJudge(StallsBeforeStepDown(now), now, who = "the page")
    private val lately = ArrayDeque<Seen>()
    private var load = NONE
    private var bufferingSinceMs = NONE
    private var troubleAtMs = now()
    private var steppedUpAtMs = NONE
    private var calmWantedMs = CALM_MS
    private var asked: LinkRung? = null
    private var askedAtMs = NONE
    private var nothingLowerSaid = false

    @Synchronized
    public fun heard(flow: ScreenFlow): ScreenStep? {
        if (flow.load != load) begin(flow.load)
        if (!flow.playing || flow.stuck) {
            rest()
            return null
        }
        if (jumped(flow)) {
            stalls.moved()
            lately.clear()
        }
        val verdict = verdictOn(flow)
        val step = if (stillChanging(flow)) null else down(flow, verdict) ?: up(flow)
        remember(flow)
        return step?.also { asks(it) }
    }

    private fun begin(newLoad: Long) {
        load = newLoad
        stalls.itemChanged("load $newLoad")
        lately.clear()
        bufferingSinceMs = NONE
        asked = null
        nothingLowerSaid = false
    }

    private fun rest() {
        stalls.moved()
        lately.clear()
        bufferingSinceMs = NONE
    }

    private fun jumped(flow: ScreenFlow): Boolean {
        val last = lately.lastOrNull() ?: return false
        val furthest = last.positionMs + (now() - last.atMs) * FASTEST + SLACK_MS
        return flow.positionMs < last.positionMs - SLACK_MS || flow.positionMs > furthest
    }

    private fun verdictOn(flow: ScreenFlow): CastStallJudge.Verdict? {
        val name = "load ${flow.load}"
        if (!flow.buffering) {
            if (bufferingSinceMs != NONE) {
                note("$name: the page plays again after waiting ${now() - bufferingSinceMs}ms (${flow.inShort})")
            }
            bufferingSinceMs = NONE
            stalls.ready()
            return null
        }
        if (bufferingSinceMs != NONE) return stalls.tick(name, flow.positionMs, playWhenReady = true)
        bufferingSinceMs = now()
        val verdict = stalls.buffering(name, flow.positionMs, playWhenReady = true)
        note("${verdict.why} (${flow.inShort})")
        return verdict
    }

    private fun stillChanging(flow: ScreenFlow): Boolean {
        val wanted = asked ?: return false
        val arrived = flow.height == wanted.rung.height
        if (!arrived && now() - askedAtMs < TAKES_EFFECT_MS) return true
        asked = null
        return false
    }

    private fun down(flow: ScreenFlow, verdict: CastStallJudge.Verdict?): ScreenStep? {
        val playing = flow.picture ?: return null
        val why = whyDown(flow, playing, verdict?.kind ?: Kind.NOTHING) ?: return null
        val lower = LinkCarries.lowerAfterStalls(flow.offered, playing.rung, flow.kbps)
        if (lower == null) {
            if (!nothingLowerSaid) note("load ${flow.load}: $why, but no lower picture is offered (${flow.inShort})")
            nothingLowerSaid = true
            return null
        }
        val justWentUp = steppedUpAtMs != NONE && now() - steppedUpAtMs < HELD_MS
        calmWantedMs = if (justWentUp) (calmWantedMs * 2).coerceAtMost(LONGEST_CALM_MS) else CALM_MS
        stalls.afterStepDown()
        return ScreenStep(lower, up = false, why)
    }

    private fun whyDown(flow: ScreenFlow, playing: LinkRung, kind: Kind): String? {
        val tooMuch = flow.kbps?.let { !LinkCarries.fits(playing.kbps, it) } ?: false
        if (kind == Kind.STEP_DOWN || kind == Kind.FIRST_STALL) troubleAtMs = now()
        return when {
            kind == Kind.STEP_DOWN -> "it keeps stalling"
            kind == Kind.FIRST_STALL && tooMuch -> "it stalled and the link does not carry this picture"
            tooMuch && runsDry(flow) -> "the buffer runs dry and the link does not carry this picture"
            else -> null
        }
    }

    private fun runsDry(flow: ScreenFlow): Boolean {
        val before = lately.firstOrNull() ?: return false
        val falling = now() - before.atMs >= FALLING_FOR_MS && flow.aheadMs < before.aheadMs
        return falling && !flow.restIsHere && flow.aheadMs < THIN_MS
    }

    private fun up(flow: ScreenFlow): ScreenStep? {
        val playing = flow.picture ?: return null
        val measured = flow.kbps ?: return null
        val full = flow.goalMs > 0 && flow.aheadMs * FULL_OF >= flow.goalMs * FULL_PARTS
        val calmMs = now() - troubleAtMs
        val calm = !flow.buffering && calmMs >= calmWantedMs
        if (!calm || !full || flow.restIsHere) return null
        val better = LinkCarries.best(flow.offered, measured)?.takeIf { it.rung.height > playing.rung.height }
            ?: return null
        steppedUpAtMs = now()
        val why = "it has played ${calmMs / MS_PER_S}s without trouble and the link carries more"
        return ScreenStep(better, up = true, why)
    }

    private fun asks(step: ScreenStep) {
        asked = step.to
        askedAtMs = now()
        troubleAtMs = now()
        lately.clear()
    }

    private fun remember(flow: ScreenFlow) {
        lately += Seen(now(), flow.positionMs, flow.aheadMs)
        while (now() - lately.first().atMs > LOOKS_BACK_MS) lately.removeFirst()
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val MS_PER_S = 1_000L
        const val SLACK_MS = 1_500L
        const val FASTEST = 4
        const val THIN_MS = 10_000L
        const val FALLING_FOR_MS = 4_000L
        const val LOOKS_BACK_MS = 6_000L
        const val TAKES_EFFECT_MS = 10_000L
        const val CALM_MS = 60_000L
        const val LONGEST_CALM_MS = 600_000L
        const val HELD_MS = 300_000L
        const val FULL_PARTS = 3
        const val FULL_OF = 4
    }
}
