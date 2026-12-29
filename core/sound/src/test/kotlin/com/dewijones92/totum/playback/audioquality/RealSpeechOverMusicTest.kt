package com.dewijones92.totum.playback.audioquality

import com.dewijones92.totum.playback.LoudnessBoost
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.audioquality.RealSpeech.RATE
import com.dewijones92.totum.playback.audioquality.RealSpeech.clip
import com.dewijones92.totum.playback.audioquality.RealSpeech.gained
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class RealSpeechOverMusicTest {

    private val musicAlone = RATE * MUSIC_SECONDS
    private val voice = gained(clip.copyOfRange(0, RATE * VOICE_SECONDS), VOICE_DB)

    private val mixed: ShortArray by lazy {
        val total = musicAlone + voice.size
        ShortArray(total) { i ->
            val bed = chord(i) * if (i < musicAlone) LOUD_BED else QUIET_BED
            val talk = if (i >= musicAlone) voice[i - musicAlone] / FULL else 0.0
            ((bed + talk) * FULL).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun chord(i: Int): Double {
        val t = i.toDouble() / RATE
        val beat = if ((t * BEATS_PER_SECOND) % 1.0 < 0.5) 1.0 else 0.6
        return beat * listOf(220.0, 277.18, 329.63).sumOf { hz -> sin(2 * PI * hz * t) } / 3
    }

    private fun run(way: VolumeBoost): ShortArray {
        val boost = LoudnessBoost(RATE).apply { level = way }
        val out = ArrayList<Short>(mixed.size)
        var at = 0
        while (at < mixed.size) {
            val end = minOf(mixed.size, at + CHUNK)
            val result = boost.process(mixed.copyOfRange(at, end), end - at)
            for (k in 0 until boost.outputSamples) out += result[k]
            at = end
        }
        val tail = boost.drain()
        for (k in 0 until boost.outputSamples) out += tail[k]
        return out.toShortArray()
    }

    private fun ShortArray.rms(from: Int, to: Int): Double {
        var sum = 0.0
        for (k in from until minOf(to, size)) sum += this[k].toDouble() * this[k]
        return sqrt(sum / (minOf(to, size) - from))
    }

    @Test
    fun `after a loud music intro evening out has the quiet voice loud at once`() {
        val auto = run(VolumeBoost.AUTO)
        val even = run(VolumeBoost.EVEN_OUT)
        val from = musicAlone + RATE / 2
        val to = musicAlone + RATE * 3
        val autoEarly = auto.rms(from, to)
        val evenEarly = even.rms(from, to)
        val heard = "first seconds AUTO ${autoEarly.toInt()}, EVEN_OUT ${evenEarly.toInt()}"
        println("dewidebug speech after loud music: $heard")
        assertTrue(heard, evenEarly > autoEarly * EARLY_ADVANTAGE)
    }

    @Test
    fun `it does not clip`() {
        assertEquals(0, run(VolumeBoost.EVEN_OUT).count { abs(it.toInt()) >= Short.MAX_VALUE - 1 })
    }

    private companion object {
        const val MUSIC_SECONDS = 8
        const val VOICE_SECONDS = 20
        const val VOICE_DB = -12.0
        const val LOUD_BED = 0.25
        const val QUIET_BED = 0.006
        const val BEATS_PER_SECOND = 2.0
        const val FULL = 32_767.0
        const val CHUNK = 4_096
        const val EARLY_ADVANTAGE = 2.0
    }
}
