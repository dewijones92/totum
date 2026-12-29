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
import com.dewijones92.totum.extractors.totumExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Media3 1.11.1 gives the last picture again at each look at the end. The films: tools/ci/make-odd-films.sh. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class AnMpeg2FilmEndsOnceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** The time of every picture it gives, and no more than [MOST] of a film without an end. */
    private fun picturesOf(film: String, readers: ExtractorsFactory): List<Long> {
        val file = File(context.cacheDir, film)
        instrumentation.context.assets.open(film).use { from -> file.outputStream().use(from::copyTo) }
        val extractor = MediaExtractorCompat(readers, DefaultDataSource.Factory(context))
        return try {
            extractor.setDataSource(Uri.fromFile(file), 0)
            val tracks = 0 until extractor.trackCount
            extractor.selectTrack(tracks.first { MediaFormat.KEY_WIDTH in extractor.getTrackFormat(it).keys })
            val first = extractor.picturesLeft()
            extractor.seekTo(0, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            val again = extractor.picturesLeft()
            Log.i("dewidebug", "$film: ${first.size} pictures, and ${again.size} after a jump back")
            assertEquals("after a jump back", first, again)
            first
        } finally {
            extractor.release()
            file.delete()
        }
    }

    private fun MediaExtractorCompat.picturesLeft(): List<Long> =
        generateSequence { sampleTime.takeIf { it >= 0 }?.also { advance() } }.take(MOST).toList()

    @Test(timeout = 60_000)
    fun aFilmFromADvdEndsOnce() = assertEquals(PICTURES, picturesOf(DVD, totumExtractors()).size)

    @Test(timeout = 60_000)
    fun aRecordingFromTvEndsOnce() = assertEquals(PICTURES, picturesOf(RECORDING, totumExtractors()).size)

    @Test(timeout = 60_000)
    fun aKnownDifferenceMedia3GivesTheLastPictureAgainAndAgain() = listOf(DVD, RECORDING).forEach { film ->
        val pictures = picturesOf(film, DefaultExtractorsFactory())

        assertTrue(
            "Media3 now ends $film by itself. When it does for both, StaysAtItsEnd can go: docs/how-to/media3-bump.md",
            pictures.size == MOST && pictures.drop(PICTURES).all { it == pictures[PICTURES - 1] },
        )
    }

    private companion object {
        const val DVD = "odd-mpeg2.mpg"
        const val RECORDING = "odd-mpeg2.ts"
        const val PICTURES = 150
        const val MOST = 200
    }
}
