package com.dewijones92.totum.ui.common

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.video.PictureLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ADownloadBeyondThisDeviceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val downloads = FakeDownloadManager()
    private val chooser = DownloadChooser(
        InMemoryAppPreferences(),
        downloads,
        CoroutineScope(Dispatchers.Main),
        limitOf = { PictureLimit("HEVC 10-bit", 3840, 2160, 1080) },
    )
    private val film = MediaItem(
        id = MediaItemId("jellyfin:0123456789abcdef"),
        sourceId = SourceId("jellyfin:films"),
        title = "A test film",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://home.test/jellyfin/stream/0123456789abcdef.mkv"),
    )

    @Test
    fun theWarningIsShownAndTheFilmCanStillBeDownloaded() {
        composeTestRule.setContent { TotumTheme { DownloadChoiceAsk(chooser) } }
        composeTestRule.waitForIdle()
        chooser.request(film)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(
            "⚠️ This may not play here: HEVC 10-bit at 3840×2160 is beyond this device, which reaches 1080p",
        ).assertExists()
        TestShots.take("download-beyond-this-device")
        composeTestRule.onNodeWithText("⬇️ Download it anyway").performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(film.id to false), downloads.requested)
    }

    @Test
    fun aDoubleTapAsksOnce() {
        composeTestRule.setContent { TotumTheme { DownloadChoiceAsk(chooser) } }
        composeTestRule.waitForIdle()
        chooser.request(film)
        chooser.request(film)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("⬇️ Download it anyway").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("⬇️ Download it anyway").assertDoesNotExist()
        assertEquals(listOf(film.id to false), downloads.requested)
    }
}
