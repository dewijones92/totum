package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.KeptStream
import com.dewijones92.totum.data.download.KeptStreams
import com.dewijones92.totum.data.download.downloadFailedBy
import com.dewijones92.totum.data.download.firstRouteWasToldToWait
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.cause
import java.io.File
import java.io.IOException

internal sealed interface Ending {
    data object Whole : Ending
    data class TryAgain(val failed: DownloadState.Failed) : Ending
    data class ItsSound(val pictureStoppedAt: StoppedAt?) : Ending
    data class FetchItsSound(val pictureStoppedAt: StoppedAt?) : Ending
    data object AskForAFreshAddress : Ending
}

internal class PictureAndSound(
    private val fetch: RangedFetch,
    private val merge: suspend (File, File, File) -> String?,
) {
    suspend fun into(
        target: File,
        title: String,
        quality: VideoQuality?,
        asked: Int?,
        emit: suspend (DownloadState) -> Unit,
    ): Ending = try {
        if (quality == null) {
            withNoPictureFound(target, asked)
        } else {
            oneTry(KeptStreams(target).apply { open(asked) }, title, quality, emit)
        }
    } catch (e: IOException) {
        target.delete()
        Diag.warn("download", "dewidebug \"$title\": what was fetched could not be put in its place", e)
        Ending.TryAgain(downloadFailedBy(e))
    }

    private suspend fun withNoPictureFound(target: File, asked: Int?): Ending {
        val kept = KeptStreams(target)
        if (kept.begun) kept.open(asked)
        if (!kept.begun) return Ending.FetchItsSound(null)
        firstRouteWasToldToWait()?.let { return Ending.TryAgain(it) }
        kept.stoppedByTheNetwork()
        if (kept.pictureGivenUp) return kept.givesThePictureUp(refused = true)
        val why = "no picture was found just now, and ${kept.bytes}B of it are kept"
        Diag.log("download", "dewidebug ${target.name}: $why, so it is asked for again")
        return Ending.TryAgain(DownloadState.Failed(why, DownloadFailureCause.NETWORK))
    }

    private suspend fun oneTry(
        kept: KeptStreams,
        title: String,
        quality: VideoQuality,
        emit: suspend (DownloadState) -> Unit,
    ): Ending {
        if (kept.onlyTheSoundFromNowOn) return Ending.FetchItsSound(null)
        val streams = TwoStreams(quality, kept)
        val sameFiles = streams.goOn()
        val expected = streams.expected()
        Diag.log(
            "download",
            "dewidebug \"$title\" as ${quality.label} through the signed-in path: ${kept.sound.bytes}B of the sound " +
                "and ${kept.picture.bytes}B of the picture are here of ${expected ?: "an unknown total"} " +
                "[streams=${if (streams.sound == null) 1 else 2} keepable=${streams.keepable} " +
                "sameFiles=$sameFiles pictureGivenUp=${kept.pictureGivenUp}]",
        )
        if (!sameFiles) {
            val soundIsHere = streams.sound?.let(RangedFetch::lengthOf) == kept.sound.bytes
            return streams.onlyTheSound("its file changed twice", pictureAgain = false, soundIsHere)
        }
        val came = filmBehind(quality)
        val stopped = fetchBoth(streams, kept) {
            emit(DownloadState.Downloading(kept.bytes, expected?.takeIf { it >= kept.bytes }, came = came))
        }
        if (stopped != null) return stopped
        val why = if (streams.sound == null) null else merge(kept.picture.file, kept.sound.file, kept.merged)
        if (why != null) return streams.onlyTheSound(why, pictureAgain = true, soundIsHere = true)
        (if (streams.sound == null) kept.picture.file else kept.merged).movedTo(kept.target)
        kept.drop()
        return Ending.Whole
    }

    private suspend fun fetchBoth(streams: TwoStreams, kept: KeptStreams, tell: suspend () -> Unit): Ending? {
        tell()
        streams.sound?.let { url ->
            val failed = fetch.fetch(url, kept.sound.file, goOn = true) { tell() }
            if (failed != null) return streams.stopped(failed, soundIsHere = false)
        }
        if (kept.pictureGivenUp) return kept.givesThePictureUp()
        return fetch.fetch(streams.picture, kept.picture.file, goOn = true) { tell() }
            ?.let { streams.stopped(it, soundIsHere = streams.sound != null) }
    }
}

