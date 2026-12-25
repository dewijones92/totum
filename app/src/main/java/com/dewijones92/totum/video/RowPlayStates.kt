package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.accountAwarePlayState
import com.dewijones92.totum.innertube.feeds.AccountProgress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus

/**
 * One read of the saved places and one merge with the account's, for everybody who follows them.
 *
 * [saved] and [rows] say nothing until the first read has landed; [savedNow] and [rowsNow] are empty until then.
 */
class RowPlayStates(
    savedHere: Flow<Map<MediaItemId, PlayState>>,
    watched: Flow<Map<String, AccountProgress>>,
    reconciled: Flow<Map<MediaItemId, Long>>,
    scope: CoroutineScope,
    work: CoroutineDispatcher = Dispatchers.Default,
) {
    private val sharing = scope + work

    val saved: SharedFlow<Map<MediaItemId, PlayState>> =
        savedHere.readAgainOnFailure("the saved places")
            .conflate()
            .shareIn(sharing, SharingStarted.Eagerly, replay = 1)

    val savedNow: StateFlow<Map<MediaItemId, PlayState>> =
        saved.stateIn(sharing, SharingStarted.Eagerly, emptyMap())

    val rows: SharedFlow<Map<MediaItemId, PlayState>> =
        combine(saved, watched, reconciled.readAgainOnFailure("the used places")) { local, remote, alreadyUsed ->
            // One rule, the same one resume uses. Dropping Unplayed keeps the map to items with news.
            (local.keys + remote.keys.map(::MediaItemId)).associateWith { id ->
                val account = remote[id.value]
                accountAwarePlayState(local[id], account?.positionMs, account?.durationMs, alreadyUsed[id])
            }.filterValues { it != PlayState.Unplayed }
        }.conflate().shareIn(sharing, SharingStarted.Eagerly, replay = 1)

    val rowsNow: StateFlow<Map<MediaItemId, PlayState>> =
        rows.stateIn(sharing, SharingStarted.Eagerly, emptyMap())

    private fun <T> Flow<T>.readAgainOnFailure(what: String): Flow<T> = retry { cause ->
        Diag.warn("playback", "dewidebug $what could not be read for the rows; again in ${READ_AGAIN_MS}ms", cause)
        delay(READ_AGAIN_MS)
        true
    }

    private companion object {
        const val READ_AGAIN_MS = 5_000L
    }
}
