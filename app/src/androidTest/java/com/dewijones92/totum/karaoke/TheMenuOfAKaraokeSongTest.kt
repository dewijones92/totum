package com.dewijones92.totum.karaoke

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.spoiler.ShieldedChannel
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.ItemActionSheet
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.ProvidePlayStates
import org.junit.Rule
import org.junit.Test

/** What needs a song of YouTube is offered only for one. All titles are made up. */
class TheMenuOfAKaraokeSongTest {

    @get:Rule
    val compose = createComposeRule()

    private val fromYouTube = MediaItem(
        id = MediaItemId("madeUpSong1"),
        sourceId = SourceId("music"),
        title = "Made Up Song",
        publishedAt = null,
        duration = null,
        author = "Nobody",
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=madeUpSong1"),
        contentKind = MediaContentKind.MUSIC,
    )
    private val karaoke = fromYouTube.copy(
        id = MediaItemId("karaoke:tin-boat"),
        sourceId = KaraokeIds.SOURCE,
        title = "Tin boat",
        mediaUrl = null,
    )
    private val onThePhone =
        fromYouTube.copy(id = MediaItemId("phone:audio:7.abc"), title = "Song of one note", mediaUrl = null)

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun menuOfTheRow(item: MediaItem) {
        val container = FakeAppContainer()
        compose.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        compose.onNodeWithContentDescription(text(R.string.queue_menu)).performClick()
    }

    private fun sheetOf(item: MediaItem, container: FakeAppContainer = FakeAppContainer()) {
        compose.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) { ItemActionSheet(item, onDismiss = {}) }
            }
        }
    }

    private fun assertNothingOfYouTube() {
        compose.onNodeWithText(text(R.string.queue_play_next)).assertExists()
        compose.onNodeWithText(text(R.string.music_start_radio)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.music_start_discover)).assertDoesNotExist()
    }

    @Test
    fun theMenuOfAKaraokeRowOffersNoRadioAndNoDiscover() {
        menuOfTheRow(karaoke)
        assertNothingOfYouTube()
        TestShots.take("karaoke-menu")
    }

    @Test
    fun theSheetOfAKaraokeSongOffersNeitherEither() {
        sheetOf(karaoke)
        assertNothingOfYouTube()
    }

    @Test
    fun resultsAreHiddenForAChannelAndNeverForAKaraokeSongOfThatName() {
        val container = FakeAppContainer()
        container.aiFeatures.spoilerShield.setChannel(ShieldedChannel(id = null, name = "Nobody"), on = true)

        sheetOf(karaoke, container)

        compose.onNodeWithText(text(R.string.queue_play_next)).assertExists()
        compose.onNodeWithText(text(R.string.spoiler_reveal)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.spoiler_channel_off)).assertDoesNotExist()
    }

    @Test
    fun aSongOnThePhoneHasNeither() {
        menuOfTheRow(onThePhone)
        assertNothingOfYouTube()
    }

    @Test
    fun aSongOfYouTubeKeepsBoth() {
        sheetOf(fromYouTube)
        compose.onNodeWithText(text(R.string.music_start_radio)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(text(R.string.music_start_discover)).performScrollTo().assertIsDisplayed()
    }
}
