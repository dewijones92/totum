package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.data.download.asFacts
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.transfer
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPhase
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.TriesSoFar
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.isJellyfin
import com.dewijones92.totum.domain.isTorrent
import com.dewijones92.totum.domain.keptOnTheHomeServer
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.plainName
import com.dewijones92.totum.domain.transfer
import kotlin.math.abs

/** What a download fetches. Until the file is known there is only what was asked for, and it is told as that. */
enum class FetchedKind { SOUND, FILM, FILM_FOR_ITS_SOUND, EPISODE, SOUND_ASKED, FILM_ASKED }

/** Where a downloaded item came from, shown in its details sheet even when [ToldDownload.pillar] is null. */
enum class DownloadSourceKind { YOUTUBE, PODCAST, TORRENT, JELLYFIN }

data class DownloadSource(val kind: DownloadSourceKind, val name: String? = null)

fun downloadSourceOf(item: MediaItem, pillar: MediaKind?): DownloadSource? {
    val kind = when {
        item.isTorrent -> DownloadSourceKind.TORRENT
        item.isJellyfin -> DownloadSourceKind.JELLYFIN
        pillar == MediaKind.PODCAST -> DownloadSourceKind.PODCAST
        pillar == MediaKind.VIDEO -> DownloadSourceKind.YOUTUBE
        else -> null
    } ?: return null
    return DownloadSource(kind, item.author?.takeIf { it.isNotBlank() })
}

/**
 * One download as every page and the notification tell it: from the phone's own list, or from the Pi's (ADR 346).
 * [transfer] is null when it is finished.
 */
data class ToldDownload(
    val pillar: MediaKind?,
    val place: TransferPlace,
    val facts: DownloadFacts = DownloadFacts(),
    val transfer: Transfer? = null,
    val bytes: Long = 0,
    val totalBytes: Long? = null,
    val fault: String? = null,
) {
    val moves: Boolean
        get() = transfer?.phase == TransferPhase.RUNNING &&
            (transfer.hold == null || transfer.hold == DownloadPhase.BehindThePlayer)

    val kind: FetchedKind?
        get() = when {
            pillar == MediaKind.PODCAST -> FetchedKind.EPISODE
            facts.came?.format?.carries == Carries.SOUND -> FetchedKind.SOUND
            facts.came != null -> if (facts.soundOnly == true) FetchedKind.FILM_FOR_ITS_SOUND else FetchedKind.FILM
            transfer == null && fault == null -> null
            else -> facts.soundOnly?.let { if (it) FetchedKind.SOUND_ASKED else FetchedKind.FILM_ASKED }
        }

    val height: Int? get() = facts.came?.format?.height.takeIf { kind != FetchedKind.EPISODE }

    /** The height that was asked for, told only until the film itself is known. */
    val askedHeight: Int? get() = facts.mostHeight.takeIf { kind == FetchedKind.FILM_ASKED }

    val wholeBytes: Long? get() = totalBytes ?: facts.came?.format?.sizeBytes
}

fun DownloadFacts?.orNone(): DownloadFacts = this ?: DownloadFacts()

/**
 * The pillar whose words fit a download of this. What the home server keeps has none: it is a film or music, and nobody
 * said which. An item found by a search has no media address, and is a video.
 */
val MediaItem.toldPillar: MediaKind?
    get() = when {
        keptOnTheHomeServer -> null
        mediaUrl == null -> MediaKind.VIDEO
        else -> pillar
    }

fun DownloadState.told(pillar: MediaKind?, facts: DownloadFacts?, fromPi: Boolean = false): ToldDownload? {
    val known = facts.orNone()
    return when (this) {
        DownloadState.NotDownloaded -> null
        is DownloadState.Downloaded -> ToldDownload(pillar, TransferPlace.PHONE, known.ofTheCopy().orNone())
        is DownloadState.Failed -> ToldDownload(pillar, TransferPlace.PHONE, known, fault = reason)
        is DownloadState.Downloading -> ToldDownload(
            pillar,
            TransferPlace.PHONE,
            known.copy(came = known.came ?: came),
            transfer(fromPi),
            downloadedBytes,
            totalBytes,
        )
    }
}

