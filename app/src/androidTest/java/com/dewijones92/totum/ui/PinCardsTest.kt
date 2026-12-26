package com.dewijones92.totum.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinAction
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalDownloadStates
import com.dewijones92.totum.ui.common.LocalPlayStates
import com.dewijones92.totum.ui.common.PIN_MENU_TAG
import com.dewijones92.totum.ui.common.PIN_REARRANGE_BUTTON_TAG
import com.dewijones92.totum.ui.common.PIN_REARRANGE_LIST_TAG
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.SHEET_REARRANGE_TAG
import com.dewijones92.totum.ui.common.pinCardTag
import com.dewijones92.totum.ui.common.pinnedSection
import com.dewijones92.totum.ui.common.recentlySection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PinCardsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = FakeAppContainer(
        podcastRepository = FakePodcastRepository(initialEpisodes = (1..3).map { episode("show-ep-$it") }),
    )

    private val halfway = episode("halfway", "A long talk about gardens")
    private val finished = episode("finished", "Short")
    private val fresh = episode("fresh", "A title that goes on to a second line, and then to a third")

    private val plays = mutableStateOf<Map<MediaItemId, PlayState>>(
        mapOf(halfway.id to PlayState.InProgress(600_000, 1_200_000), finished.id to PlayState.Played),
    )
    private val downloads = mutableStateOf<Map<MediaItemId, DownloadState>>(
        mapOf(
            halfway.id to DownloadState.Downloaded("/halfway.mp3", audioOnly = true),
            fresh.id to DownloadState.Downloading(45, 100),
        ),
    )

    private fun episode(id: String, title: String = id) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(FEED),
        title = title,
        publishedAt = null,
        duration = null,
        author = MAKER,
        mediaUrl = HttpUrl.of("https://show.test/$id.mp3"),
    )

    private fun pinOf(item: MediaItem) = Pin.of(item.asPlayable())

    private fun shown(fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    CompositionLocalProvider(
                        LocalPlayStates provides plays,
                        LocalDownloadStates provides downloads,
                    ) { Surface { content() } }
                }
            }
        }
    }

    private fun card(item: MediaItem) = compose.onNodeWithTag(pinCardTag(pinOf(item).key))

    private fun titleTop(item: MediaItem) = compose.onNode(
        hasText(item.title) and hasAnyAncestor(hasTestTag(pinCardTag(pinOf(item).key))),
        useUnmergedTree = true,
    ).fetchSemanticsNode().boundsInRoot.top

    private fun says(resource: Int) = hasContentDescription(context.getString(resource), substring = true)

    @Test
    fun aPinnedItemSaysWhatItsRowSays() {
        listOf(fresh, finished, halfway).forEach { container.pinStore.pin(pinOf(it)) }
        shown { LazyColumn { pinnedSection() } }

        card(halfway).assert(hasText("🎙️ $MAKER"))
        card(halfway).assert(hasText("📱 On this phone · Sound"))
        card(halfway).assert(!says(R.string.status_offline_audio))
        card(finished).assert(says(R.string.status_played))
        card(fresh).assert(hasText("45%", substring = true))
        TestShots.take("pin-cards-items")
    }

    @Test
    fun theTitlesLineUpWhetherOrNotThereIsProgressToShow() {
        listOf(fresh, finished, halfway).forEach { container.pinStore.pin(pinOf(it)) }
        shown { LazyColumn { pinnedSection() } }

        assertEquals(titleTop(halfway), titleTop(finished), 1f)
        assertEquals(titleTop(halfway), titleTop(fresh), 1f)
    }

    @Test
    fun inLargeLettersTheCardsAreWiderAndStillLineUp() {
        listOf(finished, halfway).forEach { container.pinStore.pin(pinOf(it)) }
        shown(fontScale = LARGE) { LazyColumn { pinnedSection() } }

        val width = card(halfway).fetchSemanticsNode().size.width / compose.density.density
        assertTrue("a card should widen for large letters, it is $width dp", width > NORMAL_WIDTH_DP)
        assertEquals(titleTop(halfway), titleTop(finished), 1f)
        TestShots.take("pin-cards-large-letters")
    }

    @Test
    fun aPinnedShowSaysHowMuchIsHereAndUnplayedAndAPlaylistSaysItCannotTell() {
        val playlist = Pin.Playlist("PLx", "Songs for a walk", null, music = true)
        val show = Pin.Show(FEED, FEED, MAKER, null)
        container.pinStore.pin(playlist)
        container.pinStore.pin(show)
        shown { LazyColumn { pinnedSection() } }

        compose.waitForNode(hasText("📱 0 of 3 on this phone"), WAIT_MS)
        compose.onNodeWithTag(pinCardTag(show.key)).assert(hasText("🆕 3 unplayed"))
        compose.onNodeWithTag(pinCardTag(playlist.key)).assert(hasText(context.getString(R.string.kept_cannot_tell)))
        TestShots.take("pin-cards-show-and-playlist")
    }

    @Test
    fun aRecentTileIsTheSameCard() {
        container.recentActions.record(pinOf(halfway), from = "test")
        shown { LazyColumn { recentlySection() } }

        card(halfway).assert(hasText("📱 On this phone · Sound"))
        card(halfway).assert(hasText("🎙️ $MAKER"))
    }

    @Test
    fun rearrangeOpensFromTheHeaderOnlyWhenThereAreTwoPins() {
        container.pinStore.pin(pinOf(halfway))
        shown { LazyColumn { pinnedSection() } }
        compose.onAllNodesWithTag(PIN_REARRANGE_BUTTON_TAG).assertCountEquals(0)

        compose.runOnIdle { container.pinStore.pin(pinOf(finished)) }
        compose.waitForNode(hasTestTag(PIN_REARRANGE_BUTTON_TAG), WAIT_MS)
        compose.onNodeWithTag(PIN_REARRANGE_BUTTON_TAG).performClick()

        compose.waitForNode(hasTestTag(PIN_REARRANGE_LIST_TAG), WAIT_MS)
        TestShots.take("pin-rearrange-sheet")
    }

    @Test
    fun rearrangeIsInAnItemsMenuWhenItIsPinned() {
        listOf(finished, halfway).forEach { container.pinStore.pin(pinOf(it)) }
        shown { LazyColumn { pinnedSection() } }

        card(halfway).performTouchInput { longClick() }
        compose.waitForNode(hasTestTag(SHEET_REARRANGE_TAG), WAIT_MS)
        compose.onNodeWithTag(SHEET_REARRANGE_TAG).performScrollTo().performClick()

        compose.waitForNode(hasTestTag(PIN_REARRANGE_LIST_TAG), WAIT_MS)
    }

    @Test
    fun rearrangeIsNotInTheMenuOfARecentItemThatIsNotPinned() {
        listOf(finished, fresh).forEach { container.pinStore.pin(pinOf(it)) }
        container.recentActions.record(pinOf(halfway), from = "test")
        shown { LazyColumn { recentlySection() } }

        card(halfway).performTouchInput { longClick() }
        compose.waitForNode(hasText(context.getString(R.string.pin_pin)), WAIT_MS)

        compose.onAllNodesWithTag(SHEET_REARRANGE_TAG).assertCountEquals(0)
    }

    @Test
    fun rearrangeIsInTheMenuOfAPinnedAlbum() {
        val album = Pin.Album("MPREb_x", "Guitar Recital", null)
        container.pinStore.pin(pinOf(halfway))
        container.pinStore.pin(album)
        shown { LazyColumn { pinnedSection() } }

        compose.onNodeWithTag(pinCardTag(album.key)).performTouchInput { longClick() }
        compose.onNodeWithTag(PIN_MENU_TAG + PinAction.REARRANGE.name).performScrollTo().performClick()

        compose.waitForNode(hasTestTag(PIN_REARRANGE_LIST_TAG), WAIT_MS)
        compose.onNodeWithText(context.getString(R.string.pin_rearrange_hint)).assertExists()
    }

    private companion object {
        const val FEED = "https://show.test/feed.xml"
        const val MAKER = "The Garden Hour"
        const val WAIT_MS = 10_000L
        const val LARGE = 2f
        const val NORMAL_WIDTH_DP = 120f
    }
}
