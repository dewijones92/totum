package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.NoOpPlaybackProgressStore
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.targets.PlaceBook
import com.dewijones92.totum.targets.PlacesFromDevices
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalOtherPlaces
import com.dewijones92.totum.ui.common.ProvidePlayStates
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OtherPlaceOnTheItemPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val state = PlaybackState(
        itemId = MediaItemId("a"),
        title = "Episode",
        artist = null,
        artworkUrl = null,
        isPlaying = false,
        positionMs = 720_000,
        durationMs = 3_600_000,
        speed = 1f,
        chapters = emptyList(),
    )
    private val asked = mutableListOf<SeekAsk>()

    private fun show(other: OtherPlace): PlacesFromDevices {
        val places = PlacesFromDevices(
            NoOpPlaybackProgressStore,
            { "a" },
            load = { PlaceBook(others = mapOf("a" to other)) },
        )
        compose.setContent {
            TotumTheme {
                ProvidePlayStates(FakeAppContainer(), onOpenSource = {}) {
                    CompositionLocalProvider(LocalOtherPlaces provides places) {
                        Column { ItemFactsCard(state, onSeekTo = { asked += it }) }
                    }
                }
            }
        }
        return places
    }

    @Test
    fun theOtherPlaceIsShownAndATapGoesThereAndKeepsThePlaceOneWasAt() {
        val places = show(OtherPlace(2_412_000, 3_600_000, device = "🔈 Soundbar"))

        compose.onNodeWithText("40:12 on 🔈 Soundbar. Tap to go there").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(listOf(2_412_000L), asked.map { it.toMs })
        assertEquals(720_000L, places.others.value["a"]?.positionMs)
        compose.onNodeWithText("12:00 on 📱 this phone. Tap to go there").assertIsDisplayed()
    }

    @Test
    fun oneHeardToTheEndSaysSoAndIsNoPlaceToGoTo() {
        show(OtherPlace(0, finished = true, device = "🔈 Soundbar"))

        compose.onNodeWithText("Heard to the end on 🔈 Soundbar").assertIsDisplayed().performClick()

        assertEquals(emptyList<SeekAsk>(), asked)
    }
}
