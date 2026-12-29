package com.dewijones92.totum.playback.cast.tv

/** How long a TV and a phone know each other: always on a person's own TV, or for a visit, which ends by itself. */
public sealed interface TvStay {

    public data object Mine : TvStay

    public data class Visit(val untilMs: Long) : TvStay
}
