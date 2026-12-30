package com.dewijones92.totum.playback

import kotlin.math.log10

public class LoudnessMeter(private val sampleRate: Int, private val channels: Int) {

    private val weighting = List(channels) { KWeighting(sampleRate) }
    private val hopFrames = (sampleRate / HOPS_PER_SECOND).coerceAtLeast(1)
    private val lastHops = DoubleArray(HOPS_PER_BLOCK)
    private var hops = 0L
    private var hopSum = 0.0
    private var hopFill = 0
    private val blocksAt = LongArray(BINS)
    private val powerAt = DoubleArray(BINS)

    public val heardSeconds: Long get() = hops / HOPS_PER_SECOND

    public fun add(samples: ShortArray, count: Int) {
        for (at in 0..count - channels step channels) {
            for (channel in 0 until channels) {
                val heard = weighting[channel].next(samples[at + channel] / FULL_SCALE)
                hopSum += heard * heard
            }
            if (++hopFill == hopFrames) hopDone()
        }
    }

    public fun lufs(): Double? {
        val everything = averageFrom(0) ?: return null
        return averageFrom(binOf(lufsOf(everything) - RELATIVE_GATE_DB))?.let(::lufsOf)
    }

    private fun hopDone() {
        lastHops[(hops % HOPS_PER_BLOCK).toInt()] = hopSum / hopFrames
        hops++
        hopSum = 0.0
        hopFill = 0
        if (hops < HOPS_PER_BLOCK) return
        val power = lastHops.average()
        val loudness = lufsOf(power)
        if (loudness <= QUIETEST_LUFS) return
        val bin = binOf(loudness)
        blocksAt[bin]++
        powerAt[bin] += power
    }

    private fun averageFrom(bin: Int): Double? {
        var blocks = 0L
        var power = 0.0
        for (k in bin until BINS) {
            blocks += blocksAt[k]
            power += powerAt[k]
        }
        return if (blocks == 0L) null else power / blocks
    }

    private fun binOf(lufs: Double): Int = ((lufs - QUIETEST_LUFS) * BINS_PER_DB).toInt().coerceIn(0, BINS - 1)

    private fun lufsOf(power: Double): Double =
        if (power <= 0.0) SILENT else OFFSET_LUFS + POWER_DECIBELS * log10(power)

    private companion object {
        const val HOPS_PER_SECOND = 10
        const val HOPS_PER_BLOCK = 4
        const val QUIETEST_LUFS = -70.0
        const val RELATIVE_GATE_DB = 10.0
        const val OFFSET_LUFS = -0.691
        const val SILENT = -120.0
        const val POWER_DECIBELS = 10.0
        const val BINS_PER_DB = 10
        const val BINS = 800
        const val FULL_SCALE = 32_768.0
    }
}
