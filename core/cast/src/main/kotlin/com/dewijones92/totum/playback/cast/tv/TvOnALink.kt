package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.mimeType
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Says
import com.dewijones92.totum.playback.cast.control.ScreenControl
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.WhyItFailed

public abstract class TvOnALink(there: ScreenControl) : CastControl by there {

    override val way: SendWay get() = SendWay.TOTUM_TV

    override val showsStills: Boolean get() = false

    override val takesNone: NoOriginal?
        get() = NoOriginal.THIS_WAY_CANNOT_CARRY_IT.takeIf { canPlay == null }

    override fun takes(file: FileKind): TakesFile {
        if (file.still && !showsStills) return TakesFile.No(NoOriginal.THIS_WAY_CANNOT_CARRY_IT)
        val picture = VideoCodecFamily.of(file.codec)?.mimeType
        val said = picture?.let { canPlay?.picture(it) }
        return if (said == Says.No) TakesFile.No(NoOriginal.NOT_ON_ITS_LIST) else TakesFile.As(file.type)
    }

    override fun listsTheBitsOf(file: FileKind): Boolean {
        val kind = VideoCodecFamily.of(file.codec)?.mimeType ?: return false
        return canPlay?.lists(kind, file.bits ?: return true) == true
    }

    override fun hears(sound: String): Takes = when (canPlay?.sound(sound)) {
        is Says.Yes -> Takes.YES
        Says.No -> Takes.NO
        Says.Nothing, null -> Takes.NOT_SAID
    }

    override val saysItTakes: String? get() = canPlay?.onTheWire()

    override val playsWhatItCan: Boolean get() = canPlay != null
}

public fun TvFailure.whyItFailed(by: TvTeller): WhyItFailed = words(by).let { WhyItFailed(it.why, it.helps, reason) }

private val TvFailure.reason: Reason
    get() = when (kind) {
        TvFailure.Kind.PICTURE, TvFailure.Kind.SOUND, TvFailure.Kind.PROTECTED -> Reason.CANNOT_PLAY_THIS_FORMAT
        TvFailure.Kind.FILE -> Reason.CANNOT_BE_READ
        TvFailure.Kind.NOT_REACHED -> Reason.DID_NOT_FETCH_IT
        TvFailure.Kind.NOT_FROM_THE_PHONE, TvFailure.Kind.NOT_TAKEN -> Reason.REFUSED
        TvFailure.Kind.NOT_ON_SCREEN -> Reason.DID_NOT_START
        TvFailure.Kind.DECODER, TvFailure.Kind.NOT_THERE, TvFailure.Kind.BROKE_OFF, TvFailure.Kind.OTHER ->
            Reason.STOPPED_WITH_AN_ERROR
    }
