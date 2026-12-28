package com.dewijones92.totum.playback.cast.control

/** An address that ran out is asked for anew once. When the new one is turned away too, it is not its age. */
public class FreshAddressOnce(private val now: () -> Long = System::currentTimeMillis) {
    private var lastFor: String? = null
    private var lastAtMs = 0L

    @Synchronized
    public fun isDue(mediaId: String): Boolean {
        if (mediaId == lastFor && now() - lastAtMs < AGAIN_AFTER_MS) return false
        lastFor = mediaId
        lastAtMs = now()
        return true
    }

    public companion object {
        public const val AGAIN_AFTER_MS: Long = 10 * 60_000L
    }
}
