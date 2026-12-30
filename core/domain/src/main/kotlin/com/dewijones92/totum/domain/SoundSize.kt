package com.dewijones92.totum.domain

import com.dewijones92.totum.common.Carries
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * How much the sound of something can weigh (ADR 345).
 *
 * YouTube's best sound is about 130 to 260 kbit/s, so 320 and 20 MB of room is generous. A file the site itself calls
 * sound may be lossless, and is measured as uncompressed sound instead. A length nobody knows is taken for two hours.
 */
public object SoundSize {

    public fun atMost(length: Duration?, carries: Carries?): Long {
        val rate = if (carries == Carries.SOUND) UNCOMPRESSED_BYTES_PER_S else GOOD_SOUND_BYTES_PER_S
        return (length ?: LENGTH_NOT_KNOWN).inWholeSeconds.coerceAtLeast(0) * rate + ROOM_BYTES
    }

    private const val GOOD_SOUND_BYTES_PER_S = 320_000L / 8
    private const val UNCOMPRESSED_BYTES_PER_S = 1_536_000L / 8
    private const val ROOM_BYTES = 20 * BYTES_PER_MB
    private val LENGTH_NOT_KNOWN = 2.hours
}
