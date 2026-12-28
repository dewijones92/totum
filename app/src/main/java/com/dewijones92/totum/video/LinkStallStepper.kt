package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.LinkCarries
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.cast.CastStallJudge
import com.dewijones92.totum.playback.cast.CastStallJudge.Kind
import com.dewijones92.totum.playback.cast.StallsBeforeStepDown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class LinkStallStepper(
    private val playing: (mediaId: String) -> LinkRung?,
    private val measuredKbps: () -> Int?,
    private val stepDown: (mediaId: String, kbps: Int?, why: String) -> PictureRung?,
    private val announce: (PictureRung) -> Unit,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val judge = CastStallJudge(StallsBeforeStepDown(clockMs), clockMs, who = "this device")
    private var item: String? = null
    private var waiting = false
    private var starved = false
    private var lastAtMs = 0L
    private var lastPositionMs = 0L

    @Volatile
    private var stalledAtMs = NEVER

    fun stalledLately(): Boolean = stalledAtMs != NEVER && clockMs() - stalledAtMs < LATELY_MS

    fun follow(scope: CoroutineScope, states: Flow<PlaybackState?>): Job = scope.launch {
        states.collectLatest { state ->
            check(state)
            while (state?.isBuffering == true) {
                delay(TICK_MS)
                check(state)
            }
        }
    }

    fun check(state: PlaybackState?) {
        if (state == null || !showsAPictureHere(state)) {
            forget()
            return
        }
        val id = state.itemId.value
        if (id != item) {
            forget()
            item = id
            judge.itemChanged(id)
        }
        noteMoves(state)
        if (!state.wantsToPlay || !state.isBuffering) {
            waiting = false
            if (state.wantsToPlay) judge.ready()
            return
        }
        verdictOn(id, state)?.let { act(id, state, it) }
    }

    private fun showsAPictureHere(state: PlaybackState): Boolean {
        val pictureIsOff = !state.hasVideo || state.picturePark
        return !pictureIsOff && !state.onCastDevice && !state.hasEnded
    }

    private fun forget() {
        item = null
        waiting = false
    }

    private fun noteMoves(state: PlaybackState) {
        val now = clockMs()
        val furthest = lastPositionMs + (now - lastAtMs) * FASTEST + SLACK_MS
        val jumped = state.positionMs < lastPositionMs - SLACK_MS || state.positionMs > furthest
        if (!state.wantsToPlay || jumped) judge.moved()
        lastAtMs = now
        lastPositionMs = state.positionMs
    }

    private fun verdictOn(id: String, state: PlaybackState): CastStallJudge.Verdict? {
        if (waiting) return if (starved) judge.tick(id, state.positionMs, playWhenReady = true) else null
        waiting = true
        starved = state.bufferedPositionMs - state.positionMs < STARVED_UNDER_MS
        if (!starved) return null
        return judge.buffering(id, state.positionMs, playWhenReady = true)
    }

    private fun act(id: String, state: PlaybackState, verdict: CastStallJudge.Verdict) {
        if (verdict.kind == Kind.NOTHING) return
        val kbps = measuredKbps()
        val now = playing(id)
        Diag.log(
            "playback",
            "${verdict.why} [link ${kbps?.let { "${it}kbps" } ?: "not measured"}, picture ${now?.text ?: "unknown"}, " +
                "${state.bufferedPositionMs - state.positionMs}ms in hand]",
        )
        val stalled = verdict.kind == Kind.FIRST_STALL || verdict.kind == Kind.STEP_DOWN
        if (!stalled) return
        stalledAtMs = clockMs()
        val tooMuch = now != null && kbps != null && !LinkCarries.fits(now.kbps, kbps)
        val why = when {
            verdict.kind == Kind.STEP_DOWN -> "it keeps stalling"
            tooMuch -> "it stalled and the link does not carry this picture"
            else -> return
        }
        val lower = stepDown(id, kbps, why) ?: return
        judge.afterStepDown()
        waiting = false
        announce(lower)
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE
        const val TICK_MS = 1_000L
        const val LATELY_MS = 600_000L
        const val STARVED_UNDER_MS = 1_000L
        const val SLACK_MS = 1_500L
        const val FASTEST = 4
    }
}
