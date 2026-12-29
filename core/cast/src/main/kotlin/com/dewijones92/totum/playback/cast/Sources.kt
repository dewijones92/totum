package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.Part
import java.io.File
import kotlin.time.measureTimedValue

/** Where the picture and the sound of an item come from. Without [video] there is only sound. */
internal data class Sources(
    val video: String?,
    val audio: String,
    val listening: Boolean,
    val ladder: List<CastRung> = emptyList(),
    val pictureWhy: String,
    val hasAnotherWay: Boolean = false,
    val mayConvert: MayConvert? = null,
) {
    fun pictureSoFar(item: CastItem): Part = if (video != null) Part.Unknown else SendingFacts.noPicture(item)
}

/** A file on this phone says by its bytes when it is only sound. One on the web is not fetched for that. */
internal fun CastItem.lookedAt(limitMs: Long): CastItem {
    val isKnown = listening || picture != Picture.UNKNOWN || isStill
    if (isKnown || uri.startsWith("http")) return this
    val file = File(CastStreamServer.pathOf(uri))
    val (found, took) = measureTimedValue {
        awaiting("the look for a picture in the file of $mediaId", limitMs) {
            try {
                VideoProbe.of({ span -> LocalRanges.bytes(file, span) }, mediaId)
            } catch (e: UnreadableLayout) {
                FoundVideo.Unsendable("a film Totum cannot cut (${e.message})")
            }
        }
    }
    val isOnlySound = found is FoundVideo.NoPicture
    Diag.log("cast", "dewidebug $mediaId: its file was looked at in ${took.inWholeMilliseconds}ms [sound=$isOnlySound]")
    return if (isOnlySound) copy(picture = Picture.NO) else this
}

/** Null for what the device is given as it is. */
internal fun sourcesOf(item: CastItem): Sources? {
    val uri = item.uri
    val separateAudio = item.separateAudioUrl
    val listening = item.listening
    val why = AddressSays.goesAsItIs(uri, separateAudio, listening)
    if (why != null) {
        Diag.log("cast", "${item.mediaId}: $why; the receiver is given it as it is")
        return null
    }
    val verdict = AddressSays.whetherAPicture(uri)
    val mayCarry = verdict.mayCarry && item.picture != Picture.NO
    return when {
        separateAudio != null && !listening ->
            Sources(uri, separateAudio, listening, item.ladder, "a separate video stream with its own audio")
        !listening && mayCarry -> Sources(uri, uri, listening, pictureWhy = verdict.why)
        separateAudio != null -> Sources(null, separateAudio, listening, pictureWhy = "listening")
        else -> Sources(
            null,
            uri,
            listening,
            pictureWhy = when {
                listening -> "listening (the picture is off by choice)"
                verdict.mayCarry -> "it has none"
                else -> verdict.why
            },
        )
    }
}
