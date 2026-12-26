package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.isLive
import com.dewijones92.totum.data.targets.shownLengthMs
import com.dewijones92.totum.data.targets.skipSegments
import com.dewijones92.totum.data.targets.toQueueEntry
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SubtitleChoice
import java.util.Locale

internal fun TargetState.playingItem(): MediaItem? = current?.toQueueEntry()?.item?.item

internal fun TargetState.playingKind(): MediaKind? = current?.toQueueEntry()?.item?.pillar

internal fun TargetState.stillToCome(): List<IndexedValue<TargetEntry>> = entries.withIndex()
    .drop(at + 1)
    .filter { it.value.toQueueEntry() != null }

internal fun TargetState.toPlaybackState(face: ItemFace): PlaybackState? {
    val queued = current?.toQueueEntry()?.item ?: return null
    val item = queued.item
    return PlaybackState(
        itemId = item.id,
        title = face.title,
        artist = item.author.takeUnless { face.shielded },
        publisher = item.publisher.takeUnless { face.shielded },
        artworkUrl = face.artworkUrl?.value,
        viewsText = item.viewsText.takeUnless { face.shielded },
        publishedText = item.publishedText.takeUnless { face.shielded },
        publishedAt = item.publishedAt.takeUnless { face.shielded },
        kind = queued.pillar,
        description = item.description.takeUnless { face.shielded },
        isPlaying = playing && !starting,
        positionMs = positionMs.coerceAtLeast(0),
        durationMs = shownLengthMs,
        speed = 1f,
        hasVideo = false,
        isBuffering = starting,
        wantsToPlay = playing || starting,
        live = isLive,
        skipSilence = sound.skipSilence,
        volumeBoost = sound.boost,
        subtitleChoices = captions.offered.map { SubtitleChoice(it, languageLabel(it)) },
        subtitleLanguage = captions.shown,
        skipSegments = skipSegments,
        contentKind = item.contentKind,
        shielded = face.shielded,
        sending = sending,
    )
}

internal fun languageLabel(code: String): String {
    val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault())
    return name.takeIf { it.isNotBlank() }?.replaceFirstChar { it.titlecase(Locale.getDefault()) } ?: code
}
