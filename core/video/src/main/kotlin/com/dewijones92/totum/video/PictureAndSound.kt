package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.KeptStream
import com.dewijones92.totum.data.download.KeptStreams
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause
import java.io.File
import java.io.IOException

internal sealed interface Ending {
    data object Whole : Ending
    data class TryAgain(val failed: DownloadState.Failed) : Ending
    data class ItsSound(val pictureStoppedAt: Int?) : Ending
    data class FetchItsSound(val pictureStoppedAt: Int?) : Ending
}

internal class PictureAndSound(
    private val fetch: RangedFetch,
    private val merge: suspend (File, File, File) -> String?,
) {
    suspend fun into(
        target: File,
        title: String,
        quality: VideoQuality,
        emit: suspend (DownloadState) -> Unit,
    ): Ending {
        val kept = KeptStreams(target).apply { open() }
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
        val stopped = fetchBoth(streams, kept) {
            emit(DownloadState.Downloading(kept.bytes, expected?.takeIf { it >= kept.bytes }))
        }
        if (stopped != null) return stopped
        val why = if (streams.sound == null) null else merge(kept.picture.file, kept.sound.file, kept.merged)
        if (why != null) return streams.onlyTheSound(why, pictureAgain = true, soundIsHere = true)
        (if (streams.sound == null) kept.picture.file else kept.merged).movedTo(target)
        kept.drop()
        return Ending.Whole
    }

    private suspend fun fetchBoth(streams: TwoStreams, kept: KeptStreams, tell: suspend () -> Unit): Ending? {
        tell()
        streams.sound?.let { url ->
            val failed = fetch.fetch(url, kept.sound.file, goOn = true) { tell() }
            if (failed != null) return streams.stopped(failed, soundIsHere = false)
        }
        if (kept.pictureGivenUp) return streams.givesThePictureUp()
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
        val passes = failed.cause in CAUSES_THAT_PASS
        if (!passes || !keepable) return onlyTheSound(failed.reason, pictureAgain = !passes, soundIsHere)
        if (failed.cause == DownloadFailureCause.NETWORK) kept.stoppedByTheNetwork()
        val waitsForTheSound = sound != null && !soundIsHere
        return if (kept.pictureGivenUp && !waitsForTheSound) givesThePictureUp() else Ending.TryAgain(failed)
    }

    fun givesThePictureUp(): Ending {
        val percent = percentOfThePicture()
        kept.countTriesAfresh()
        Diag.warn(
            "download",
            "dewidebug ${target.name}: the picture stopped at $percent % and got no further, so its sound is " +
                "given; ${kept.picture.bytes}B of the picture stay for when it is asked for again",
        )
        if (sound == null) return Ending.FetchItsSound(percent)
        kept.sound.file.copiedOrMovedTo(target)
        return Ending.ItsSound(percent)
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

    private fun percentOfThePicture(): Int {
        val whole = RangedFetch.lengthOf(picture) ?: return 0
        return (kept.picture.bytes * WHOLE_PERCENT / whole).toInt().coerceIn(0, WHOLE_PERCENT - 1)
    }
}

private fun File.copiedOrMovedTo(target: File) {
    try {
        copyTo(target, overwrite = true)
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
private const val WHOLE_PERCENT = 100
private val IDENTIFYING = listOf("itag", "clen", "lmt", "xtags")
