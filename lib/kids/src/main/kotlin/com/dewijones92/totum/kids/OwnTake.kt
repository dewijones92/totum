package com.dewijones92.totum.kids

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

public object OwnTake {
    public const val RATE: Int = 48_000
    public const val MOST_SAMPLES: Int = RATE * 4

    private const val FRAME = RATE / 100
    private const val FEWEST_FRAMES = 10
    private const val KEEP_BEFORE = 6
    private const val KEEP_AFTER = 14
    private const val LONGEST_PAUSE = 25
    private const val SHORTEST_WORD = 6
    private const val FAINTEST = -50.0
    private const val LEAST_ABOVE_THE_ROOM = 10.0
    private const val OVER_THE_ROOM = 8.0
    private const val DEEPEST = 42.0
    private const val SHALLOWEST = 12.0
    private const val QUIET_SHARE = 20
    private const val FADE_IN = RATE / 200
    private const val FADE_OUT = RATE / 25
    private const val PEAK = -1.0
    private const val MOST_GAIN = 36.0
    private const val FULL_SCALE = 32_768.0
    private const val ALMOST_NOTHING = 1e-9
    private const val AMPLITUDE_DB = 20.0
    private const val TEN = 10.0
    private const val HEADER_BYTES = 44
    private const val FORMAT_BYTES = 16
    private const val RIFF_BYTES = 8
    private const val BITS = 16

    public fun tidied(heard: ShortArray): ShortArray? {
        if (heard.size < FRAME * FEWEST_FRAMES) return null
        val middle = heard.average()
        val samples = DoubleArray(heard.size) { (heard[it] - middle) / FULL_SCALE }
        val spoken = whereSpoken(samples) ?: return null
        val cut = samples.copyOfRange(spoken.first, spoken.last + 1)
        fade(cut)
        val gain = gainFor(cut)
        return ShortArray(cut.size) { (cut[it] * gain * FULL_SCALE).roundToInt().toShort() }
    }

    public fun asWav(samples: ShortArray, rate: Int = RATE): ByteArray {
        val soundBytes = samples.size * Short.SIZE_BYTES
        val wav = ByteBuffer.allocate(HEADER_BYTES + soundBytes).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(HEADER_BYTES - RIFF_BYTES + soundBytes).put("WAVE".toByteArray())
        wav.put("fmt ".toByteArray()).putInt(FORMAT_BYTES).putShort(1).putShort(1)
        wav.putInt(rate).putInt(rate * Short.SIZE_BYTES).putShort(Short.SIZE_BYTES.toShort()).putShort(BITS.toShort())
        wav.put("data".toByteArray()).putInt(soundBytes)
        samples.forEach { wav.putShort(it) }
        return wav.array()
    }

    private fun whereSpoken(samples: DoubleArray): IntRange? {
        val levels = DoubleArray(samples.size / FRAME) { levelOf(samples, it * FRAME) }
        val loudest = levels.max()
        val room = levels.sorted()[levels.size / QUIET_SHARE]
        if (loudest < FAINTEST || loudest - room < LEAST_ABOVE_THE_ROOM) return null
        val from = maxOf(loudest - DEEPEST, minOf(room + OVER_THE_ROOM, loudest - SHALLOWEST))
        val words = stretches(levels.indices.filter { levels[it] > from }).filter { it.count() >= SHORTEST_WORD }
        if (words.isEmpty()) return null
        val first = maxOf(words.first().first - KEEP_BEFORE, 0)
        val last = minOf(words.last().last + KEEP_AFTER, levels.lastIndex)
        return first * FRAME until (last + 1) * FRAME
    }

    private fun levelOf(samples: DoubleArray, start: Int): Double {
        val power = (start until start + FRAME).sumOf { samples[it] * samples[it] } / FRAME
        return AMPLITUDE_DB * log10(sqrt(power) + ALMOST_NOTHING)
    }

    private fun stretches(loud: List<Int>): List<IntRange> {
        val made = mutableListOf<IntRange>()
        loud.forEach { frame ->
            val last = made.lastOrNull()
            if (last != null && frame - last.last <= LONGEST_PAUSE) {
                made[made.lastIndex] = last.first..frame
            } else {
                made.add(frame..frame)
            }
        }
        return made
    }

    private fun fade(cut: DoubleArray) {
        repeat(minOf(FADE_IN, cut.size)) { cut[it] *= it / FADE_IN.toDouble() }
        repeat(minOf(FADE_OUT, cut.size)) { cut[cut.lastIndex - it] *= it / FADE_OUT.toDouble() }
    }

    private fun gainFor(cut: DoubleArray): Double {
        val wanted = Loudness.OF_THE_CLIPS - Loudness.of(cut)
        val room = PEAK - AMPLITUDE_DB * log10(cut.maxOf { abs(it) } + ALMOST_NOTHING)
        return TEN.pow(minOf(wanted, room, MOST_GAIN) / AMPLITUDE_DB)
    }
}
