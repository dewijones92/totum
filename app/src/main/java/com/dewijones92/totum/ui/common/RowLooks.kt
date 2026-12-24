package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.video.LiveState
import com.dewijones92.totum.video.LiveTag
import com.dewijones92.totum.video.liveTagOf
import com.dewijones92.totum.video.videoIdOf
import kotlin.time.Duration

internal fun ItemFace.withLearnedLength(learned: Duration?): ItemFace =
    if (shielded || duration != null || learned == null) this else copy(duration = learned)

internal fun lengthChipText(face: ItemFace, live: Boolean): String? = durationLabel(face).takeUnless { live }

internal fun liveTagIn(states: Map<String, LiveState>, id: MediaItemId, kind: MediaContentKind): LiveTag? =
    liveTagOf(kind, videoIdOf(id)?.let(states::get))

internal fun liveNowIn(states: Map<String, LiveState>, id: MediaItemId, kind: MediaContentKind): Boolean =
    liveTagIn(states, id, kind) == LiveTag.Live
