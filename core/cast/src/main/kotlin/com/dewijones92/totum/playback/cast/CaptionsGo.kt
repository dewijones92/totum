package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without

/** How the captions that are switched on go to a device with the item, or why they do not. */
internal sealed interface CaptionsGo {
    data object Beside : CaptionsGo
    data object InThePieces : CaptionsGo

    /** The device has them all, so what is switched on is no matter of the sending. */
    data object AllOfThem : CaptionsGo
    data class Nowhere(val why: Reason) : CaptionsGo
}

/** Only a player of DASH is told while it plays which ones to show. */
internal fun CastFormat.takesAlong(subtitles: List<CastSubtitleSource>): CaptionsGo =
    if (this == CastFormat.DASH && subtitles.isNotEmpty()) CaptionsGo.AllOfThem else CaptionsGo.InThePieces

/** [on] is the one of the item's own that is switched on. Without one nothing is missing. */
internal fun Sending.withCaptions(on: CastSubtitleSource?, go: CaptionsGo): Sending {
    val others = without.filter { it.extra != Extra.CAPTIONS }
    val none = copy(captions = null, hasAllCaptions = go == CaptionsGo.AllOfThem, without = others)
    return when {
        on == null || go == CaptionsGo.AllOfThem -> none
        go is CaptionsGo.Nowhere -> none.copy(without = others + Without(Extra.CAPTIONS, Why(go.why)))
        else -> none.copy(captions = Captions(on.language, beside = go == CaptionsGo.Beside))
    }
}
