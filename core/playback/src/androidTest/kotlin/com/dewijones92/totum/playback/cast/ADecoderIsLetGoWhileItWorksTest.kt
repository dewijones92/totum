package com.dewijones92.totum.playback.cast

import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.net.Uri
import android.view.Surface
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/** A memory that is freed too early ends the whole app, and this test with it. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ADecoderIsLetGoWhileItWorksTest {

    private class Works(val packets: PacketsIn, val close: () -> Unit)

    private class Packet(val bytes: ByteArray, val timeUs: Long)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test(timeout = 180_000)
    fun aSoundThatIsStoppedWhileItsPacketsAreDecodedEndsNothingElse() =
        stoppedAgainAndAgain("tone-dts.mka", "audio/", SOUNDS) {
            val decoder = CastSoundDecoders.of(it, "a sound that is stopped")
            assertEquals(BUNDLED_FFMPEG, decoder.name)
            Works(decoder, decoder::close)
        }

    @Test(timeout = 180_000)
    fun aPictureThatIsStoppedWhileItsPacketsAreDecodedEndsNothingElse() {
        val texture = SurfaceTexture(0)
        val paper = Surface(texture)
        stoppedAgainAndAgain("odd-h264-10bit.mp4", "video/", PICTURES) {
            val decoder = BundledPictureDecoder.of(it, paper, LARGEST_PACKET)
            Works(decoder, decoder::close)
        }
        paper.release()
        texture.release()
    }

    private fun stoppedAgainAndAgain(asset: String, kind: String, times: Int, decoderFor: (MediaFormat) -> Works) {
        val (format, packets) = readFrom(asset, kind)
        repeat(times) { round ->
            val works = decoderFor(format)
            for (packet in packets) {
                val room = works.packets.room() ?: break
                room.put(packet.bytes)
                works.packets.queue(packet.bytes.size, packet.timeUs)
            }
            workFor(micros = round % MOST_MICROS)
            Thread.currentThread().interrupt()
            works.close()
            assertTrue("the interrupt is not lost", Thread.interrupted())
        }
        assertEquals("all are gone", 0, DecodersGoing.ofTheApp.stillGoing)
    }

    /** One packet of sound takes some micros, too few for a sleep. Each round stops at another place in it. */
    private fun workFor(micros: Int) {
        val until = System.nanoTime() + micros * 1_000L
        while (System.nanoTime() < until) Thread.onSpinWait()
    }

    private fun readFrom(asset: String, kind: String): Pair<MediaFormat, List<Packet>> {
        val file = File(context.cacheDir, "stopped-$asset")
        instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
        val extractor = castExtractor(context, Uri.fromFile(file))
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith(kind)
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val room = ByteBuffer.allocateDirect(LARGEST_PACKET)
        val packets = ArrayList<Packet>()
        while (packets.size < PACKETS) {
            room.clear()
            val size = extractor.readSampleData(room, 0)
            if (size < 0) break
            room.position(0)
            room.limit(size)
            packets += Packet(ByteArray(size).also { room.get(it) }, extractor.sampleTime)
            extractor.advance()
        }
        extractor.release()
        return format to packets
    }

    private companion object {
        const val SOUNDS = 4_000
        const val PICTURES = 200
        const val MOST_MICROS = 1_000
        const val PACKETS = 8
        const val LARGEST_PACKET = 4 * 1024 * 1024
    }
}
