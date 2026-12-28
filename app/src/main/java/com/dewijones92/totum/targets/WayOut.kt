package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.comesInOneSize
import com.dewijones92.totum.domain.keptOnTheHomeServer
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.TrackKind

internal sealed interface WayOut {
    data class PlayOn(val option: PlayOnOption) : WayOut

    data class FetchCopy(val maxHeight: Int) : WayOut
}

internal val WayOut.comesBeforeListen: Boolean
    get() = (this is WayOut.PlayOn && option.power == TargetPower.ON) || this is WayOut.FetchCopy

internal data class WayOutFacts(
    val heldAtHome: Boolean,
    val downloaded: Boolean,
    val options: List<PlayOnOption>,
    val reach: Int?,
    val saidNoSmaller: Boolean = false,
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
    val reach = facts.reach?.takeIf { facts.downloaded && problem.tooLargeFor(it) }
    return reach?.takeUnless { noSmallerCopy(item, facts) }?.let { WayOut.FetchCopy(it) }
}

private fun PlaybackProblem.CannotDecode.tooLargeFor(reach: Int): Boolean =
    track == TrackKind.VIDEO && (height ?: 0) > reach

private fun noSmallerCopy(item: PlayableItem, facts: WayOutFacts): Boolean = item.comesInOneSize || facts.saidNoSmaller

internal fun lacksASmallerCopy(problem: PlaybackProblem, item: PlayableItem, facts: WayOutFacts): Boolean {
    val tooLarge = facts.reach?.let { (problem as? PlaybackProblem.CannotDecode)?.tooLargeFor(it) } == true
    return tooLarge && facts.downloaded && noSmallerCopy(item, facts)
}
