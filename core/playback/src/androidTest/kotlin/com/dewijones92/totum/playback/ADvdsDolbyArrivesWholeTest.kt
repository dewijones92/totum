package com.dewijones92.totum.playback

import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.extractors.MpgBytes
import com.dewijones92.totum.extractors.totumExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/** A rising tone in 188 frames, no two alike. The film is from tools/ci/make-odd-films.sh. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ADvdsDolbyArrivesWholeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val film = instrumentation.context.assets.open(FILM).use { it.readBytes() }
    private val meant = MpgBytes.dolbyOf(film).let { sound ->
        sound.asList().chunked(sound.size / FRAMES).also { assertEquals(FRAMES, it.toSet().size) }
    }

    private fun framesOf(
        film: ByteArray,
        readers: ExtractorsFactory = totumExtractors(),
        fromUs: Long = 0,
    ): List<List<Byte>> {
        val file = File(context.cacheDir, FILM).also { it.writeBytes(film) }
        val extractor = MediaExtractorCompat(readers, DefaultDataSource.Factory(context))
        return try {
            extractor.setDataSource(Uri.fromFile(file), 0)
            val tracks = (0 until extractor.trackCount).filter {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AC3
            }
            extractor.selectTrack(tracks.single())
            if (fromUs > 0) extractor.seekTo(fromUs, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            generateSequence { extractor.nextFrame() }.toList()
        } finally {
            extractor.release()
            file.delete()
        }
    }

    private fun MediaExtractorCompat.nextFrame(): List<Byte>? {
        val room = ByteBuffer.allocateDirect(ROOM)
        val size = readSampleData(room, 0)
        advance()
        return if (size < 0) null else List(size) { room.get(it) }
    }

    private fun assertWhole(film: ByteArray) {
        val frames = framesOf(film)

        Log.i("dewidebug", "Dolby of a DVD: ${frames.count { it in meant }} whole of ${frames.size}")
        assertEquals(FRAMES, frames.size)
        assertEquals("these are damaged", emptyList<Int>(), meant.indices.filter { frames[it] != meant[it] })
    }

    @Test(timeout = 60_000)
    fun everyFrameComesAsItWentIn() = assertWhole(film)

    @Test(timeout = 60_000)
    fun soDoesTheSoundOfARecorderThatPutsNothingBeforeIt() = assertWhole(MpgBytes.bare(film))

    @Test(timeout = 60_000)
    fun ofTwoTracksAndSubtitlesTheFirstTrackComesWhole() = assertWhole(MpgBytes.withMore(film))

    @Test(timeout = 60_000)
    fun soItIsAfterAJump() {
        val frames = framesOf(film, fromUs = 3_000_000)

        assertTrue("${frames.size} frames", frames.size in FRAMES / 3..FRAMES * 2 / 3)
        assertEquals(meant.takeLast(frames.size), frames)
    }

    @Test(timeout = 60_000)
    fun thePhonePlaysItToTheEndAndNoFrameIsUnreadable() {
        val played = PlayedAsset.toTheEnd(FILM)

        assertEquals("$played", null, played.error)
        assertTrue("$played", played.ended && played.sound.decoder.orEmpty().startsWith("ffmpeg"))
        assertEquals("$played", FRAMES to 0, played.sound.buffers to played.sound.unreadable)
    }

    @Test(timeout = 60_000)
    fun aKnownDifferenceMedia3LeavesTheBytesOfTheDvdInTheSound() {
        val whole = framesOf(film, DefaultExtractorsFactory()).count { it in meant }

        assertTrue(
            "Media3 now gives $whole of $FRAMES whole: see DvdDolby in docs/how-to/media3-bump.md",
            whole < FRAMES,
        )
    }

    private companion object {
        const val FILM = "odd-dvd-dolby.mpg"
        const val FRAMES = 188
        const val ROOM = 10_000
    }
}
