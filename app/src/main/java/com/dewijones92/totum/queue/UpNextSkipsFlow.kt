package com.dewijones92.totum.queue

import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val SAID = LogOnChange("advance")

internal fun PlaybackQueue.watchUpNextSkips(): Flow<Map<MediaItemId, SkipWhy>> =
    upNextSkipsFlow(state, nowPlaying, passOverChanges, passOver)

internal fun upNextSkipsFlow(
    snapshots: Flow<QueueSnapshot>,
    playing: Flow<PlayableItem?>,
    passOverChanges: Flow<Any?>,
    passOver: (PlayableItem) -> String?,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    changes: LogOnChange = SAID,
): Flow<Map<MediaItemId, SkipWhy>> =
    combine(snapshots, playing, passOverChanges) { snapshot, nowPlaying, _ -> snapshot to nowPlaying }
        .conflate()
        .map { (snapshot, nowPlaying) ->
            val upNext = snapshot.upNext
            upNextSkips(upNext, nowPlaying?.item, passOver).also { skipped ->
                changes.log(
                    "up-next-skips",
                    "up next: ${skipped.size} of ${upNext.size} will be skipped on moving on " +
                        "[finished=${skipped.values.count { it is SkipWhy.PassedOver }} " +
                        "otherKind=${skipped.values.count { it is SkipWhy.OtherKind }} " +
                        "playing=${nowPlaying?.item?.id?.value}]",
                )
            }
        }
        .distinctUntilChanged()
        .flowOn(dispatcher)
