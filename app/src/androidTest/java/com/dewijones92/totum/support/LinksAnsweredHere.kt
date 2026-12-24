package com.dewijones92.totum.support

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.video.FileLookupStore
import com.dewijones92.totum.video.StoredLookup
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import java.io.Closeable
import java.io.File

/**
 * Has the real app look up and play YouTube [links] without asking YouTube.
 *
 * The app keeps its earlier lookups on disk and uses one before it extracts anything. This saves an
 * answer there for each link, pointing at a silent file served from this device, so everything from
 * the lookup to the player is the app's own code. A live extraction from CI is refused (429), takes
 * a minute or more and cannot be interrupted, so a test that starts one cannot clean up after itself.
 */
class LinksAnsweredHere(private val links: List<String>) : Closeable {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = (context.applicationContext as TotumApplication).container
    private val media = SilentWav.bytes(seconds = MEDIA_SECONDS)
    private val server = RangedMediaServer(media)

    init {
        // A queued link is otherwise fetched for offline, and that download asks YouTube.
        app.appPreferences.setAutoDownloadQueue(false)
        instrumentation.runOnMainSync {
            app.playbackController.setSkipSilence(false)
            forgetTheLinks()
        }
        // The directory is the one `DefaultAppContainer.resolveLookups` reads.
        val lookups = FileLookupStore(File(context.cacheDir, "lookups"))
        links.forEach { lookups.save(HttpUrl.of(it), answerFor(it.substringAfter("v="))) }
    }

    /** The player stops before the server closes: a stream that dies is looked up again, on YouTube. */
    override fun close() {
        instrumentation.runOnMainSync {
            app.playbackController.player?.stop()
            app.playbackController.player?.clearMediaItems()
            forgetTheLinks()
        }
        server.close()
    }

    private fun forgetTheLinks() = links.forEach { app.videoResolver.forget(HttpUrl.of(it)) }

    private fun answerFor(id: String) = StoredLookup(
        metadata = MediaMetadata(
            id = id,
            title = "A shared video, $id",
            uploader = "Nobody",
            durationSeconds = MEDIA_SECONDS.toLong(),
            thumbnailUrl = null,
            formats = listOf(
                MediaFormat(
                    formatId = "silence",
                    container = "wav",
                    width = null,
                    height = null,
                    hasVideo = false,
                    hasAudio = true,
                    fileSizeBytes = media.size.toLong(),
                    url = server.url("/$id.wav"),
                ),
            ),
        ),
        sourceId = SourceId("shared"),
        segments = emptyList(),
        savedAtMs = System.currentTimeMillis(),
    )

    private companion object {
        const val MEDIA_SECONDS = 60
    }
}
