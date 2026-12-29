package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.Picture
import java.io.File

/** A photo on this device, as an item to send. For a TV that takes no photo it becomes a film of [LASTS_MS]. */
public object Stills {
    public const val LASTS_MS: Long = 60 * 60 * 1_000L

    public fun itemOf(photo: File): CastItem =
        CastItem("photo:${photo.name}", photo.path, durationMs = LASTS_MS, picture = Picture.YES)

    /** What kind of photo lies there, or null when it is none. */
    public fun typeOf(address: String): String? =
        if (address.startsWith("http")) null else SharedFiles.typeOf(File(CastStreamServer.pathOf(address)))
}

internal val CastItem.isStill: Boolean get() = Stills.typeOf(uri) != null
