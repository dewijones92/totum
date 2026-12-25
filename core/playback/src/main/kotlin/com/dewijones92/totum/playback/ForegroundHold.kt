package com.dewijones92.totum.playback

internal data class ForegroundReport(val wrong: Boolean, val line: String)

internal class ForegroundHold(
    private val windowMs: Long,
    private val now: () -> Long,
) {
    private enum class Asked { TO_LEAVE, BY_MEDIA3, BY_THE_HOLD }

    private enum class Told { NOTHING, KEPT, REFUSED }

    private var lastPlayingAtMs: Long? = null
    private var asked = Asked.TO_LEAVE
    private var told = Told.NOTHING
    private var readyToPlay = false
    private var facts = ""

    fun playing(isPlaying: Boolean) {
        lastPlayingAtMs = now()
        if (isPlaying) told = Told.NOTHING
    }

    fun msUntilRelease(): Long = lastPlayingAtMs?.let { (it + windowMs - now()).coerceAtLeast(0) } ?: 0

    fun startInForeground(mediaWants: Boolean, hasItem: Boolean, stopped: Boolean): Boolean {
        readyToPlay = hasItem && !stopped
        asked = when {
            mediaWants -> Asked.BY_MEDIA3
            readyToPlay && msUntilRelease() > 0 -> Asked.BY_THE_HOLD
            else -> Asked.TO_LEAVE
        }
        facts = "item=$hasItem stopped=$stopped " +
            "sinceLastPlayed=${lastPlayingAtMs?.let { "${(now() - it) / MS_PER_MINUTE}m" } ?: "never"}"
        return asked != Asked.TO_LEAVE
    }

    fun report(inForeground: Boolean): ForegroundReport? {
        val before = told
        told = when {
            asked == Asked.TO_LEAVE -> Told.NOTHING
            !inForeground -> if (readyToPlay) Told.REFUSED else Told.NOTHING
            asked == Asked.BY_THE_HOLD -> Told.KEPT
            else -> Told.NOTHING
        }
        return when {
            told == before -> null
            told == Told.KEPT -> ForegroundReport(
                wrong = false,
                "keeping the service in the foreground while paused for another " +
                    "${msUntilRelease() / MS_PER_MINUTE}m " +
                    "(Media3 alone leaves after 10m, and Android may refuse to restart it from the background)",
            )
            told == Told.REFUSED -> ForegroundReport(
                wrong = true,
                "the service is NOT in the foreground though it was asked to be [asked=$asked $facts]",
            )
            asked == Asked.TO_LEAVE -> ForegroundReport(
                wrong = inForeground,
                "letting the service leave the foreground [$facts]; in the foreground=$inForeground",
            )
            else -> null
        }
    }

    private companion object {
        const val MS_PER_MINUTE = 60_000L
    }
}
