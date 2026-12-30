package com.dewijones92.totum.playback

import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.extractors.MkvBytes
import com.dewijones92.totum.extractors.totumExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@UnstableApi
@RunWith(AndroidJUnit4::class)
class AnMkvWhoseTracksComeLastTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Seen(val mimes: List<String>, val bytesRead: Long)

    private fun seenBy(factory: ExtractorsFactory, layout: MkvBytes.Layout): Seen {
        val file = File(context.cacheDir, "tracks-last-${layout.bytes.size}.mkv").also { it.writeBytes(layout.bytes) }
        val bytes = AtomicLong()
        val listener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(
                source: DataSource,
                dataSpec: DataSpec,
                isNetwork: Boolean,
                bytesTransferred: Int,
            ) {
                bytes.addAndGet(bytesTransferred.toLong())
            }

            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }
        val pool = Executors.newSingleThreadExecutor()
        return try {
            pool.submit(
                Callable {
                    val extractor = MediaExtractorCompat(
                        factory,
                        DefaultDataSource.Factory(context).setTransferListener(listener),
                    )
                    try {
                        extractor.setDataSource(Uri.fromFile(file), 0)
                        val mimes = (0 until extractor.trackCount).map {
                            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
                        }
                        Seen(mimes, bytes.get())
                    } finally {
                        extractor.release()
                    }
                },
            ).get(TIMEOUT_S, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun theTotumChainFindsBothTracksWithoutReadingThroughTheClusters() {
        val layout = MkvBytes.layout(MkvBytes.Order.TRACKS_LAST_NAMED, clusters = CLUSTERS)

        val seen = seenBy(totumExtractors(), layout)

        android.util.Log.i("dewidebug", "totum chain: ${seen.mimes} after ${seen.bytesRead} bytes")
        assertEquals(setOf("video/x-vnd.on2.vp8", "audio/raw"), seen.mimes.toSet())
        assertTrue(
            "read ${seen.bytesRead} bytes of a ${layout.clusterRegionBytes} byte cluster region",
            seen.bytesRead < layout.clusterRegionBytes / 4,
        )
    }

    @Test
    fun theBareMedia3ChainFindsBothTracksToo() {
        val layout = MkvBytes.layout(MkvBytes.Order.TRACKS_LAST_NAMED, clusters = CLUSTERS)

        val seen = seenBy(DefaultExtractorsFactory(), layout)

        android.util.Log.i("dewidebug", "bare Media3: ${seen.mimes} after ${seen.bytesRead} bytes")
        assertEquals(setOf("video/x-vnd.on2.vp8", "audio/raw"), seen.mimes.toSet())
    }

    private companion object {
        const val CLUSTERS = 2_000
        const val TIMEOUT_S = 30L
    }
}
