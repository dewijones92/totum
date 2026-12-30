package com.dewijones92.totum.playback

import android.os.Bundle

internal const val EXTRA_CAPTIONS: String = "com.dewijones92.totum.CAPTIONS"
internal const val EXTRA_CAPTIONS_AT: String = "com.dewijones92.totum.CAPTIONS_AT"

/** Which captions are switched on, null for none, and since when that is known ([atMs], by the clock of the phone). */
internal data class CaptionsChosen(val language: String?, val atMs: Long)

/** An item has the choice of the moment when it was made, so no order of events can lose it. */
internal fun Bundle.putCaptions(chosen: CaptionsChosen) {
    putString(EXTRA_CAPTIONS, chosen.language)
    putLong(EXTRA_CAPTIONS_AT, chosen.atMs)
}

internal fun Bundle?.captionsChosen(): CaptionsChosen? =
    this?.takeIf { it.containsKey(EXTRA_CAPTIONS_AT) }
        ?.let { CaptionsChosen(it.getString(EXTRA_CAPTIONS), it.getLong(EXTRA_CAPTIONS_AT)) }
