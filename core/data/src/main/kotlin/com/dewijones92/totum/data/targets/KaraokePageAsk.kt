package com.dewijones92.totum.data.targets

import kotlinx.serialization.Serializable

/** The owner's karaoke page, told to the Pi with a song. The Pi holds it in memory only and tells nobody (ADR 330). */
@Serializable
public data class KaraokePageAsk(val address: String, val singer: Boolean = true) {
    override fun toString(): String = "a karaoke page, singer=$singer"
}
