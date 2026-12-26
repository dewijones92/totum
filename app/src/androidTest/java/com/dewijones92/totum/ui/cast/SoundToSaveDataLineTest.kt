package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Step
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.WholeDrawing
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
    private val drawing = WholeDrawing()

    private val song = MediaItem(
        id = MediaItemId("song"),
        sourceId = SourceId("s"),
        title = "A song",
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )

    private fun shown(savesDataOn: MediaItem?, state: PlaybackState = ON_A_TV, letters: Float = 1f) =
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(SHARP, letters),
                LocalItemActions provides Watching(watched),
                LocalSoundToSaveData provides savesDataOn,
            ) {
                TotumTheme(darkTheme = false) {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            drawing.Of(Modifier.requiredWidth(320.dp)) { CastStrip(state) }
                        }
                    }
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
    fun theCardSaysItInItsSentenceSoTheLineIsNotThereTwiceAndTheButtonIs() {
        shown(savesDataOn = song, state = SAVING_DATA)

        composeTestRule.onNodeWithTag(SENDING_SENTENCE_TAG)
            .assertTextContains("📶 Sound only, to save mobile data, on Living Room")
        composeTestRule.onNodeWithText("📶 Sound only, to save mobile data").assertDoesNotExist()
        composeTestRule.onNodeWithTag(SHOW_THE_PICTURE_TAG).performClick()

        assertEquals(listOf("song"), watched)
        drawing.keep("the-card-saves-mobile-data")
    }

    @Test
    fun whilePausedTheSentenceSaysPausedAndTheReasonStandsBelow() {
        shown(savesDataOn = song, state = SAVING_DATA.copy(isPlaying = false), letters = 2f)

        composeTestRule.onNodeWithTag(SENDING_SENTENCE_TAG).assertTextContains("⏸️ Paused on Living Room")
        composeTestRule.onNodeWithText("📶 Sound only, to save mobile data").assertExists()
        composeTestRule.onNodeWithTag(SHOW_THE_PICTURE_TAG).assertExists()
        drawing.keep("the-card-saves-mobile-data-largest-letters")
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
        const val SHARP = 2f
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
        val SAVING_DATA = ON_A_TV.copy(
            isPlaying = true,
            sending = Sending(
                itemId = "song",
                to = Receiver("Living Room", SendWay.DLNA),
                steps = (StepKind.OF_THE_DEVICE + StepKind.OF_AN_ITEM).map { Step(it, StepState.Done()) },
                picture = Part.LeftOut(Why(Reason.ON_MOBILE_DATA)),
                sound = Part.Sent(Shape("AAC"), Made.AsItIs),
            ),
        )
    }
}