private class TwoStreams(quality: VideoQuality, private val kept: KeptStreams) {
    val sound: HttpUrl? = quality.audioUrl
    val picture: HttpUrl = quality.videoUrl
    private val target = kept.target
    private val each: List<Pair<HttpUrl, KeptStream>> =
        listOfNotNull(sound?.let { it to kept.sound }, picture to kept.picture)

    val keepable: Boolean = each.all { (url, _) -> url.streamIdentity() != null }

    fun goOn(): Boolean = each.map { (url, stream) -> stream.goesOnAs(url.streamIdentity()) }.all { it }

    fun expected(): Long? = each.sumOf { (url, _) -> RangedFetch.lengthOf(url) ?: 0L }.takeIf { it > 0 }

    suspend fun stopped(failed: DownloadState.Failed, soundIsHere: Boolean): Ending {
        val waitsForTheSound = sound != null && !soundIsHere
        val stream = if (waitsForTheSound) kept.sound else kept.picture
        if (failed.cause == DownloadFailureCause.REFUSED && keepable && stream.bytes > 0) {
            Diag.log("download", "dewidebug ${target.name}: its ${stream.file.name} was refused (${failed.reason})")
            if (kept.anotherAddressIsWorthIt()) return Ending.AskForAFreshAddress
            return kept.givesThePictureUp(refused = true)
        }
        val passes = failed.cause in CAUSES_THAT_PASS
        if (!passes || !keepable) return onlyTheSound(failed.reason, pictureAgain = !passes, soundIsHere)
        if (failed.cause == DownloadFailureCause.NETWORK) kept.stoppedByTheNetwork()
        return if (kept.pictureGivenUp && !waitsForTheSound) kept.givesThePictureUp() else Ending.TryAgain(failed)
    }

    fun onlyTheSound(why: String, pictureAgain: Boolean, soundIsHere: Boolean): Ending {
        val whole = soundIsHere && sound != null && kept.sound.bytes > 0
        Diag.warn(
            "download",
            "${target.name}: video + audio failed ($why); only the sound [here=$whole pictureAgain=$pictureAgain]",
        )
        if (whole) kept.sound.file.movedTo(target)
        if (whole || pictureAgain) kept.drop() else kept.dropForItsSoundOnly()
        return if (whole) Ending.ItsSound(null) else Ending.FetchItsSound(null)
    }
}

private fun KeptStreams.givesThePictureUp(refused: Boolean = false): Ending {
    val percent = picture.statedLength?.let { (picture.bytes * WHOLE_PERCENT / it).toInt() } ?: 0
    val at = StoppedAt(percent.coerceIn(0, WHOLE_PERCENT - 1), refused)
    countAfresh()
    Diag.warn(
        "download",
        "dewidebug ${target.name}: the picture stopped at ${at.percent} % and got no further, so its sound is " +
            "given; ${picture.bytes}B of the picture stay for when it is asked for again [refused=$refused]",
    )
    if (sound.statedLength != sound.bytes) return Ending.FetchItsSound(at)
    sound.file.copiedOrMovedTo(target)
    return Ending.ItsSound(at)
}

private val KeptStreams.begun: Boolean
    get() = listOf(sound, picture).any { it.bytes > 0 && it.statedLength != null }

private val KeptStream.statedLength: Long?
    get() = identity?.let(STATED_LENGTH::find)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0 }

internal fun File.copiedOrMovedTo(
    target: File,
    copy: (File, File) -> Unit = { from, to -> from.copyTo(to, overwrite = true) },
) {
    try {
        copy(this, target)
    } catch (e: IOException) {
        Diag.warn("download", "dewidebug ${target.name}: no copy of its sound could be kept for later", e)
        movedTo(target)
    }
}

private fun File.movedTo(target: File) {
    target.delete()
    if (!renameTo(target)) copyTo(target, overwrite = true)
}

internal fun HttpUrl.streamIdentity(): String? {
    if (RangedFetch.lengthOf(this) == null) return null
    return IDENTIFYING.joinToString("&") { name ->
        "$name=${Regex("[?&]$name=([^&]*)").find(value)?.groupValues?.get(1).orEmpty()}"
    }
}

private val CAUSES_THAT_PASS = setOf(DownloadFailureCause.NETWORK, DownloadFailureCause.TOLD_TO_WAIT)
private val STATED_LENGTH = Regex("""(?:^|&)clen=(\d+)""")
private const val WHOLE_PERCENT = 100
private val IDENTIFYING = listOf("itag", "clen", "lmt", "xtags")
