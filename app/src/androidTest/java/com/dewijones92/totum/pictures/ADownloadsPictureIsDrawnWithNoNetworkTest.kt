package com.dewijones92.totum.pictures

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.DeviceRadios.goOffline
import com.dewijones92.totum.support.DeviceRadios.goOnline
import com.dewijones92.totum.support.DeviceRadios.goUnmetered
import com.dewijones92.totum.support.DeviceRadios.hasNetwork
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.RangedMediaServer
import com.dewijones92.totum.support.SilentWav
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.queue.QueueScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ADownloadsPictureIsDrawnWithNoNetworkTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val pictures = PictureServer()
    private val sound = RangedMediaServer(SilentWav.bytes(seconds = 2))

    @After
    fun tearDown() {
        goOnline()
        pictures.close()
        sound.close()
    }

    private val item = PlayableItem(
        item = MediaItem(
            id = MediaItemId("made-up-episode-with-a-picture"),
            sourceId = SourceId("test"),
            title = "A made-up episode",
            publishedAt = null,
            duration = null,
            thumbnailUrl = HttpUrl.of(pictures.url),
            mediaUrl = HttpUrl.of(sound.url()),
        ),
        handle = PlayHandle.Podcast(),
    )

    @Test
    fun aDownloadedItemsPictureIsDrawnInTheQueueWithTheNetworkOffAndTheImageCacheEmpty() {
        assertTrue("no unmetered network to save the picture on", goUnmetered())
        val saved = runBlocking {
            container.downloadManager.download(item, audioOnly = true)
            withTimeoutOrNull(SAVED_WITHIN_MS) {
                while (container.pictures?.saved?.find(pictures.url) == null) delay(POLL_MS)
                container.pictures?.saved?.find(pictures.url)
            }
        }
        assertNotNull("the picture was not saved with the download: ${container.pictures?.diagnostics()}", saved)

        goOffline()
        assertEquals("the radios did not go off", false, hasNetwork())
        pictures.close()
        val loader = SingletonImageLoader.get(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()

        val shown = FakeAppContainer()
        shown.playbackQueue.enqueue(item)
        compose.setContent { TotumTheme { QueueScreen(shown) } }
        compose.waitUntil(DRAWN_WITHIN_MS) { pictureIsOnScreen() }

        compose.onNodeWithText("A made-up episode").assertExists()
        TestShots.take("downloaded-picture-with-no-network")
        assertTrue(pictureIsOnScreen())
    }

    private fun pictureIsOnScreen(): Boolean =
        compose.onRoot().captureToImage().toPixelMap().pixelsOfTheTestPicture() > ENOUGH_PIXELS

    private companion object {
        const val SAVED_WITHIN_MS = 60_000L
        const val DRAWN_WITHIN_MS = 20_000L
        const val POLL_MS = 200L
        const val ENOUGH_PIXELS = 500
    }
}