/** An older Pi sends no facts, and its [HomeJob.audioOnly] is only true to the file once that is there. */
fun HomeJob.told(pillar: MediaKind?): ToldDownload {
    val known = facts?.asFacts()
    if (state == HomeJobState.DONE) {
        return ToldDownload(pillar, TransferPlace.PI, known?.ofTheCopy().orNone(), transfer(), bytes, totalBytes)
    }
    return ToldDownload(pillar, TransferPlace.PI, known.orNone(), transfer(), bytes, totalBytes, error)
}

/** One line of what is known, in the order of the page: what holds it up, which file, how it came, who and when. */
sealed interface FactLine {
    data class Fault(val reason: String) : FactLine
    data class Waits(val transfer: Transfer) : FactLine
    data object NotKnownYet : FactLine
    data class File(val codecs: List<String>, val kbps: Int?, val container: String?, val id: String?) : FactLine
    data class Language(val tag: String) : FactLine
    data class Route(val route: DownloadRoute) : FactLine
    data class PassedOver(val why: String) : FactLine
    data class Offered(val offered: OfferedFormats) : FactLine
    data class Asked(val by: AskedBy) : FactLine
    data class Began(val atMs: Long) : FactLine
    data class Ended(val atMs: Long, val failed: Boolean) : FactLine
    data class Again(val tries: TriesSoFar) : FactLine
    data class Network(val wifiOnly: Boolean) : FactLine
    data class Kept(val place: TransferPlace, val freeBytes: Long?) : FactLine
}

/** Every fact that is known, and none that is not. */
fun ToldDownload.lines(freeBytes: Long? = null): List<FactLine> = buildList {
    fault?.let { add(FactLine.Fault(it)) }
    transfer?.takeIf { it.hold != null || it.phase == TransferPhase.WAITING }?.let { add(FactLine.Waits(it)) }
    if (facts.came == null && transfer != null && pillar != MediaKind.PODCAST) add(FactLine.NotKnownYet)
    addAll(fileLines())
    addAll(whoAndWhen())
    facts.wifiOnly?.takeIf { transfer != null || fault != null }?.let { add(FactLine.Network(it)) }
    add(FactLine.Kept(place, freeBytes))
}

private fun ToldDownload.whoAndWhen(): List<FactLine> = listOfNotNull(
    facts.askedBy?.let(FactLine::Asked),
    facts.beganAtMs?.let(FactLine::Began),
    facts.endedAtMs?.let { FactLine.Ended(it, failed = fault != null) },
    facts.tries?.let(FactLine::Again),
)

private fun ToldDownload.fileLines(): List<FactLine> {
    val came = facts.came ?: return emptyList()
    return listOfNotNull(
        fileLine(),
        came.format.language?.let(FactLine::Language),
        FactLine.Route(came.route),
    ) + came.passedOver.map(FactLine::PassedOver) + listOfNotNull(came.offered?.let(FactLine::Offered))
}

fun ToldDownload.fileLine(): FactLine.File? {
    val format = facts.came?.format ?: return null
    val codecs = listOfNotNull(format.videoCodec, format.audioCodec).map(::codecName)
    return FactLine.File(codecs, format.kbps, format.container, format.id)
        .takeIf { codecs.isNotEmpty() || it.kbps != null || it.container != null || it.id != null }
}

fun codecName(codec: String): String =
    VideoCodecFamily.of(codec)?.plainName ?: SOUND_CODECS[codec.lowercase().substringBefore('.')] ?: codec

private val SOUND_CODECS = mapOf(
    "opus" to "Opus",
    "vorbis" to "Vorbis",
    "mp4a" to "AAC",
    "aac" to "AAC",
    "mp3" to "MP3",
    "flac" to "FLAC",
    "ac-3" to "Dolby Digital",
    "ec-3" to "Dolby Digital Plus",
)

/**
 * When a download will be ready, for a screen reader: said once as a clock time, and again only when the estimate has
 * moved by more than a minute. The seconds left would be read out at every change (ADR 346). While they are not known,
 * no time is said.
 */
class ReadyAt {
    private var said: Long? = null

    fun toSay(nowMs: Long, secondsLeft: Long?): Long? {
        if (secondsLeft == null) return null
        val now = nowMs + secondsLeft * MS_PER_S
        if (said?.let { abs(now - it) > SAID_AGAIN_MS } != false) said = now
        return said
    }

    private companion object {
        const val MS_PER_S = 1_000L
        const val SAID_AGAIN_MS = 60_000L
    }
}
