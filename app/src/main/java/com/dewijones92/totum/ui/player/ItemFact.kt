package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.transfer
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.DeviceMark
import java.time.Instant

sealed interface ItemFact {
    data class Published(val at: Instant?, val text: String?) : ItemFact
    data class Length(val ms: Long) : ItemFact
    data class Views(val text: String) : ItemFact
    data class By(val name: String) : ItemFact
    data class Publisher(val name: String) : ItemFact
    data class Album(val title: String) : ItemFact
    data class Kind(val kind: MediaContentKind, val isVideo: Boolean) : ItemFact
    data object MembersOnly : ItemFact
    data class Chapters(val count: Int) : ItemFact
    data class Subtitles(val languages: List<String>) : ItemFact
    data class Skips(val count: Int) : ItemFact
    data class Copy(val place: CopyPlace, val audioOnly: Boolean, val height: Int?, val bytes: Long?) : ItemFact
    data class Downloading(val transfer: Transfer) : ItemFact
    data class Source(val host: String) : ItemFact
    data class Device(val mark: DeviceMark) : ItemFact
}

enum class CopyPlace { PHONE, PI }

fun itemCopies(phone: DownloadState, phoneBytes: Long?, home: HomeJob?): List<ItemFact.Copy> = buildList {
    (phone as? DownloadState.Downloaded)?.let {
        add(ItemFact.Copy(CopyPlace.PHONE, it.audioOnly, it.height.takeUnless { _ -> it.audioOnly }, phoneBytes))
    }
    home?.takeIf { it.state == HomeJobState.DONE }?.let {
        add(
            ItemFact.Copy(
                CopyPlace.PI,
                it.audioOnly,
                it.height.takeUnless { _ -> it.audioOnly },
                it.bytes.takeIf { bytes -> bytes > 0 },
            ),
        )
    }
}

fun ItemFact.Copy.what(): String = listOfNotNull(
    if (audioOnly) COPY_SOUND else COPY_VIDEO,
    height?.let { "${it}p" },
    bytes?.let(::formatBytes),
).joinToString(SEPARATOR)

fun ItemFact.Copy.placeLabel(): String = when (place) {
    CopyPlace.PHONE -> "📱 On the phone"
    CopyPlace.PI -> "🏠 On the Pi"
}

fun ItemFact.Copy.rowText(): String = when (place) {
    CopyPlace.PHONE -> "📱 ${what()}"
    CopyPlace.PI -> "🏠 On the Pi$SEPARATOR${what()}"
}

fun homeTransferShown(home: HomeJob?, phone: DownloadState): Boolean =
    home != null && home.state != HomeJobState.DONE && phone !is DownloadState.Downloading

private const val COPY_SOUND = "Sound"
private const val COPY_VIDEO = "Video"
private const val SEPARATOR = " · "

fun itemFacts(
    item: MediaItem?,
    state: PlaybackState,
    offline: DownloadState,
    bytes: Long?,
    pagePublished: java.time.Instant? = null,
    home: HomeJob? = null,
    device: DeviceMark? = null,
): List<ItemFact> = listOfNotNull(device?.let(ItemFact::Device)) + whenAndHowLong(item, state, pagePublished) +
    whoAndWhat(item, state) +
    whatPlaybackKnows(item, state, inFlight(offline, home) + itemCopies(offline, bytes, home))

fun inFlight(phone: DownloadState, home: HomeJob?): List<ItemFact.Downloading> =
    (phone as? DownloadState.Downloading)?.let {
        listOf(ItemFact.Downloading(it.transfer(fromPi = home?.state == HomeJobState.DONE)))
    }.orEmpty()

private fun whenAndHowLong(
    item: MediaItem?,
    state: PlaybackState,
    pagePublished: java.time.Instant?,
): List<ItemFact> = buildList {
    val publishedAt = item?.publishedAt ?: state.publishedAt ?: pagePublished
    val publishedText = (item?.publishedText ?: state.publishedText).takeIf { publishedAt == null }
    if (publishedAt != null || publishedText != null) add(ItemFact.Published(publishedAt, publishedText))
    (item?.duration?.inWholeMilliseconds ?: state.durationMs)?.takeIf { it > 0 }?.let { add(ItemFact.Length(it)) }
    (item?.viewsText ?: state.viewsText)?.takeIf { it.isNotBlank() }?.let { add(ItemFact.Views(it)) }
}

private fun whoAndWhat(item: MediaItem?, state: PlaybackState): List<ItemFact> = buildList {
    val by = (item?.author ?: state.artist)?.takeIf { it.isNotBlank() }
    by?.let { add(ItemFact.By(it)) }
    val publisher = (item?.publisher ?: state.publisher)?.takeIf { it.isNotBlank() && it != item?.author }
    publisher?.let { add(ItemFact.Publisher(it)) }
    item?.album?.title?.let { add(ItemFact.Album(it)) }
    val video = state.kind == MediaKind.VIDEO || item?.picture == Picture.YES
    add(ItemFact.Kind(item?.contentKind ?: state.contentKind, isVideo = video))
    if (item?.membersOnly == true) add(ItemFact.MembersOnly)
}

private fun whatPlaybackKnows(
    item: MediaItem?,
    state: PlaybackState,
    copies: List<ItemFact>,
): List<ItemFact> = buildList {
    state.chapters.size.takeIf { it > 0 }?.let { add(ItemFact.Chapters(it)) }
    state.subtitleChoices.map { it.label }.distinct().takeIf { it.isNotEmpty() }?.let { add(ItemFact.Subtitles(it)) }
    state.skipSegments.size.takeIf { it > 0 }?.let { add(ItemFact.Skips(it)) }
    addAll(copies)
    (item?.sourceUrl ?: item?.mediaUrl)?.let { url -> runCatching { java.net.URI(url.value).host }.getOrNull() }
        ?.let { add(ItemFact.Source(it)) }
}
