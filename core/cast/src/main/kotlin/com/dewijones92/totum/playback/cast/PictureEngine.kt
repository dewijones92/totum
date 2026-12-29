package com.dewijones92.totum.playback.cast

/** The picture as it is seen, so [width] and [height] are those after any turning. */
public class PictureProbe(
    public val codec: String,
    public val width: Int,
    public val height: Int,
    public val durationUs: Long,
) {
    override fun toString(): String = "$codec ${width}x$height"
}

/** [mostFps] thins out a faster picture, it adds nothing to a slower one. */
public data class ConvertedShape(
    public val width: Int,
    public val height: Int,
    public val rung: Int,
    public val mostFps: Int,
    public val kbps: Int,
) {
    override fun toString(): String = "${width}x$height, at most ${mostFps}fps, ${kbps}kbps"
}

/** The encoder does not take this shape. It may take a smaller one. */
public class ShapeRefused(shape: ConvertedShape, cause: Throwable) :
    IllegalStateException("the encoder does not take $shape: ${cause.message}", cause)

public class ConvertPlan(
    public val shape: ConvertedShape,
    public val label: String,
    public val startUs: Long,
    public val endUs: Long,
    public val trustedEndUs: Long? = null,
)

/** Takes H.264 pictures in order, as the encoder makes them: with start codes, and none that refers to a later one. */
public interface ConvertSink {
    /** The next piece begins at the first key frame from here on. */
    public val nextKeyUs: Long

    public fun stale(): Boolean
    public fun waitWhileAhead()

    /** How long a read from the source took. A slow source is no slow phone. */
    public fun hasRead(ns: Long): Unit = Unit

    /** What the encoder says before its first picture. */
    public fun parameters(bytes: ByteArray)
    public fun picture(atUs: Long, key: Boolean, bytes: ByteArray)
}

/** Turns any picture it can decode into plain H.264: 8 bits, no HDR. [convert] returns when it is through, or stale. */
public interface PictureEngine {
    public val summary: String
    public fun probe(): PictureProbe
    public fun convert(plan: ConvertPlan, sink: ConvertSink)
    public fun close()
}

public interface PictureEngines {
    public val tooHot: Boolean get() = false
    public fun open(mediaId: String, source: String, label: String): PictureEngine
}
