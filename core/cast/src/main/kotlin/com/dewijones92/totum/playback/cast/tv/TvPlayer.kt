package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay

public data class TvLoad(
    val load: Long,
    val url: String,
    val positionMs: Long,
    val play: Boolean,
    val rate: Float,
    val title: String,
    val mime: String? = null,
    val anyAddress: Boolean = false,
    val playWhatYouCan: Boolean = false,
    val home: HomeKey? = null,
)

public data class TvPlayerNow(
    val load: Long = 0L,
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val failure: TvFailure? = null,
    val volumePercent: Int? = null,
    val cannot: List<CannotPlay> = emptyList(),
)

public interface TvPlayer {
    public var onChange: () -> Unit

    public fun load(load: TvLoad)

    public fun play()

    public fun pause()

    public fun seekTo(positionMs: Long)

    public fun rate(rate: Float)

    public fun volume(percent: Int)

    public fun stop()

    public fun now(): TvPlayerNow

    public fun canPlay(): CanPlay? = null
}
