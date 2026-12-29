package com.dewijones92.totum.playback.cast

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.playback.BoostingAudioProcessor
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@UnstableApi
class TheLastSoundIsSentTooTest {

    @Test
    fun `with silences cut and the boost on, the end of an item is not lost`() {
        assertEquals(TONE_FRAMES, framesThrough(listOf(cutter(), booster())))
    }

    @Test
    fun `nor with one of them`() {
        assertEquals(TONE_FRAMES, framesThrough(listOf(cutter())))
        assertEquals(TONE_FRAMES, framesThrough(listOf(booster())))
    }

    private fun cutter() = SilenceCuttingAudioProcessor().apply { enabled = true }

    private fun booster() = BoostingAudioProcessor().apply { level = VolumeBoost.AUTO }

    private fun framesThrough(processors: List<AudioProcessor>): Int {
        processors.forEach {
            it.configure(AudioProcessor.AudioFormat(RATE, 1, C.ENCODING_PCM_16BIT))
            it.flush(AudioProcessor.StreamMetadata.DEFAULT)
        }
        val whileItComes = processors.fold(tone()) { sound, processor ->
            processor.queueInput(sound)
            processor.taken()
        }
        return (lastSoundOf(processors) + whileItComes).sumOf { it.remaining() } / BYTES_PER_SAMPLE
    }

    private fun tone(): ByteBuffer {
        val sound = ByteBuffer.allocateDirect(TONE_FRAMES * BYTES_PER_SAMPLE).order(ByteOrder.nativeOrder())
        repeat(TONE_FRAMES) { sound.putShort((LOUD * sin(2 * PI * TONE_HZ * it / RATE)).toInt().toShort()) }
        return sound.apply { flip() }
    }

    private companion object {
        const val RATE = 48_000
        const val TONE_FRAMES = 3 * RATE
        const val TONE_HZ = 440.0
        const val LOUD = 8_000
        const val BYTES_PER_SAMPLE = 2
    }
}
