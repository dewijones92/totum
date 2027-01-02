package com.dewijones92.totum.ui.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.search.YourPlace
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.music.MusicAlbumRef
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.rememberMediaItemActions
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import com.dewijones92.totum.ui.search.SearchViewModel.UiState
import org.junit.Assert.assertEquals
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

    private var results by mutableStateOf<Results>(nothingFound)
    private val restoring = StateRestorationTester(composeTestRule)
    private val searchedAgain = mutableListOf<String>()

    private val askedForMore = mutableListOf<MusicShelf>()

    private fun show(first: Results) {
        results = first
        restoring.setContent {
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
                        more = SearchMore(music = { askedForMore += it }),
                        onBackWithResultsGone = { searchedAgain += it },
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

    @Test
    fun moreAlbumsThatDidNotArriveSaySoWhereTheyWereAskedForAndOfferAnotherTry() {
        val albums = (1..8).map { n ->
            SearchHit.Album(MusicAlbumRef("MPREb_$n", "Album $n", "Someone", null, MusicReleaseKind.ALBUM, null))
        }
        show(
            nothingFound.copy(
                query = "flamenco",
                albums = SearchSection.Found(Page(albums, PageToken("p2"))),
                moreFailed = MusicShelf.ALBUMS,
            ),
        )
        val failed = context.getString(R.string.next_page_failed)
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(failed))
        composeTestRule.onNodeWithText(failed).assertIsDisplayed()
        TestShots.take("search-more-albums-did-not-arrive", withoutToasts = true)

        composeTestRule.onNodeWithText(context.getString(R.string.list_retry)).performScrollTo().performClick()

        assertEquals(listOf(MusicShelf.ALBUMS), askedForMore)
    }

    /** Android ends the app behind another one: the box comes back with the page, and what was found does not. */
    private fun androidEndsTheApp() {
        composeTestRule.runOnIdle { results = Results.Idle }
        restoring.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
    }

    @Test
    fun wordsThatWereSearchedForAreSearchedForOnceMoreWhenTheirResultsAreGone() {
        show(Results.Idle)
        composeTestRule.onNode(hasSetTextAction()).performTextInput("ceuta")
        composeTestRule.runOnIdle { results = nothingFound.copy(query = "ceuta") }
        composeTestRule.waitForIdle()
        assertEquals("a page that is not back asks for nothing", emptyList<String>(), searchedAgain)

        androidEndsTheApp()

        composeTestRule.onNodeWithText("ceuta").assertIsDisplayed()
        assertEquals(listOf("ceuta"), searchedAgain)

        composeTestRule.runOnIdle { results = nothingFound.copy(query = "ceuta") }
        restoring.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        assertEquals("the results are there, so nothing is asked again", listOf("ceuta"), searchedAgain)
    }

    @Test
    fun wordsThatWereNeverSearchedForStayInTheBoxAndNothingIsSent() {
        show(Results.Idle)
        composeTestRule.onNode(hasSetTextAction()).performTextInput("ceuta")

        androidEndsTheApp()

        composeTestRule.onNodeWithText("ceuta").assertIsDisplayed()
        assertEquals(emptyList<String>(), searchedAgain)
    }

    @Test
    fun selectAllTakesTheRowsOfTheTabOnScreenOnly() {
        fun video(n: Int) = SearchHit.Video(
            title = "Video $n",
            subtitle = null,
            artworkUrl = null,
            watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=video$n"),
            durationSeconds = 60,
        )
        fun song(n: Int) = SearchHit.Song(
            MusicSong(
                videoId = "song$n",
                title = "Song $n",
                artist = "Someone",
                album = null,
                durationSeconds = 60,
                thumbnailUrl = null,
                watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=song$n"),
            ),
        )
        show(
            nothingFound.copy(
                query = "time",
                videos = SearchSection.Found(Page.last((1..2).map(::video))),
                songs = SearchSection.Found(Page.last((1..5).map(::song))),
            ),
        )
        composeTestRule.onNodeWithText("Video 1").performTouchInput { longClick() }

        composeTestRule.onNodeWithText(context.getString(R.string.select_all)).performClick()

        val two = context.resources.getQuantityString(R.plurals.selected_count, 2, 2)
        composeTestRule.onNodeWithText(two).assertIsDisplayed()
        TestShots.take("search-select-all-is-this-tab")
    }

    @Test
    fun yoursTabScrollsThroughAllElevenItemsAfterSwitchingFromVideos() {
        fun owned(n: Int) = SearchHit.Yours(
            PlayableItem(
                MediaItem(
                    id = MediaItemId("owned-$n"),
                    sourceId = SourceId("downloads"),
                    title = "Owned item $n",
                    publishedAt = null,
                    duration = null,
                    mediaUrl = HttpUrl.of("https://example.test/owned-$n.mp4"),
                ),
                PlayHandle.Podcast(),
            ),
            setOf(YourPlace.PHONE),
        )
        val firstVideo = SearchHit.Video(
            title = "Video 1",
            subtitle = null,
            artworkUrl = null,
            watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=video000001"),
            durationSeconds = 60,
        )
        show(
            nothingFound.copy(
                query = "owned",
                yours = SearchSection.Searching,
                videos = SearchSection.Found(Page.last(listOf(firstVideo))),
            ),
        )
        composeTestRule.onNodeWithText("Video 1").assertIsDisplayed()

        composeTestRule.runOnIdle {
            results = nothingFound.copy(
                query = "owned",
                yours = SearchSection.Found((1..11).map(::owned)),
                videos = SearchSection.Found(Page.last(listOf(firstVideo))),
            )
        }
        composeTestRule.onNodeWithText("Owned item 1").assertIsDisplayed()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Owned item 11"))
        composeTestRule.onNodeWithText("Owned item 11").assertIsDisplayed()

        composeTestRule.onNodeWithTag(SEARCH_TAB_TAG + SearchTab.VIDEOS.name).performClick()
        composeTestRule.onNodeWithText("Video 1").assertIsDisplayed()
        composeTestRule.onNodeWithTag(SEARCH_TAB_TAG + SearchTab.YOURS.name).performClick()
        composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Owned item 1"))
        composeTestRule.onNodeWithText("Owned item 1").assertIsDisplayed()
    }
}
