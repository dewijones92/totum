package com.dewijones92.totum.playback.cast.tv

public data class TvLoad(
    val load: Long,
    val url: String,
    val positionMs: Long,
    val play: Boolean,
    val rate: Float,
    val title: String,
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
}

public data class TvFailure(val kind: Kind, val detail: String = "") {
    public enum class Kind { PICTURE, SOUND, NOT_REACHED, NOT_FROM_THE_PHONE, NOT_ON_SCREEN, OTHER }

    public fun onTheWire(): String = "$MARK${kind.name}:${detail.take(DETAIL_CHARS)}"

    public companion object {
        private const val MARK = "totum-tv:"
        private const val DETAIL_CHARS = 200

        public fun read(error: String): TvFailure {
            val said = error.removePrefix(MARK)
            val kind = Kind.entries.firstOrNull { it.name == said.substringBefore(':') }
            return if (kind == null) TvFailure(Kind.OTHER, error) else TvFailure(kind, said.substringAfter(':', ""))
        }
    }
}
