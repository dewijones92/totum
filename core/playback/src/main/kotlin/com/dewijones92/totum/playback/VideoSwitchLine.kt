package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi

@OptIn(UnstableApi::class)
internal object VideoSwitchLine {

    fun reasonText(reason: Int): String = when (reason) {
        C.SELECTION_REASON_INITIAL -> "initial selection when the stream started"
        C.SELECTION_REASON_ADAPTIVE -> "adaptive: the player judged the link"
        C.SELECTION_REASON_MANUAL -> "manual: a track constraint or override asked for it"
        C.SELECTION_REASON_TRICK_PLAY -> "trick play"
        C.SELECTION_REASON_UNKNOWN -> "unknown: the player gave no reason"
        else -> "reason code $reason"
    }

    fun of(from: String, to: String, reason: Int, live: Boolean): String =
        "dewidebug ${if (live) "live " else ""}video switch from [$from] to [$to], ${reasonText(reason)} " +
            "(selection reason code $reason; named when the segments of the new rendition were requested)"
}
