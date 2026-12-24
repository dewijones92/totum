package com.dewijones92.totum.playback.cast.control

public sealed interface PauseVerdict {
    public data object Agrees : PauseVerdict

    public data class Wait(val why: String) : PauseVerdict

    public data class Follow(val playing: Boolean) : PauseVerdict
}

public class PauseMirror(
    private val clock: () -> Long,
    private val settleMs: Long = SETTLE_MS,
) {
    @Volatile
    private var askedAtMs: Long? = null

    @Volatile
    private var playedSinceLoad = false

    public fun loaded() {
        playedSinceLoad = false
        asked()
    }

    public fun asked() {
        askedAtMs = clock()
    }

    public fun told(playing: Boolean?) {
        if (playing == true) playedSinceLoad = true
    }

    public fun judge(devicePlays: Boolean?, believedPlaying: Boolean): PauseVerdict {
        told(devicePlays)
        if (devicePlays == null || devicePlays == believedPlaying) return PauseVerdict.Agrees
        val sinceAskedMs = askedAtMs?.let { clock() - it }
        return when {
            sinceAskedMs != null && sinceAskedMs < settleMs ->
                PauseVerdict.Wait("Totum asked it for something ${sinceAskedMs}ms ago, so this may be from before")
            !devicePlays && !playedSinceLoad ->
                PauseVerdict.Wait("it has not played since the load, so this may be it getting ready")
            else -> PauseVerdict.Follow(devicePlays)
        }
    }

    public companion object {
        public const val SETTLE_MS: Long = 4_000L
    }
}
