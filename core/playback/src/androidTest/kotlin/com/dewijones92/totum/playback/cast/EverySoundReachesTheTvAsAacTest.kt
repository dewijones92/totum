package com.dewijones92.totum.playback.cast

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@UnstableApi
@RunWith(AndroidJUnit4::class)
class EverySoundReachesTheTvAsAacTest {

    private class Collect : TranscodeSink {
        val segments = sortedMapOf<Int, ByteArray>()
        val sourceEndsUs = ArrayList<Long>()
        override fun waitWhileAhead(segment: Int) = Unit
        override fun stale(): Boolean = false
        override fun publish(segment: Int, bytes: ByteArray, tvEndUs: Long, sourceEndUs: Long) {
            segments[segment] = bytes
            sourceEndsUs += sourceEndUs
        }
        override fun ended(tvEndUs: Long) = Unit
    }

    private class Heard(val samples: List<Short>, val rate: Int, val sourceUs: Long) {
        val ms: Long get() = samples.size * 1_000L / rate
        val loudness: Double get() = sqrt(samples.sumOf { it.toDouble() * it } / samples.size.coerceAtLeast(1))
        val hertz: Double get() = samples.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } * 1_000.0 / ms
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test(timeout = 120_000)
    fun dtsIsHeard() = assertHeard("tone-dts.mka")

    @Test(timeout = 120_000)
    fun trueHdIsHeard() = assertHeard("tone-truehd.mka")

    @Test(timeout = 120_000)
    fun dolbyDigitalIsHeard() = assertHeard("tone-ac3.mka")

    @Test(timeout = 120_000)
    fun dolbyDigitalPlusIsHeard() = assertHeard("tone-eac3.mka")

    @Test(timeout = 120_000)
    fun aStudioRateBecomes48kHzAtTheSamePitchAndLength() {
        val heard = sent(tone("tone-96k.wav", rate = 96_000, bits = 16))

        assertEquals(48_000, heard.rate)
        assertEquals("the pitch", TONE_HZ, heard.hertz, 10.0)
        assertAsLongAndNotSilent(heard)
    }

    @Test(timeout = 120_000)
    fun aTwentyFourBitSoundIsTheSameTone() {
        val heard = sent(tone("tone-24bit.wav", rate = 48_000, bits = 24))

        assertEquals("the pitch", TONE_HZ, heard.hertz, 10.0)
        assertAsLongAndNotSilent(heard)
    }

    @Test(timeout = 120_000)
    fun aPauseIsCountedWhereItIsAndNothingIsMissingAtTheEnd() {
        val file = tone("tone-pause.wav", rate = 48_000, bits = 16, seconds = 12, silentMs = 4_200..8_200)
        val cutter = { SilenceCuttingAudioProcessor() }
        val sink = Collect()

        transcode(MediaCodecAudioEngine(context, uriOf(file), file.name, { VolumeBoost.AUTO }, cutter), file, sink)

        assertEquals("the first piece ends before the pause", FRAMES * 1_024 / 48.0, sink.sourceEndsUs[0] / 1e3, 60.0)
        assertEquals("the last piece ends with the item", 12_000.0, sink.sourceEndsUs.last() / 1e3, 200.0)
    }

    private fun assertHeard(asset: String) {
        val file = File(context.cacheDir, "sent-$asset")
        instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
        assertAsLongAndNotSilent(sent(file))
    }

    private fun assertAsLongAndNotSilent(heard: Heard) {
        val sourceMs = heard.sourceUs / 1_000
        assertTrue("${heard.ms}ms of sound from ${sourceMs}ms", abs(heard.ms - sourceMs) < 200)
        assertTrue("its loudness is ${heard.loudness}", heard.loudness > 300)
    }

    private fun sent(file: File): Heard {
        val engine = MediaCodecAudioEngine(context, uriOf(file), file.name, { VolumeBoost.OFF }, null)
        val sink = Collect()
        val (format, probed) = transcode(engine, file, sink)
        val made = File(context.cacheDir, "${file.name}.mp4")
        made.outputStream().use { out ->
            out.write(Fmp4Aac.init(format))
            sink.segments.values.forEach(out::write)
        }
        return Heard(firstChannelOf(made), probed.sampleRate, probed.durationUs)
    }

    private fun transcode(engine: AudioEngine, file: File, sink: TranscodeSink): Pair<AacFormat, AudioProbe> {
        val probed = engine.probe()
        val format = AacFormat(probed.sampleRate, probed.channels, aacLc(probed.sampleRate, probed.channels))
        engine.transcode(TranscodePlan(format, FRAMES, 0, file.name, 0, probed.durationUs), sink)
        engine.close()
        return format to probed
    }

    private fun uriOf(file: File) = Uri.fromFile(file).toString()

    private fun firstChannelOf(file: File): List<Short> {
        val extractor = castExtractor(context, Uri.fromFile(file))
        extractor.selectTrack(0)
        val decoder = CastSoundDecoders.of(extractor.getTrackFormat(0), "what the TV got")
        val heard = ArrayList<Short>()
        var fed = false
        while (!decoder.isDone) {
            val room = if (fed) null else decoder.room()
            if (room != null) {
                val n = extractor.readSampleData(room, 0)
                if (n < 0) decoder.end() else decoder.queue(n, extractor.sampleTime)
                fed = n < 0
                extractor.advance()
            }
            decoder.drain { sound ->
                val pcm = sound.pcm.asShortBuffer()
                for (at in 0 until pcm.remaining() step sound.channels) heard += pcm.get(at)
            }
        }
        decoder.close()
        extractor.release()
        return heard
    }

    private fun tone(
        name: String,
        rate: Int,
        bits: Int,
        seconds: Int = TONE_SECONDS,
        silentMs: IntRange = IntRange.EMPTY,
    ): File {
        val frames = rate * seconds
        val frameBytes = bits / 8 * 2
        val bytes = ByteBuffer.allocate(WAV_HEADER + frames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(WAV_HEADER - 8 + frames * frameBytes).put("WAVEfmt ".toByteArray())
        bytes.putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * frameBytes)
        bytes.putShort(frameBytes.toShort()).putShort(bits.toShort())
        bytes.put("data".toByteArray()).putInt(frames * frameBytes)
        repeat(frames) { n ->
            val loud = if ((n * 1_000L / rate).toInt() in silentMs) 0 else HALF_LOUD
            val value = (sin(2 * PI * TONE_HZ * n / rate) * loud).toInt()
            repeat(2) {
                if (bits == 24) bytes.put(0)
                bytes.putShort(value.toShort())
            }
        }
        return File(context.cacheDir, name).apply { writeBytes(bytes.array()) }
    }

    private fun aacLc(rate: Int, channels: Int): ByteArray {
        val index = listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000).indexOf(rate)
        val v = (2 shl 11) or (index shl 7) or (channels shl 3)
        return byteArrayOf((v shr 8).toByte(), v.toByte())
    }

    private companion object {
        const val FRAMES = 188
        const val TONE_HZ = 440.0
        const val TONE_SECONDS = 3
        const val HALF_LOUD = 16_000
        const val WAV_HEADER = 44
    }
}
