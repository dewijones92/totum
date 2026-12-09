package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.playback.PictureStall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class PictureStallStepper(
    private val scope: CoroutineScope,
    private val stepDown: (mediaId: String, idleMs: Long, why: String, decoderSpeed: Float?) -> PictureRung?,
    private val announce: (PictureRung) -> Unit,
    private val handled: (stepped: Boolean) -> Unit,
) {
    fun follow(stalls: Flow<PictureStall>) = scope.launch {
        stalls.collect(::onStall)
    }

    fun onStall(stall: PictureStall) {
        Diag.log(
            "playback",
            "dewidebug picture stall reported for ${stall.mediaId} after ${stall.idleMs}ms: ${stall.why} " +
                "[cause=${if (stall.decoderSpeed != null) "decoder at ${stall.decoderSpeed}x" else "not the decoder"}]",
        )
        val now = stepDown(stall.mediaId, stall.idleMs, stall.why, stall.decoderSpeed)
        if (now != null) announce(now)
        handled(now != null)
    }
}
