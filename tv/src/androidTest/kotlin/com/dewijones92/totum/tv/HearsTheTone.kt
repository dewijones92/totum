package com.dewijones92.totum.tv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
internal class HearsTheTone : TeeAudioProcessor.AudioBufferSink {
    private var rate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var frames = 0L
    private var first = 0L
    private var last = 0L
    private var turns = 0
    private var above = false

    @Synchronized
    fun startAgain() {
        frames = 0
        turns = 0
        above = false
    }

    @Synchronized
    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz
        channels = channelCount
        this.encoding = encoding
        startAgain()
    }

    @Synchronized
    override fun handleBuffer(buffer: ByteBuffer) {
        if (encoding != C.ENCODING_PCM_16BIT) return
        val samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (at in 0 until samples.remaining() step channels) heard(samples[at].toInt())
    }

    private fun heard(sample: Int) {
        frames++
        val turned = if (above) sample < -LOUD else sample > LOUD
        if (!turned) return
        above = !above
        if (turns++ == 0) first = frames
        last = frames
    }

    @Synchronized
    fun hertz(): Double? {
        val heardFor = (last - first).toDouble() / rate
        return if (turns < FEWEST_TURNS) null else (turns - 1) / 2.0 / heardFor
    }

    override fun toString(): String =
        "${hertz()} Hz in $frames frames [rate=$rate channels=$channels encoding=$encoding]"

    private companion object {
        const val LOUD = 1_000
        const val FEWEST_TURNS = 880
    }
}
