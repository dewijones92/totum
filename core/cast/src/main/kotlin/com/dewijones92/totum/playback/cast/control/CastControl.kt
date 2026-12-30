package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.SourceReach
import java.io.IOException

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
    public val rate: Float = 1f,
    public val buffering: Boolean = false,
) {
    public val playsNow: Boolean?
        get() = when {
            playing -> true
            paused -> false
            else -> null
        }

    public fun movedTo(positionMs: Long, atMs: Long): CastReading =
        CastReading(positionMs, durationMs, playing, atMs, paused, isOwnGuess = true, rate, buffering)

    public fun positionAt(now: Long): Long =
        if (playing) positionMs + ((now - atMs).coerceAtLeast(0) * rate).toLong() else positionMs
}

public data class WhyItFailed(
    public val why: String,
    public val helps: String = "",
    public val reason: Reason = Reason.STOPPED_WITH_AN_ERROR,
) {
    public val inFull: String get() = if (helps.isBlank()) why else "$why. $helps"

    public val onTheCard: Why get() = Why(reason, inFull.removeSuffix("."))
}

public fun notReached(device: String, cause: IOException): WhyItFailed? =
    SourceReach.unreachable(device, cause)?.let {
        WhyItFailed("it could not be reached: ${it.how}", reason = Reason.NO_ANSWER)
    }

@Suppress("TooManyFunctions")
public interface CastControl : TakesFiles {
    public fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean)
    public fun load(what: CastLoad): Unit = load(what.url, what.contentType, what.title, what.startAtMs, what.picture)
    override fun takes(file: FileKind): TakesFile = TakesFile.As(file.type)

    /** What reads DASH, a Chromecast or a page, takes only our pieces, unless it says otherwise. */
    override val takesNone: NoOriginal?
        get() = when {
            format == CastFormat.DASH -> NoOriginal.THIS_WAY_CANNOT_CARRY_IT
            showsPictures -> null
            else -> NoOriginal.NO_SCREEN
        }
    public fun pause(paused: Boolean)
    public fun seek(positionMs: Long)
    public fun rate(rate: Float) {}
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
    public val whyFailed: WhyItFailed? get() = null
    public val way: SendWay get() = SendWay.UNKNOWN
    public val model: String? get() = null
    public val screen: CastScreen? get() = null
    public val canPlay: CanPlay? get() = null
    public val cannotPlay: List<CannotPlay> get() = emptyList()
    public val keepsAddressesPrivate: Boolean get() = false
    public val playsOnlyFromThePhone: Boolean get() = false
    public val format: CastFormat get() = CastFormat.DASH
    public val showsPictures: Boolean get() = true
    public val showsStills: Boolean get() = false

    /** What a person is told when only the sound is sent. Null when the device itself lists no picture. */
    public val whySoundOnly: String? get() = null

    /** It may be playing on, but has said nothing for a while: where it is now is a guess. */
    public val outOfTouch: Boolean get() = false
    public var startsPaused: Boolean
        get() = false
        set(value) {}
    public fun captions(trackId: Int?) {}

    /** Whether it tells which captions it has and changes them while it plays. Others get the item once more. */
    public val listsCaptions: Boolean get() = false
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
