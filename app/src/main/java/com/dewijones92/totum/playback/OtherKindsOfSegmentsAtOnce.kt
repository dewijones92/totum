package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.inWords
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * Other kinds of segments chosen in Settings count for what plays now (ADR 351). They count for all that starts after
 * that too, because its segments may have been looked up before the change.
 */
internal class OtherKindsOfSegmentsAtOnce(
    private val kinds: Flow<Set<SkipCategory>>,
    private val nowPlaying: Flow<PlayableItem?>,
    private val controller: PlaybackController,
    private val lookUp: suspend (PlayableItem) -> List<SkipSegment>?,
) {
    suspend fun watch(): Unit = kinds.distinctUntilChanged().drop(1).collectLatest { wanted ->
        whatPlays().collectLatest { item ->
            val known = controller.state.value?.skipSegments.orEmpty()
            Diag.log(
                "sponsorblock",
                "dewidebug ${item.item.id.value}: to skip ${wanted.map { it.id }.sorted()} now, had ${known.inWords()}",
            )
            keep(item, known, known.of(wanted))
            lookUp(item)?.let { found -> keep(item, controller.state.value?.skipSegments.orEmpty(), found.of(wanted)) }
        }
    }

    private fun whatPlays(): Flow<PlayableItem> {
        val ids = controller.state.map { it?.itemId }.distinctUntilChanged()
        return combine(ids, nowPlaying) { id, item -> item?.takeIf { it.item.id == id } }
            .filterNotNull()
            .distinctUntilChangedBy { it.item.id }
    }

    private fun keep(item: PlayableItem, had: List<SkipSegment>, now: List<SkipSegment>) {
        if (now != had) controller.updateSkipSegments(item.item.id, now)
    }

    /** What has no kind was not chosen by one either. */
    private fun List<SkipSegment>.of(wanted: Set<SkipCategory>) =
        filter { it.category == null || it.category in wanted }
}
