package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.wantsALength
import com.dewijones92.totum.durations.LengthBackfill
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal val LocalLengthBackfill = staticCompositionLocalOf<LengthBackfill?> { null }

@Composable
internal fun MediaItem.rowFace(): ItemFace {
    val face = face()
    if (face.shielded) return face
    val length = shownLength(this) ?: return face
    return if (face.duration == null) face.copy(duration = length) else face
}

@Composable
internal fun MediaItem.lengthChipLabel(face: ItemFace): String? =
    durationLabel(face).takeUnless { liveNow(id, contentKind) }

@Composable
internal fun PlaybackState.lengthChipLabel(): String? {
    if (shielded || live || liveNow(itemId, contentKind)) return null
    val own = durationMs?.milliseconds
    val learned = learnedLength(itemId)
    return (own ?: learned)?.let(::formatClock)
}

@Composable
internal fun shownLength(item: MediaItem): Duration? {
    val backfill = LocalLengthBackfill.current ?: return item.duration
    val id = item.id
    val wants = item.wantsALength
    if (wants) {
        DisposableEffect(backfill, id) {
            backfill.rowShown(item)
            onDispose { backfill.rowGone(id.value) }
        }
    }
    val learned = learnedLength(id)
    return item.duration ?: learned
}

@Composable
internal fun learnedLength(id: MediaItemId): Duration? {
    val backfill = LocalLengthBackfill.current ?: return null
    val learned by remember(backfill, id) {
        backfill.known.map { it[id.value] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = backfill.knownLength(id.value))
    return learned
}

private fun LengthBackfill.knownLength(id: String): Duration? = known.value[id]
