package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.CastFormat

public data class CastTrack(
    public val id: Int,
    public val language: String?,
    public val name: String?,
)

public class CastReading(
    public val positionMs: Long,
    public val durationMs: Long?,
    public val playing: Boolean,
    public val atMs: Long,
    public val paused: Boolean = false,
    public val isOwnGuess: Boolean = false,
) {
    public val playsNow: Boolean?
        get() = when {
            playing -> true
            paused -> false
            else -> null
        }

    public fun movedTo(positionMs: Long, atMs: Long): CastReading =
        CastReading(positionMs, durationMs, playing, atMs, paused, isOwnGuess = true)

    public fun positionAt(now: Long): Long =
        if (playing) positionMs + (now - atMs).coerceAtLeast(0) else positionMs
}

@Suppress("TooManyFunctions")
public interface CastControl : TakesFiles {
    public fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean)
    public fun load(what: CastLoad): Unit = load(what.url, what.contentType, what.title, what.startAtMs, what.picture)
    override fun takes(file: FileKind): TakesFile = TakesFile.As(file.type)
    override val takesNone: NoOriginal? get() = NoOriginal.NO_SCREEN.takeUnless { showsPictures }
    public fun pause(paused: Boolean)
    public fun seek(positionMs: Long)
    public fun volume(percent: Int)
    public fun volumeRefusal(): String? = null
    public fun volumePercent(): Int?
    public fun stop()
    public fun release()
    public fun reading(): CastReading?
    public var onEnded: (failed: Boolean) -> Unit
    public var onLost: (reason: String) -> Unit
    public suspend fun reachable(): Boolean
    public val whyUnreachable: String? get() = null
    public val way: SendWay get() = SendWay.UNKNOWN
    public val model: String? get() = null
    public val screen: CastScreen? get() = null
    public val keepsAddressesPrivate: Boolean get() = false
    public val format: CastFormat get() = CastFormat.DASH
    public val showsPictures: Boolean get() = true
    public val showsStills: Boolean get() = false
    public fun captions(trackId: Int?) {}
    public val captionTracks: List<CastTrack> get() = emptyList()
    public val activeCaption: Int? get() = null
    public var onTracks: () -> Unit
        get() = {}
        set(value) {}
    public var onSeekRefused: (positionMs: Long, why: String) -> Unit
        get() = { _, _ -> }
        set(value) {}
    public var onPlaysNow: (playing: Boolean) -> Unit
        get() = {}
        set(value) {}
    public var onStartMissed: (wantedMs: Long) -> Unit
        get() = {}
        set(value) {}
}
