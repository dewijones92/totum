package com.dewijones92.totum.pictures

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.MediaThumbnail
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AFailedPictureIsTriedAgainTest {

    @get:Rule
    val compose = createComposeRule()

    private val pictures = PictureServer(answering = false)
    private val networkBack = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @After
    fun tearDown() {
        PictureRetries.use(null)
        pictures.close()
    }

    @Test
    fun aPictureThatFailedOnScreenIsDrawnOnceTheNetworkIsBackWithoutScrolling() {
        PictureRetries.use(networkBack)
        compose.setContent {
            TotumTheme { MediaThumbnail(HttpUrl.of(pictures.url), null, Modifier.size(160.dp, 90.dp)) }
        }
        compose.waitUntil(WITHIN_MS) { pictures.asked.get() >= 1 && networkBack.subscriptionCount.value > 0 }
        assertEquals(0, drawnPixels())

        pictures.answering = true
        networkBack.tryEmit(Unit)

        compose.waitUntil(WITHIN_MS) { drawnPixels() > ENOUGH_PIXELS }
        assertEquals("one more ask and no more", 2, pictures.asked.get())
    }

    private fun drawnPixels(): Int = compose.onRoot().captureToImage().toPixelMap().pixelsOfTheTestPicture()

    private companion object {
        const val WITHIN_MS = 15_000L
        const val ENOUGH_PIXELS = 500
    }
}
