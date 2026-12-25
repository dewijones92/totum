package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.queue.RefusedTap
import com.dewijones92.totum.targets.WayOut
import com.dewijones92.totum.targets.WayOutFacts
import com.dewijones92.totum.targets.lacksASmallerCopy
import com.dewijones92.totum.targets.wayOutOf

internal class RefusalWays(
    private val options: () -> List<PlayOnOption>,
    private val heldAtHome: (PlayableItem) -> Boolean,
    private val reach: (String) -> Int?,
    private val playOn: (PlayableItem, PlayOnOption) -> Unit,
    private val fetchCopy: (PlayableItem, Int) -> Unit,
    private val saidNoSmaller: (MediaItemId) -> Boolean = { false },
) {
    fun reachOf(problem: PlaybackProblem.CannotDecode): Int? {
        val asked = problem.codecs?.takeIf { VideoCodecFamily.of(it) != null } ?: problem.codecFamily?.prefixes?.first()
        return asked?.let(reach)
    }

    fun wayOut(tap: RefusedTap, isDownloaded: (MediaItemId) -> Boolean): WayOut? {
        val problem = tap.problem ?: return null
        val item = tap.item ?: return null
        val facts = factsOf(problem, item, isDownloaded)
        val way = wayOutOf(problem, item, facts)
        Diag.log(
            "ui",
            "way out of \"${tap.title}\" [$problem reach=${facts.reach}p " +
                "atHome=${facts.heldAtHome} downloaded=${facts.downloaded} " +
                "saidNoSmaller=${facts.saidNoSmaller}] -> ${way ?: "none offered"}",
        )
        return way
    }

    fun lacksASmallerCopy(tap: RefusedTap, isDownloaded: (MediaItemId) -> Boolean): Boolean {
        val problem = tap.problem ?: return false
        val item = tap.item ?: return false
        return lacksASmallerCopy(problem, item, factsOf(problem, item, isDownloaded))
    }

    private fun factsOf(problem: PlaybackProblem, item: PlayableItem, isDownloaded: (MediaItemId) -> Boolean) =
        WayOutFacts(
            heldAtHome = heldAtHome(item),
            downloaded = isDownloaded(item.item.id),
            options = options(),
            reach = (problem as? PlaybackProblem.CannotDecode)?.let(::reachOf),
            saidNoSmaller = saidNoSmaller(item.item.id),
        )

    fun take(way: WayOut, item: PlayableItem) {
        when (way) {
            is WayOut.PlayOn -> playOn(item, way.option)
            is WayOut.FetchCopy -> fetchCopy(item, way.maxHeight)
        }
    }
}
