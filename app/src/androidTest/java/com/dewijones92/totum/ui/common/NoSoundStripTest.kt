package com.dewijones92.totum.ui.common

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Rule
import org.junit.Test

class NoSoundStripTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun playing(undecodableSound: String?) = PlaybackState(
        itemId = MediaItemId("film"),
        title = "Hoof",
        artist = null,
        artworkUrl = null,
        isPlaying = false,
        positionMs = 60_000,
        durationMs = 600_000,
        speed = 1f,
        hasVideo = true,
        undecodableSound = undecodableSound,
    )

    private fun miniPlayer(undecodableSound: String?) = composeTestRule.setContent {
        TotumTheme { MiniPlayerBar(playing(undecodableSound), onTogglePlayPause = {}, onExpand = {}) }
    }

    @Test
    fun aSilentFilmSaysWhyForAsLongAsItPlays() {
        miniPlayer("AC-4")

        composeTestRule.onNodeWithText("🔇 No sound: no decoder for AC-4 on this phone", useUnmergedTree = true)
            .assertIsDisplayed()
        TestShots.take("no-sound-strip")
    }

    @Test
    fun aFilmWithSoundHasNoStrip() {
        miniPlayer(null)

        composeTestRule.onNodeWithTag(NO_SOUND_STRIP_TAG, useUnmergedTree = true).assertDoesNotExist()
    }
}
