package com.dewijones92.totum.tv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CodecWords
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay.Part
import com.dewijones92.totum.playback.cast.control.CannotPlay.Why
import com.dewijones92.totum.playback.cast.control.Hdr
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvLoad
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
internal class PartsThatPlay(private val avoided: AvoidedDecoders) {
    private val givenUp = mutableSetOf<Part>()
    private val tooMuch = mutableSetOf<Part>()
    private var tooSlow: CannotPlay? = null
    private var load: TvLoad? = null
    private var tracks = Tracks.EMPTY

    private var lost: List<CannotPlay> = emptyList()

    val cannot: List<CannotPlay> get() = lost + listOfNotNull(tooSlow)

    fun starts(load: TvLoad, exo: ExoPlayer) {
        this.load = load
        avoided.aNewLoad()
        givenUp.clear()
        tooMuch.clear()
        tooSlow = null
        tracks = Tracks.EMPTY
        lost = emptyList()
        exo.playOnly(Part.PICTURE to true, Part.SOUND to true)
    }

    fun judge(now: Tracks): TvFailure? {
        if (now.isEmpty) return null
        tracks = now
        val parts = listOfNotNull(partOf(now, Part.PICTURE), partOf(now, Part.SOUND))
        val found = whatOfItPlays(parts, load?.playWhatYouCan == true)
        if (found.cannot != lost) {
            val what = CannotPlay.onTheWire(found.cannot).ifEmpty { "nothing any more" }
            val how = "[anyway=${load?.playWhatYouCan} failure=${found.failure?.kind}]"
            Diag.log(TAG, "dewidebug load ${load?.load}: of it this TV cannot play $what $how")
        }
        lost = found.cannot
        return found.failure
    }

    fun goOnAfter(error: PlaybackException, exo: ExoPlayer): Boolean =
        error.decoderTrouble()?.let { goOnAfter(it, exo, error) } == true

    fun goOnAfter(trouble: DecoderTrouble, exo: ExoPlayer, error: PlaybackException? = null): Boolean {
        if (trouble.tooMuch) tooMuch += trouble.part
        val isNew = trouble.decoders.map { (kind, decoder) -> avoided.avoid(kind, decoder) }.any { it }
        val known = tracks.takeUnless { it.isEmpty } ?: exo.currentTracks
        val goesOn = isNew || givenUp.add(trouble.part) && judge(known) == null
        Diag.warn(
            TAG,
            "dewidebug load ${load?.load}: the ${trouble.part} stopped at ${exo.currentPosition}ms " +
                "(${error?.errorCodeName ?: "no picture"}, ${trouble.format.words()}, decoders=${trouble.decoders}); " +
                if (isNew) "the next decoder tries" else if (goesOn) "the rest goes on" else "nothing is left to try",
            error,
        )
        if (goesOn) {
            exo.playOnly(Part.PICTURE to (Part.PICTURE !in givenUp), Part.SOUND to (Part.SOUND !in givenUp))
            if (error == null) exo.stop()
            exo.prepare()
        }
        return goesOn
    }

    fun tooSlow(format: Format) {
        tooSlow = format.cannot(Part.PICTURE, Why.TOO_SLOW)
    }

    fun failed(why: TvFailure) {
        if (why.kind == TvFailure.Kind.FILE) lost = listOf(CannotPlay(Part.FILE, Why.UNREADABLE))
    }

    fun stops() {
        load = null
        lost = emptyList()
        tooSlow = null
    }

    private fun partOf(tracks: Tracks, part: Part): PartOfIt? {
        val groups = tracks.groups.filter { it.type == part.trackType }
        val format = (groups.firstOrNull { it.isSelected } ?: groups.firstOrNull())?.getTrackFormat(0) ?: return null
        val plays = part !in givenUp && tracks.isTypeSupported(part.trackType, true)
        val mayFail = plays && !tracks.isTypeSupported(part.trackType) && (format.bits() ?: 0) > ORDINARY_BITS
        val why = when {
            mayFail || part in tooMuch -> Why.TOO_MUCH
            part in givenUp || avoided.avoidsAnyFor(format.kindsOfDecoder()) -> Why.STOPPED
            else -> Why.NO_DECODER
        }
        val isProtected = !plays && part !in givenUp && format.drmInitData != null
        return PartOfIt(format.cannot(part, why), format.words(), plays, isProtected, mayFail)
    }

    private fun ExoPlayer.playOnly(vararg parts: Pair<Part, Boolean>) {
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .apply { parts.forEach { (part, wanted) -> setTrackTypeDisabled(part.trackType, !wanted) } }
            .build()
    }

    private companion object {
        const val TAG = "tv-player"
        const val ORDINARY_BITS = 8
    }
}

private val Part.trackType: Int
    get() = when (this) {
        Part.PICTURE -> C.TRACK_TYPE_VIDEO
        Part.SOUND -> C.TRACK_TYPE_AUDIO
        Part.FILE -> C.TRACK_TYPE_NONE
    }

@OptIn(UnstableApi::class)
internal fun Format.cannot(part: Part, why: Why): CannotPlay = CannotPlay(
    part = part,
    why = why,
    kind = sampleMimeType,
    codecs = codecs,
    height = height.takeIf { it > 0 },
    fps = frameRate.takeIf { it > 0 }?.roundToInt(),
    bits = bits(),
    hdr = when {
        sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> Hdr.DOLBY_VISION
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> Hdr.HDR10
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> Hdr.HLG
        else -> null
    },
    channels = channelCount.takeIf { it > 0 },
)

@OptIn(UnstableApi::class)
internal fun Format.words(): String =
    listOfNotNull(CodecWords.of(sampleMimeType, codecs), height.takeIf { it > 0 }?.let { "${it}p" }).joinToString(" ")
