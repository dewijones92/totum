package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.discover.DiscoverArtist
import com.dewijones92.totum.data.discover.DiscoverPick
import com.dewijones92.totum.data.discover.DiscoverStep
import com.dewijones92.totum.data.discover.DiscoverWalk
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.delay

internal const val DISCOVER_RETRY_PAUSE_MS = 3_000L

internal class CreditedWalk(val artist: DiscoverArtist, val walk: DiscoverWalk, val step: DiscoverStep)

internal suspend fun firstWalk(
    engine: Discover,
    seed: DiscoverSeed,
    first: DiscoverArtist,
    progress: Operations.Progress?,
): CreditedWalk {
    val walk = engine.walkFrom(first, seed.title)
    var found = 0
    val onPick: (DiscoverPick) -> Unit = { progress?.report(found = ++found) }
    var step = engine.step(walk, DiscoverWalk.PAGES_PER_TOP_UP, onPick)
    if (step.picks.isEmpty() && step.failure != null) {
        Diag.warn(
            "discover",
            "\"$DISCOVER_MARK from ${seed.title}\": YouTube Music did not answer (${step.failure}); " +
                "trying once more",
        )
        delay(DISCOVER_RETRY_PAUSE_MS)
        step = engine.step(walk, DiscoverWalk.PAGES_PER_TOP_UP, onPick)
    }
    val seedListsNobody = step.picks.isEmpty() && step.failure == null && walk.seedSimilarCount == 0
    if (seedListsNobody) creditedArtistWalk(engine, seed, first, onPick)?.let { return it }
    return CreditedWalk(first, walk, step)
}

private suspend fun creditedArtistWalk(
    engine: Discover,
    seed: DiscoverSeed,
    tried: DiscoverArtist,
    onPick: (DiscoverPick) -> Unit,
): CreditedWalk? {
    for (other in engine.otherCredits(seed, tried)) {
        val walk = engine.walkFrom(other, seed.title)
        val step = engine.step(walk, DiscoverWalk.PAGES_PER_TOP_UP, onPick)
        Diag.log(
            "discover",
            "\"${seed.title}\": credited artist ${other.name} (${other.id}) gave ${step.picks.size} " +
                "song(s), reason=${step.reason}",
        )
        if (step.picks.isNotEmpty()) return CreditedWalk(other, walk, step)
    }
    return null
}
