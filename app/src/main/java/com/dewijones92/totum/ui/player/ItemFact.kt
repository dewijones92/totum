package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PiSays
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.pictureHeightName
import com.dewijones92.totum.domain.transfer
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.targets.OtherPlace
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
    data class Copy(val copy: KeptCopy) : ItemFact
    data class NoCopy(val kept: KeptWhere) : ItemFact
    data class Downloading(val transfer: Transfer) : ItemFact
    data class Source(val host: String) : ItemFact
    data class Device(val mark: DeviceMark) : ItemFact
    data class ReachedThere(val positionMs: Long, val device: String) : ItemFact
    data class Elsewhere(val place: OtherPlace) : ItemFact
}

fun KeptCopy.what(): String = listOfNotNull(
    form.words(),
    height?.let(::pictureHeightName),
    bytes?.let(::formatBytes),
).joinToString(SEPARATOR)

private fun CopyForm.words(): String = when (this) {
    CopyForm.SOUND -> "Sound"
    CopyForm.VIDEO -> "Video"
    CopyForm.PICTURE -> "Photo"
    CopyForm.FILES -> "Files"
}

fun CopyPlace.label(): String = when (this) {
    CopyPlace.PHONE -> "📱 On the phone"
    CopyPlace.PI -> "🏠 On the Pi"
}

fun KeptCopy.rowText(): String = when (place) {
    CopyPlace.PHONE -> "📱 ${what()}"
    CopyPlace.PI -> "${place.label()}$SEPARATOR${what()}"
}

fun homeTransferShown(home: HomeJob?, phone: DownloadState): Boolean =
    home != null && home.state != HomeJobState.DONE && phone !is DownloadState.Downloading

private const val SEPARATOR = " · "

fun itemFacts(
    item: MediaItem?,
    state: PlaybackState,
    offline: DownloadState,
    bytes: Long?,
    pagePublished: java.time.Instant? = null,
    pi: PiSays = PiSays.NoPi,
    device: DeviceMark? = null,
    elsewhere: OtherPlace? = null,
    reached: NotedPlace? = null,
): List<ItemFact> = listOfNotNull(device?.let(ItemFact::Device), reached?.fact(), elsewhere?.let(ItemFact::Elsewhere)) +
    whenAndHowLong(item, state, pagePublished) +
    whoAndWhat(item, state) +
    whatPlaybackKnows(
        item,
        state,
        inFlight(offline, pi) +
            keptFacts(keptWhere(state.itemId, offline, bytes, pi, opensElsewhere = item?.opensExternally == true)),
    )

private fun NotedPlace.fact(): ItemFact? =
    from?.let { device -> positionMs?.let { ItemFact.ReachedThere(it, device) } }

fun inFlight(phone: DownloadState, pi: PiSays): List<ItemFact.Downloading> =
    (phone as? DownloadState.Downloading)?.let {
        listOf(ItemFact.Downloading(it.transfer(fromPi = pi is PiSays.HasIt)))
    }.orEmpty()

private fun keptFacts(kept: KeptWhere): List<ItemFact> = when (kept) {
    is KeptWhere.Here -> kept.copies.map(ItemFact::Copy)
    KeptWhere.OnItsWay, KeptWhere.Asking -> emptyList()
    KeptWhere.NotSaved, KeptWhere.NeverSaved, KeptWhere.NotKnown -> listOf(ItemFact.NoCopy(kept))
}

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
