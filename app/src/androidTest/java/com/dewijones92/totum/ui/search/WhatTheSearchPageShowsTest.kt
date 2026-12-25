package com.dewijones92.totum.ui.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.rememberMediaItemActions
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import com.dewijones92.totum.ui.search.SearchViewModel.UiState
import org.junit.Rule
import org.junit.Test

/** The whole search page over results given to it: nothing is searched for. */
class WhatTheSearchPageShowsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val nothingFound = Results.Loaded(
        podcasts = SearchSection.Found(emptyList()),
        videos = SearchSection.Found(Page.last(emptyList())),
        songs = SearchSection.Found(Page.last(emptyList())),
        torrents = SearchSection.Absent,
    )

    private var results by mutableStateOf(nothingFound)

    private fun show(first: Results.Loaded) {
        results = first
        composeTestRule.setContent {
            TotumTheme {
                Surface(Modifier.fillMaxSize()) {
                    SearchContent(
                        state = UiState(results = results),
                        onSearch = {},
                        onQueryChange = {},
                        onSubscribe = {},
                        onPlayVideo = {},
                        onPlaySong = {},
                        onPlayTorrent = {},
                        onRemoveHistory = {},
                        onClearHistory = {},
                        actions = rememberMediaItemActions(FakeAppContainer()),
                        onGoToChannel = {},
                        more = SearchMore(),
                    )
                }
            }
        }
    }

    private fun torrent(title: String, resolution: String) = SearchHit.Torrent(
        title = title,
        subtitle = null,
        artworkUrl = null,
        link = TorrentLink.ViaIndexer("/1/$title"),
        seeders = 5,
        sizeBytes = 1,
        indexer = "x",
        resolution = resolution,
    )

    private fun noVideosFor(query: String) = context.getString(
        R.string.search_tab_empty,
        context.getString(R.string.search_tab_videos).lowercase(),
        query,
    )

    @Test
    fun resultsThatArriveWhileTypingNameTheWordsThatFoundThem() {
        show(nothingFound.copy(query = "ceuta"))
        composeTestRule.onNodeWithText(noVideosFor("ceuta")).assertIsDisplayed()

        composeTestRule.runOnIdle { results = nothingFound.copy(query = "ceuta melilla") }
        composeTestRule.onNodeWithText(noVideosFor("ceuta melilla")).assertIsDisplayed()
    }

    @Test
    fun aTorrentFilterEndsWithTheSearchItWasSetOn() {
        val film = listOf(torrent("Public Domain Film 1080p", "1080p"), torrent("Public Domain Film 720p", "720p"))
        show(nothingFound.copy(query = "film", torrents = SearchSection.Found(film)))
        composeTestRule.onNodeWithTag("$TORRENT_FILTER_TAG-720p").performClick()
        composeTestRule.onNodeWithText("Public Domain Film 1080p", substring = true).assertDoesNotExist()

        val other = listOf(torrent("Another Old Film 1080p", "1080p"), torrent("Another Old Film 720p", "720p"))
        composeTestRule.runOnIdle {
            results = nothingFound.copy(query = "another film", torrents = SearchSection.Found(other))
        }

        composeTestRule.onNodeWithText("Another Old Film 1080p", substring = true).assertExists()
    }
}
