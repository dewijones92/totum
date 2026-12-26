package com.dewijones92.totum.support

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.video.FileLookupStore
import com.dewijones92.totum.video.StoredLookup
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import java.io.Closeable
import java.io.File

class VideoInTwoHeights(id: String) : Closeable {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = (instrumentation.targetContext.applicationContext as TotumApplication).container
    private val lookups = File(instrumentation.targetContext.cacheDir, "lookups")

    private val high = media("two-heights-720.mp4").let {
        RangedMediaServer(it, contentType = "video/mp4", slowFrom = it.size / PART_THAT_COMES_FREELY)
    }
    private val low = RangedMediaServer(media("two-heights-360.mp4"), contentType = "video/mp4")
    private val sound = RangedMediaServer(media("two-heights-sound.m4a"), contentType = "audio/mp4")
    private val artwork = RangedMediaServer(aGreenPicture(), contentType = "image/png")
    private val watchUrl = HttpUrl.of(high.url("/watch/$id", statesLength = false))

    val item = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SOURCE,
            title = TITLE,
            publishedAt = null,
            duration = null,
            mediaUrl = watchUrl,
            author = MAKER,
            thumbnailUrl = HttpUrl.of(artwork.url("/picture.png", statesLength = false)),
        ),
        handle = PlayHandle.Video(watchUrl),
    )

    init {
        FileLookupStore(lookups).save(watchUrl, lookup(id))
        check(lookups.setWritable(false)) { "the lookup could not be kept through the first rescue" }
    }

    override fun close() {
        lookups.setWritable(true)
        instrumentation.runOnMainSync {
            app.playbackController.player?.stop()
            app.playbackController.player?.clearMediaItems()
            app.videoResolver.forget(watchUrl)
        }
        listOf(high, low, sound, artwork).forEach(RangedMediaServer::close)
    }

    private fun media(name: String) = instrumentation.context.assets.open(name).use { it.readBytes() }

    private fun lookup(id: String) = StoredLookup(
        metadata = MediaMetadata(
            id = id,
            title = TITLE,
            uploader = MAKER,
            durationSeconds = SECONDS,
            thumbnailUrl = artwork.url("/picture.png", statesLength = false),
            formats = listOf(
                picture(HIGH, WIDTH_OF_HIGH, high.url("/high.mp4")),
                picture(LOW, WIDTH_OF_LOW, low.url("/low.mp4")),
                MediaFormat(
                    formatId = "sound",
                    container = "m4a",
                    width = null,
                    height = null,
                    hasVideo = false,
                    hasAudio = true,
                    fileSizeBytes = null,
                    url = sound.url("/sound.m4a"),
                    audioCodec = "mp4a.40.2",
                ),
            ),
        ),
        sourceId = SOURCE,
        segments = emptyList(),
        savedAtMs = System.currentTimeMillis(),
    )

    private fun picture(height: Int, width: Int, url: String) = MediaFormat(
        formatId = "picture-$height",
        container = "mp4",
        width = width,
        height = height,
        hasVideo = true,
        hasAudio = false,
        fileSizeBytes = null,
        url = url,
        videoCodec = "avc1.4d401f",
    )

    companion object {
        const val HIGH = 720
        const val LOW = 360
        private const val WIDTH_OF_HIGH = 1280
        private const val WIDTH_OF_LOW = 640
        private const val SECONDS = 40L
        private const val PART_THAT_COMES_FREELY = 4
        private const val TITLE = "A test card in two heights"
        private const val MAKER = "Nobody"
        private val SOURCE = SourceId("test")
    }
}
