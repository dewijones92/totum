package com.dewijones92.totum.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.karaoke.FourTracks
import com.dewijones92.totum.karaoke.KaraokeTrack
import com.dewijones92.totum.karaoke.KaraokeTracks
import com.dewijones92.totum.karaoke.MadeTracks
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.SongTracksMaker
import com.dewijones92.totum.karaoke.TrackPiece
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Real MP3 pieces, made as the karaoke page makes its own (`tools/karaoke/made-up-parts.py`), through this device's
 * decoder. Each part is a tone that rises in its own way, so where it lies can be measured to the sample.
 */
@RunWith(AndroidJUnit4::class)
class RealPiecesAreLaidSampleForSampleTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val dir = File(instrumentation.targetContext.cacheDir, "real-pieces")

    private fun track(part: SongPart) = KaraokeTrack(
        part,
        channels = if (part == SongPart.PIANO) 2 else 1,
        cutAtStart = 1_105,
        pieces = listOf(0 to 77_175, 55_125 to 77_175).mapIndexed { i, (from, samples) ->
            TrackPiece(HttpUrl.of("https://songs.example/parts/${part.name.lowercase()}.$i.mp3"), from, samples)
        },
    )

    @Test
    fun theWholeSongIsWhereItWasMade() {
        val maker = SongTracksMaker(
            dir,
            ending = ".wav",
            fetch = { address ->
                val name = address.value.substringAfterLast('/')
                instrumentation.context.assets.open("parts/$name").use { it.readBytes() }
            },
            decode = ::decodedPiece,
        )
        val made = runBlocking { maker.make(KaraokeTracks(RATE, SAMPLES, SongPart.entries.map(::track))) {} }

        val sound = ByteBuffer.wrap((made as MadeTracks.Ready).file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        sound.position(sound.capacity() - SAMPLES * FourTracks.CHANNELS * Short.SIZE_BYTES)
        val shorts = ShortArray(SAMPLES * FourTracks.CHANNELS).also { sound.asShortBuffer().get(it) }
        dir.deleteRecursively()
        listOf(0, SAMPLES / 2 - WINDOW / 2, SAMPLES - WINDOW).forEach { from ->
            (0 until FourTracks.CHANNELS).forEach { channel ->
                assertEquals("channel $channel from sample $from", 0, lateBy(shorts, channel, from))
            }
        }
    }

    /** By how many samples the sound in [channel] is late, from [from] on. */
    private fun lateBy(shorts: ShortArray, channel: Int, from: Int): Int {
        val made = DoubleArray(WINDOW) { made(from + it, channel) }
        return (-FARTHEST..FARTHEST).maxBy { late ->
            made.indices.sumOf { at ->
                shorts.getOrElse((from + at + late) * FourTracks.CHANNELS + channel) { 0 } * made[at]
            }
        }
    }

    private fun made(sample: Int, channel: Int): Double {
        val t = sample / RATE.toDouble()
        return sin(2 * PI * (START_HZ[channel] * t + RISE_HZ[channel] * t * t))
    }

    private companion object {
        const val RATE = 44_100
        const val SAMPLES = 132_300
        const val WINDOW = 8_000
        const val FARTHEST = 1_500
        val START_HZ = listOf(300.0, 500.0, 800.0, 1_100.0)
        val RISE_HZ = listOf(700.0, 500.0, 300.0, 200.0)
    }
}
