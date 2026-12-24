package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.keptOnTheHomeServer
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.TrackKind

internal sealed interface WayOut {
    data class PlayOn(val option: PlayOnOption) : WayOut

    data class FetchCopy(val maxHeight: Int) : WayOut
}

internal val WayOut.comesBeforeListen: Boolean
    get() = this is WayOut.PlayOn && option.power == TargetPower.ON

internal data class WayOutFacts(
    val heldAtHome: Boolean,
    val downloaded: Boolean,
    val options: List<PlayOnOption>,
    val reach: Int?,
)

internal fun wayOutOf(problem: PlaybackProblem, item: PlayableItem?, facts: WayOutFacts): WayOut? {
    val decode = problem as? PlaybackProblem.CannotDecode
    val silent = problem is PlaybackProblem.NoDecoderForSound && problem.instead == null
    if (item == null || decode == null && !silent) return null
    return homeDeviceFor(problem, item, facts)?.let { WayOut.PlayOn(it) }
        ?: decode?.let { smallerCopy(it, item, facts) }
}

private fun homeDeviceFor(problem: PlaybackProblem, item: PlayableItem, facts: WayOutFacts): PlayOnOption? {
    if (!facts.heldAtHome && !item.item.keptOnTheHomeServer) return null
    val soundAlone = !problem.isPicture && item.picture == Picture.NO
    val ready = facts.options.filter {
        !it.isPhone && it.plays.refusal(item) == null && (soundAlone || it.target.kind.hasPicture)
    }
    return ready.firstOrNull { it.power != TargetPower.ASLEEP } ?: ready.firstOrNull()
}

private fun smallerCopy(problem: PlaybackProblem.CannotDecode, item: PlayableItem, facts: WayOutFacts): WayOut? {
    val fetchable = problem.track == TrackKind.VIDEO && facts.downloaded && !item.item.keptOnTheHomeServer
    val reach = facts.reach?.takeIf { fetchable && (problem.height ?: 0) > it }
    return reach?.let { WayOut.FetchCopy(it) }
}
