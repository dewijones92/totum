package com.dewijones92.totum.playback.cast

/** The rate at which a sound goes to a TV: its own where every AAC encoder and TV knows it, and 48 kHz otherwise. */
public object CastRate {

    private val KNOWN = setOf(8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000)

    public fun forSource(sampleRate: Int): Int = if (sampleRate in KNOWN) sampleRate else HIGHEST

    private const val HIGHEST = 48_000
}
