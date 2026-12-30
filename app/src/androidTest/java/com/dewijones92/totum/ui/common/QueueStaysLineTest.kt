package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.QueueStays
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.WholeDrawing
import com.dewijones92.totum.ui.cast.CAST_STRIP_TAG
import com.dewijones92.totum.ui.cast.CastStrip
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QueueStaysLineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val asked = mutableListOf<String>()
    private val after = MutableStateFlow<MediaItemId?>(MediaItemId("song"))
    private val stays = QueueStays(after, setAutoPlayNext = { asked += "auto-play $it" }, goOn = { asked += "go on" })
    private val drawing = WholeDrawing()

    private fun shown(state: PlaybackState, letters: Float = 1f) = composeTestRule.setContent {
        CompositionLocalProvider(
            LocalDensity provides Density(SHARP, letters),
            LocalQueueStays provides stays,
        ) {
            TotumTheme(darkTheme = false) {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        drawing.Of(Modifier.requiredWidth(320.dp)) {
                            Column {
                                CastStrip(state)
                                QueueStaysStrip(state)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun onThisDeviceTheLineStandsAloneAndItsButtonTurnsItOnFirst() {
        shown(OVER)

        composeTestRule.onNodeWithTag(QUEUE_STAYS_STRIP_TAG).assertExists()
        composeTestRule.onNode(hasText(WORDS)).assertExists()
        composeTestRule.onNodeWithTag(QUEUE_GOES_ON_TAG).performClick()

        assertEquals(listOf("auto-play true", "go on"), asked)
        drawing.keep("queue-stays")
    }

    @Test
    fun onATvItIsInTheCardOfTheTvAndNotThereTwice() {
        shown(OVER.copy(onCastDevice = true, castDeviceName = "Living Room"), letters = 2f)

        composeTestRule.onNode(hasText(WORDS) and hasAnyAncestor(hasTestTag(CAST_STRIP_TAG))).assertExists()
        composeTestRule.onNodeWithTag(QUEUE_STAYS_STRIP_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(QUEUE_GOES_ON_TAG).performClick()

        assertEquals(listOf("auto-play true", "go on"), asked)
        drawing.keep("queue-stays-on-a-tv-largest-letters")
    }

    @Test
    fun nothingIsSaidWhileItPlaysAgain() {
        shown(OVER.copy(hasEnded = false))
        composeTestRule.onNode(hasText(WORDS)).assertDoesNotExist()
    }

    @Test
    fun theLineGoesWhenAnotherItemIsTheOneThatStays() {
        shown(OVER)
        composeTestRule.runOnIdle { after.value = MediaItemId("another") }
        composeTestRule.onNode(hasText(WORDS)).assertDoesNotExist()
    }

    private companion object {
        const val SHARP = 2f
        const val WORDS = "⏹️ Auto-play next is off, so the queue stays here"
        val OVER = PlaybackState(
            itemId = MediaItemId("song"),
            title = "A song",
            artist = null,
            artworkUrl = null,
            isPlaying = false,
            positionMs = 60_000,
            durationMs = 60_000,
            speed = 1f,
            hasEnded = true,
        )
    }
}
