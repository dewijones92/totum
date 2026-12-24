package com.dewijones92.totum.data.home

import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PiSays

/** What this phone knows of the files on the Pi: only for saying where things are, never for acting on one. */
public sealed interface PiKnowledge {
    public data object NoPi : PiKnowledge

    /** Nothing is remembered, and the first answer of this run is still on its way. */
    public data object Asking : PiKnowledge

    public data object NotHeard : PiKnowledge

    /**
     * [fromDisk]: a list kept from an earlier run. The Pi has not answered in this one.
     * [stillAsking]: and its first answer is still on its way.
     */
    public data class Heard(
        val jobs: Map<MediaItemId, HomeJob>,
        val fromDisk: Boolean,
        val stillAsking: Boolean = false,
    ) : PiKnowledge

    public fun about(idOnThePi: MediaItemId): PiSays = when (this) {
        NoPi -> PiSays.NoPi
        Asking -> PiSays.Asking
        NotHeard -> PiSays.NotHeard
        is Heard -> jobs[idOnThePi]?.says(fromDisk, stillAsking) ?: PiSays.HasNothing
    }

    public val finished: List<HomeJob>
        get() = (this as? Heard)?.jobs?.values?.filter { it.state == HomeJobState.DONE }.orEmpty()
}

private fun HomeJob.says(fromDisk: Boolean, stillAsking: Boolean): PiSays = when {
    state == HomeJobState.DONE -> PiSays.HasIt(
        form = if (audioOnly) CopyForm.SOUND else CopyForm.VIDEO,
        height = height,
        bytes = bytes.takeIf { it > 0 },
    )
    !busy && !retrying -> PiSays.HasNothing
    stillAsking -> PiSays.Asking
    fromDisk -> PiSays.NotHeard
    else -> PiSays.OnItsWay
}
