package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PiSays
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.transfer
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.ui.common.CopyLine
import com.dewijones92.totum.ui.common.FactLine
import com.dewijones92.totum.ui.common.copyLines
import com.dewijones92.totum.ui.common.fileLine
import com.dewijones92.totum.ui.common.told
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
    data class WhoTalks(
        val told: Told<Voices>?,
        val asked: VoicesOutcome? = null,
        val waiting: Boolean = false,
    ) : ItemFact
    data class FromALonger(val told: Told<Clip>?) : ItemFact
    data class Chapters(val count: Int) : ItemFact
    data class Subtitles(val languages: List<String>) : ItemFact
    data class Skips(val count: Int) : ItemFact
    data class Copy(val line: CopyLine) : ItemFact
    data class NoCopy(val kept: KeptWhere) : ItemFact
    data class Downloading(val transfer: Transfer) : ItemFact

    /** Which file the copy on the phone is, and by which route it came (ADR 346). */
    data class TheFile(val file: FactLine.File, val route: DownloadRoute) : ItemFact
    data class Source(val host: String) : ItemFact
    data class Device(val mark: DeviceMark) : ItemFact
    data class ReachedThere(val positionMs: Long, val device: String) : ItemFact
    data class Elsewhere(val place: OtherPlace) : ItemFact
}

fun homeTransferShown(home: HomeJob?, phone: DownloadState): Boolean =
    home != null && home.state != HomeJobState.DONE && phone !is DownloadState.Downloading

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
    nothingHere: Boolean = offline !is DownloadState.Downloading,
    labels: ItemLabels? = null,
    askedAtHome: VoicesOutcome? = null,
    download: DownloadFacts? = null,
    waitingForVoices: Boolean = false,
): List<ItemFact> = listOfNotNull(device?.let(ItemFact::Device), reached?.fact(), elsewhere?.let(ItemFact::Elsewhere)) +
    whenAndHowLong(item, state, pagePublished) +
    whoAndWhat(item, state) +
    labelFacts(item, labels, askedAtHome, waitingForVoices) +
    whatPlaybackKnows(
        item,
        state,
        inFlight(offline, pi) +
            keptFacts(
                keptWhere(state.itemId, offline, bytes, pi, opensElsewhere = item?.opensExternally == true),
                nothingHere,
            ) + listOfNotNull(theFile(state, offline, download)),
    )

private fun theFile(state: PlaybackState, offline: DownloadState, download: DownloadFacts?): ItemFact? {
    val told = (offline as? DownloadState.Downloaded)?.told(state.kind, download) ?: return null
    return told.fileLine()?.let { file -> told.facts.came?.let { ItemFact.TheFile(file, it.route) } }
}

private fun NotedPlace.fact(): ItemFact? =
    from?.let { device -> positionMs?.let { ItemFact.ReachedThere(it, device) } }

fun inFlight(phone: DownloadState, pi: PiSays): List<ItemFact.Downloading> =
    (phone as? DownloadState.Downloading)?.let {
        listOf(ItemFact.Downloading(it.transfer(fromPi = pi is PiSays.HasIt)))
    }.orEmpty()

private fun keptFacts(kept: KeptWhere, nothingHere: Boolean): List<ItemFact> = when (kept) {
    is KeptWhere.Here -> kept.copyLines(nothingHere).map(ItemFact::Copy)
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

/** Said here also when nobody can tell, so that it is clear that a row says nothing on purpose. */
private fun labelFacts(
    item: MediaItem?,
    labels: ItemLabels?,
    asked: VoicesOutcome?,
    waiting: Boolean,
): List<ItemFact> =
    if (labels != null && item?.canHaveLabels == true) {
        listOf(ItemFact.WhoTalks(labels.voices, asked, waiting), ItemFact.FromALonger(labels.clip))
    } else {
        emptyList()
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
