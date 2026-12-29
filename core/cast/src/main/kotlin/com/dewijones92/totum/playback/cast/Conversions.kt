package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Shape

/** That a sending may convert its picture. With no [because] it does so only if the device cannot have it as it is. */
internal class MayConvert(val because: Reason? = null)

/** The pictures this phone converts for a TV. Without [engines], as on the Pi, there are none. */
internal class Conversions(private val engines: PictureEngines?, private val now: () -> Long) {
    private val pace = ConvertPace({ engines?.tooHot == true }, now)

    /** What comes in several versions has one that is H.264 already. */
    fun canDo(item: CastItem): Boolean = engines != null && !item.listening && item.picture != Picture.NO &&
        item.ladder.size <= 1 && !AddressSays.isAList(item.uri)

    fun allowedFor(item: CastItem, wasRefused: Boolean): MayConvert? = when {
        !canDo(item) -> null
        wasRefused -> MayConvert(Reason.REFUSED)
        item.isStill -> MayConvert(Reason.CANNOT_PLAY_THIS_FORMAT)
        else -> MayConvert()
    }

    fun clear() = pace.forget()

    fun ready(source: String, wanted: Wanted, fallsBehind: (why: String) -> Unit): ConvertedPicture {
        val engine = checkNotNull(engines) { "nothing converts pictures here" }
            .open(wanted.mediaId, source, wanted.label)
        val picture = ConvertedPicture(engine, wanted.label, pace, now, fallsBehind = fallsBehind)
        try {
            picture.prepare(wanted.maxHeight, wanted.measuredKbps, wanted.soundUs)
        } catch (e: CannotConvert) {
            Diag.warn("cast", "dewidebug ${wanted.mediaId}: its picture is not converted: ${e.message}", e)
            picture.close()
            throw e
        }
        return picture
    }

    class Wanted(
        val mediaId: String,
        val label: String,
        val maxHeight: Int,
        val measuredKbps: Int?,
        val soundUs: Long?,
    )
}

internal fun ConvertedPicture.sourceShape(): Shape =
    SendingFacts.shapeOf(source.codec.substringAfter('/').let(::plainCodec), minOf(source.width, source.height))

/** The codec of a MIME type, spelled so that a family is found in it. */
private fun plainCodec(subtype: String): String = when (subtype) {
    "avc" -> "avc1"
    "hevc" -> "hvc1"
    "x-vnd.on2.vp9" -> "vp09"
    "x-vnd.on2.vp8" -> "vp08"
    else -> subtype
}
