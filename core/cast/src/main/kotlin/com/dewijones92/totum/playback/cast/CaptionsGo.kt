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
    data class Nowhere(val why: Reason) : CaptionsGo
}

/** [on] is the one of the item's own that is switched on. Without one nothing is missing. */
internal fun Sending.withCaptions(on: CastSubtitleSource?, go: CaptionsGo): Sending {
    val others = without.filter { it.extra != Extra.CAPTIONS }
    return when {
        on == null -> copy(captions = null, without = others)
        go is CaptionsGo.Nowhere -> copy(captions = null, without = others + Without(Extra.CAPTIONS, Why(go.why)))
        else -> copy(captions = Captions(on.language, beside = go == CaptionsGo.Beside), without = others)
    }
}
