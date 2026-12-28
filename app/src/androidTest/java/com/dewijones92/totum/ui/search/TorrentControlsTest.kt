package com.dewijones92.totum.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.common.LocalFolds
import com.dewijones92.totum.ui.common.OnASmallScreenWithLargeLetters
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TorrentControlsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun hit(title: String, seeders: Int, resolution: String, trusted: Boolean) = SearchHit.Torrent(
        title = title,
        subtitle = null,
        artworkUrl = null,
        link = TorrentLink.ViaIndexer("/1/download"),
        seeders = seeders,
        sizeBytes = 1,
        indexer = "x",
        resolution = resolution,
        trusted = trusted,
    )

    @Test
    fun theBestCopyPlaysAndTheFilterNarrowsItsChoice() {
        val played = mutableListOf<String>()
        val shelf = TorrentShelf()
        val hits = listOf(
            hit("Public Domain Film 1968 1080p", 60, "1080p", trusted = true),
            hit("Public Domain Film 1968 720p", 300, "720p", trusted = false),
        )
        composeTestRule.setContent { TotumTheme { TorrentControls(hits, shelf) { played += it.title } } }

        composeTestRule.onNodeWithText("▶️ Play the best copy: 1080p · 💚 trusted · seeders: 60").performClick()
        composeTestRule.onNodeWithTag("$TORRENT_FILTER_TAG-720p").performClick()
        composeTestRule.onNodeWithTag(TORRENT_BEST_TAG).performClick()

        assertEquals(listOf("Public Domain Film 1968 1080p", "Public Domain Film 1968 720p"), played)
        assertEquals("720p", shelf.resolution)
    }

    @Test
    fun atTheLargestLettersTheFiltersFoldToOneLineThatSaysWhichIsOn() {
        val shelf = TorrentShelf()
        val folds = Folds()
        val hits = listOf(
            hit("Public Domain Film 1968 1080p", 60, "1080p", trusted = true),
            hit("Public Domain Film 1968 720p", 300, "720p", trusted = false),
        )
        composeTestRule.setContent {
            OnASmallScreenWithLargeLetters {
                TotumTheme {
                    CompositionLocalProvider(LocalFolds provides folds) { TorrentControls(hits, shelf) {} }
                }
            }
        }
        composeTestRule.onNodeWithTag(TORRENT_BEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TORRENT_TRUSTED_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("🎚️ Filters: All (2)").performClick()
        composeTestRule.onNodeWithTag("$TORRENT_FILTER_TAG-1080p").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag(TORRENT_TRUSTED_TAG).assertIsDisplayed().performClick()
        TestShots.take("torrent-filters-open-largest-letters")

        composeTestRule.onNodeWithText(
            "🎚️ Filters: 1080p (1) · 💚 Trusted only (1)"
        ).assertIsDisplayed().performClick()

        composeTestRule.onNodeWithTag(TORRENT_TRUSTED_TAG).assertDoesNotExist()
        assertEquals("the filter stays on while folded", "1080p", shelf.resolution)
    }

    @Test
    fun aFilterThatHidesEveryTorrentKeepsItsChipsAndSaysSo() {
        val hits = listOf(
            hit("Public Domain Film 1968 1080p", 60, "1080p", trusted = false),
            hit("Public Domain Film 1968 720p", 300, "720p", trusted = false),
        )
        val results = SearchViewModel.Results.Loaded(
            podcasts = SearchSection.Found(emptyList()),
            videos = SearchSection.Found(Page.last(emptyList())),
            torrents = SearchSection.Found(hits),
        )
        val shelf = TorrentShelf()
        composeTestRule.setContent {
            TotumTheme {
                Surface(Modifier.fillMaxSize()) {
                    LazyColumn { torrentSection(results, onPlayTorrent = {}, shelf = shelf) }
                }
            }
        }

        composeTestRule.onNodeWithTag(TORRENT_TRUSTED_TAG).performClick()

        composeTestRule.onNodeWithText("Public Domain Film 1968 1080p", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.filter_hides_everything)).assertIsDisplayed()
        TestShots.take("torrents-filter-hides-everything", withoutToasts = true)

        composeTestRule.onNodeWithTag(TORRENT_TRUSTED_TAG).performClick()
        composeTestRule.onNodeWithText("Public Domain Film 1968 1080p", substring = true).assertIsDisplayed()
    }

    @Test
    fun aPickWithNoResolutionSaysOnlyWhatItKnows() {
        val hits = listOf(hit("Librivox M4B - Beyond Good and Evil", 8, "", trusted = false).copy(resolution = null))
        composeTestRule.setContent { TotumTheme { TorrentControls(hits, TorrentShelf()) {} } }

        composeTestRule.onNodeWithText("▶️ Play the best copy: seeders: 8").assertExists()
    }

    @Test
    fun aTorrentWithAPosterShowsItAndOneWithoutKeepsItsIcon() {
        val poster = hit("Public Domain Film 1968 1080p", 60, "1080p", trusted = true)
            .copy(artworkUrl = HttpUrl.of("https://images.metahub.space/poster/medium/tt0063350/img"))
        val bare = hit("Public Domain Film 1968 720p", 3, "720p", trusted = false)
        composeTestRule.setContent {
            TotumTheme {
                Column {
                    TorrentHitRow(poster, onPlay = {})
                    TorrentHitRow(bare, onPlay = {})
                }
            }
        }

        composeTestRule.onAllNodesWithTag(TORRENT_POSTER_TAG, useUnmergedTree = true).assertCountEquals(1)
    }
}
