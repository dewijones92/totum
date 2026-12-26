package com.dewijones92.totum.ui.cast

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.ItemActions
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalSoundToSaveData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SoundToSaveDataLineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val watched = mutableListOf<String>()

    private val song = MediaItem(
        id = MediaItemId("song"),
        sourceId = SourceId("s"),
        title = "A song",
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )

    private fun shown(savesDataOn: MediaItem?) = composeTestRule.setContent {
        TotumTheme {
            CompositionLocalProvider(
                LocalItemActions provides Watching(watched),
                LocalSoundToSaveData provides savesDataOn,
            ) {
                CastStrip(ON_A_TV)
            }
        }
    }

    @Test
    fun soundOnlyForMobileDataIsSaidAndOneTapAsksForThePicture() {
        shown(savesDataOn = song)

        composeTestRule.onNodeWithText("📶 Sound only, to save mobile data").assertExists()
        composeTestRule.onNodeWithTag(SHOW_THE_PICTURE_TAG).performClick()

        assertEquals(listOf("song"), watched)
    }

    @Test
    fun nothingIsSaidOfAnItemThatIsNotTheOnePlaying() {
        shown(savesDataOn = song.copy(id = MediaItemId("the one before")))

        composeTestRule.onNodeWithTag(SHOW_THE_PICTURE_TAG).assertDoesNotExist()
    }

    private class Watching(private val watched: MutableList<String>) : ItemActions {
        override fun queue(items: List<MediaItem>, next: Boolean) = Unit
        override fun addToPlaylist(items: List<MediaItem>) = Unit
        override fun peek(item: MediaItem) = Unit
        override fun download(item: MediaItem, audioOnly: Boolean) = Unit
        override fun deleteDownload(id: MediaItemId) = Unit
        override fun setPlayed(id: MediaItemId, played: Boolean) = Unit
        override fun sourceLink(item: MediaItem): (() -> Unit)? = null
        override val audioMode: Boolean = false
        override fun switchMode(item: MediaItem) = Unit
        override fun watch(item: MediaItem) {
            watched += item.id.value
        }
    }

    private companion object {
        val ON_A_TV = PlaybackState(
            itemId = MediaItemId("song"),
            title = "A song",
            artist = null,
            artworkUrl = null,
            isPlaying = false,
            positionMs = 0,
            durationMs = null,
            speed = 1f,
            onCastDevice = true,
            castDeviceName = "Living Room",
        )
    }
}
