package com.dewijones92.totum.tv

import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay.Why
import com.dewijones92.totum.playback.cast.tv.TvFailure

internal data class PartOfIt(
    val about: CannotPlay,
    val words: String,
    val plays: Boolean,
    val isProtected: Boolean = false,
    val mayFail: Boolean = false,
)

internal data class WhatOfItPlays(val cannot: List<CannotPlay>, val failure: TvFailure?)

internal fun whatOfItPlays(parts: List<PartOfIt>, playWhatYouCan: Boolean): WhatOfItPlays {
    val lost = parts.filterNot { it.plays }
    val worst = lost.minByOrNull { it.about.part }
    val cannot = parts.filter { !it.plays || it.mayFail }.map { it.about }
    return when {
        worst == null -> WhatOfItPlays(cannot, null)
        lost.any { it.isProtected } -> WhatOfItPlays(emptyList(), TvFailure(TvFailure.Kind.PROTECTED))
        playWhatYouCan && lost.size < parts.size -> WhatOfItPlays(cannot, null)
        else -> WhatOfItPlays(cannot, TvFailure(worst.about.failureKind, worst.words))
    }
}

private val CannotPlay.failureKind: TvFailure.Kind
    get() = when {
        why != Why.NO_DECODER -> TvFailure.Kind.DECODER
        part == CannotPlay.Part.PICTURE -> TvFailure.Kind.PICTURE
        else -> TvFailure.Kind.SOUND
    }
