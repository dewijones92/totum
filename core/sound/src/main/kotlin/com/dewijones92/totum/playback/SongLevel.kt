package com.dewijones92.totum.playback

import kotlin.math.pow

public object SongLevel {

    public const val TARGET_LUFS: Double = -18.0
    private const val MOST_DB = 20.0
    private const val DECIBELS = 20.0

    public fun liftDb(lufs: Double): Double = (TARGET_LUFS - lufs).coerceIn(0.0, MOST_DB)

    public fun gainFor(lufs: Double): Float = 10.0.pow(liftDb(lufs) / DECIBELS).toFloat()
}
