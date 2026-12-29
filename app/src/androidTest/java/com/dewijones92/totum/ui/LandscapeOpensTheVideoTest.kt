package com.dewijones92.totum.ui

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.DownloadsRequests
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.playlist.PlaylistRequests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** ADR 9: a phone on its side opens the video, but never over a page that somebody just asked for. */
class LandscapeOpensTheVideoTest {

    @get:Rule
    val compose = createComposeRule()

    private var orientation by mutableIntStateOf(Configuration.ORIENTATION_LANDSCAPE)
    private var reelOpen by mutableStateOf(true)
    private val tabs = TabNavigation()
    private val pages = ShellPages()
    private val place = ReelsPlace()
    private val sharedPages = FakeAppContainer().sharedPages
    private var opened = 0

    @Before
    @After
    fun nothingIsAskedFor() {
        DownloadsRequests.consumed()
        PlaylistRequests.consumed()
    }

    /** As the shell puts the two together. */
    private fun show() {
        compose.setContent {
            val turned = Configuration(LocalConfiguration.current).also { it.orientation = orientation }
            CompositionLocalProvider(LocalConfiguration provides turned) {
                LandscapeOpensTheVideo(VIDEO, reelOpen, place, tabs, pages) { opened++ }
                val uncover = { _: String ->
                    place.askedFor(reelOpen)
                    reelOpen = false
                }
                AnswerShellRequests(sharedPages, tabs, pages, uncover) {}
            }
        }
        compose.waitForIdle()
    }

    private fun after(change: () -> Unit): Int {
        compose.runOnIdle(change)
        compose.waitForIdle()
        return opened
    }

    private fun aPageTakesTheReelsPlace(open: () -> Unit) {
        show()
        val times = after {
            reelOpen = false
            open()
        }
        assertEquals("the player opened over the page", 0, times)
        val closed = after {
            tabs.tabChosen()
            pages.clear()
        }
        assertEquals("the player opened as the page closed", 0, closed)
    }

    @Test
    fun askInThePlaceOfAReelIsNotCovered() = aPageTakesTheReelsPlace { tabs.openAsk("test") }

    @Test
    fun aMusicPageInThePlaceOfAReelIsNotCovered() = aPageTakesTheReelsPlace {
        tabs.open(MusicPage.Album("MPREb_made_up", title = "A made-up album"))
    }

    @Test
    fun aSearchInThePlaceOfAReelIsNotCovered() = aPageTakesTheReelsPlace {
        tabs.openSearch(TopLevelDestination.Videos)
    }

    @Test
    fun aChannelInThePlaceOfAReelIsNotCovered() = aPageTakesTheReelsPlace {
        val url = HttpUrl.of("https://www.youtube.com/@walking")
        pages.openSource(MediaSource.VideoChannel(SourceId(url.value), "The Walking Channel", url))
    }

    /** The Library shows these two itself, so there is no page of the shell's to be asked. */
    private fun theLibraryTakesTheReelsPlace(ask: () -> Unit) {
        show()

        assertEquals("the player opened over the Library", 0, after(ask))
        assertFalse("the reel is still in front", reelOpen)
        after { reelOpen = true }
        assertEquals("the next reel closes with nothing in its place", 1, after { reelOpen = false })
    }

    @Test
    fun downloadsInThePlaceOfAReelAreNotCovered() = theLibraryTakesTheReelsPlace {
        DownloadsRequests.open(DownloadsSection.ON_THE_PHONE, "test")
    }

    @Test
    fun aPlaylistInThePlaceOfAReelIsNotCovered() = theLibraryTakesTheReelsPlace {
        PlaylistRequests.open(PlaylistId("a-made-up-playlist"), "test")
    }

    @Test
    fun whatTookAReelsPlaceOnAnUprightPhoneSaysNothingAboutTheNextReel() {
        orientation = Configuration.ORIENTATION_PORTRAIT
        show()
        after { DownloadsRequests.open(DownloadsSection.ON_THE_PHONE, "test") }

        after { reelOpen = true }
        after { orientation = Configuration.ORIENTATION_LANDSCAPE }
        assertEquals("a reel is in front", 0, opened)

        assertEquals(1, after { reelOpen = false })
    }

    @Test
    fun aReelThatClosesWithNothingInItsPlaceStillLeavesItsVideoOpen() {
        show()

        assertEquals(1, after { reelOpen = false })
    }

    @Test
    fun turningThePhoneOpensTheVideoOverAskAndNotOverASearch() {
        orientation = Configuration.ORIENTATION_PORTRAIT
        reelOpen = false
        show()

        after { tabs.openAsk("test") }
        assertEquals(1, after { orientation = Configuration.ORIENTATION_LANDSCAPE })

        after {
            orientation = Configuration.ORIENTATION_PORTRAIT
            tabs.openSearch(TopLevelDestination.Videos)
        }
        assertEquals(1, after { orientation = Configuration.ORIENTATION_LANDSCAPE })
    }

    private companion object {
        val VIDEO = ShellPlayback(
            PlaybackState(
                itemId = MediaItemId("short"),
                title = "A made-up short",
                artist = "A made-up maker",
                artworkUrl = null,
                isPlaying = false,
                positionMs = 1_000,
                durationMs = 30_000,
                speed = 1f,
                hasVideo = true,
            ),
        )
    }
}
