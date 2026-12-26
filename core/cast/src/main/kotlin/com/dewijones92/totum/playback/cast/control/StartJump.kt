package com.dewijones92.totum.playback.cast.control

public const val KEPT_PLACE_HOLDS_MS: Long = 120_000L

public fun startedFromTheBeginning(device: String, wantedMs: Long): String =
    "⚠️ $device started this from the beginning, it did not go to " +
        UpnpTime.format(wantedMs).removePrefix("0:").removePrefix("0")

internal class StartJump(val wantedMs: Long, private val fromMs: Long) {
    enum class Verdict { WAIT, THERE, AGAIN, MISSED }

    var sent = 1
        private set
    private var firstToldMs: Long? = null
    private var playedMs = 0L
    private var playingAtMs: Long? = null

    fun heard(seen: RendererSnapshot, nowMs: Long): Verdict = when {
        !seen.tellsItsPlace -> Verdict.WAIT
        !isShortAt(seen.positionMs) -> Verdict.THERE
        !hasPlayedOnFromThere(seen, nowMs) -> Verdict.WAIT
        sent == MOST -> Verdict.MISSED
        else -> Verdict.AGAIN.also { sentAgain() }
    }

    private fun isShortAt(toldMs: Long): Boolean {
        val missingMs = wantedMs - toldMs
        return missingMs > SLACK_MS && (missingMs > A_PICTURE_EARLY_MS || toldMs - fromMs < (wantedMs - fromMs) / 2)
    }

    private fun hasPlayedOnFromThere(seen: RendererSnapshot, nowMs: Long): Boolean {
        val playing = seen.state == RendererState.PLAYING
        if (playing) playingAtMs?.let { playedMs += (nowMs - it).coerceAtLeast(0) }
        playingAtMs = nowMs.takeIf { playing }
        if (!playing) return false
        val first = firstToldMs ?: seen.positionMs.also { firstToldMs = it }
        return seen.positionMs > first && playedMs >= PLAYS_ON_MS
    }

    private fun sentAgain() {
        sent++
        firstToldMs = null
        playedMs = 0L
        playingAtMs = null
    }

    private companion object {
        const val MOST = 3
        const val SLACK_MS = 5_000L
        const val A_PICTURE_EARLY_MS = 15_000L
        const val PLAYS_ON_MS = 2_000L
    }
}
