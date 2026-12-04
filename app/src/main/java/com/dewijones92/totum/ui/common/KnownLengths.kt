package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.wantsALength
import com.dewijones92.totum.durations.LengthBackfill
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Duration

internal val LocalLengthBackfill = staticCompositionLocalOf<LengthBackfill?> { null }

@Composable
internal fun MediaItem.rowFace(): ItemFace {
    val face = face()
    if (face.shielded) return face
    val length = shownLength(this) ?: return face
    return if (face.duration == null) face.copy(duration = length) else face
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
    val learned by remember(backfill, id) {
        backfill.known.map { it[id.value] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = backfill.knownLength(id.value))
    return item.duration ?: learned
}

private fun LengthBackfill.knownLength(id: String): Duration? = known.value[id]
