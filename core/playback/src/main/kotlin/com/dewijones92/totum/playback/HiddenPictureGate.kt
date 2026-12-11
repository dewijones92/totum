package com.dewijones92.totum.playback

internal class HiddenPictureGate(private val graceMs: Long = GRACE_MS) {

    data class Look(
        val nowMs: Long,
        val surfaceAttached: Boolean,
        val thisPlayerIsTheOneInUse: Boolean,
        val itemHasNoPicture: Boolean,
        val streamHasVideoTrack: Boolean,
    )

    sealed interface Move {
        val why: String

        data class Off(val noSurfaceMs: Long) : Move {
            override val why: String get() = "no surface for ${noSurfaceMs}ms"
        }

        data class On(override val why: String) : Move
    }

    var off: Boolean = false
        private set

    private var noSurfaceSinceMs: Long? = null
    private var eligibleAtLastLook = false

    fun look(look: Look): Move? {
        val whyNot = whyNotEligible(look)
        if (look.surfaceAttached) {
            noSurfaceSinceMs = null
        } else if (noSurfaceSinceMs == null) {
            noSurfaceSinceMs = look.nowMs
        }
        eligibleAtLastLook = whyNot == null
        if (off) return backOn(look, whyNot)
        val since = noSurfaceSinceMs ?: return null
        val hiddenForMs = look.nowMs - since
        if (whyNot != null || hiddenForMs < graceMs) return null
        off = true
        return Move.Off(hiddenForMs)
    }

    fun nextLookInMs(nowMs: Long): Long? {
        if (off || !eligibleAtLastLook) return null
        val since = noSurfaceSinceMs ?: return null
        return (since + graceMs - nowMs).coerceAtLeast(0)
    }

    fun itemChanged() {
        off = false
        noSurfaceSinceMs = null
    }

    private fun backOn(look: Look, whyNot: String?): Move.On? {
        val why = if (look.surfaceAttached) "a surface returned" else whyNot
        if (why == null) return null
        off = false
        return Move.On(why)
    }

    private fun whyNotEligible(look: Look): String? = when {
        !look.thisPlayerIsTheOneInUse -> "another player is in use (a cast, Pi or TV target)"
        look.itemHasNoPicture -> "the item has no picture"
        !look.streamHasVideoTrack -> "the stream has no video track"
        else -> null
    }

    companion object {
        const val GRACE_MS: Long = 3_000L

        fun hasVideo(trackSelected: Boolean, parked: Boolean): Boolean = trackSelected || parked
    }
}
