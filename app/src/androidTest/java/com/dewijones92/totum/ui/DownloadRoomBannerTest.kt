package com.dewijones92.totum.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.dewijones92.totum.domain.BYTES_PER_GB
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.DOWNLOAD_ROOM_BANNER_TAG
import com.dewijones92.totum.ui.common.StatusBanner
import com.dewijones92.totum.ui.common.downloadRoomBannerContent
import org.junit.Rule
import org.junit.Test

class DownloadRoomBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun pausedAutomaticDownloadsSayHowMuchIsFreeAndHowMuchIsNeeded() {
        val gb = BYTES_PER_GB
        composeTestRule.setContent {
            TotumTheme {
                StatusBanner(
                    downloadRoomBannerContent(DownloadRoom((1.4 * gb).toLong())),
                    DOWNLOAD_ROOM_BANNER_TAG,
                    padStatusBar = false,
                )
            }
        }

        composeTestRule.onNodeWithText("⚠️ Automatic downloads paused: 1.4\u00A0GB free, needs 2\u00A0GB")
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText("They start again by themselves once there is room. A download you tap still runs.")
            .assertIsDisplayed()
    }

    @Test
    fun nothingIsShownWhenDownloadsAreNotPaused() {
        composeTestRule.setContent {
            TotumTheme { StatusBanner(downloadRoomBannerContent(null), DOWNLOAD_ROOM_BANNER_TAG, padStatusBar = false) }
        }

        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertDoesNotExist()
    }
}
