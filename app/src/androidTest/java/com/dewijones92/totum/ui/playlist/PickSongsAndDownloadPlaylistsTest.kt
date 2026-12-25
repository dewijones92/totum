package com.dewijones92.totum.ui.playlist

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.playlist.PlaylistAddition
import com.dewijones92.totum.data.playlist.addAll
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.CollectionDownloadAsk
import com.dewijones92.totum.ui.common.DOWNLOAD_ALL_TAG
import com.dewijones92.totum.ui.common.EPISODE_PICKER_TAG
import com.dewijones92.totum.ui.common.EpisodePicker
import com.dewijones92.totum.ui.common.HOLD_TO_CONFIRM_TAG
import com.dewijones92.totum.ui.common.LocalOpenSearch
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.common.OFFLINE_LINE_TAG
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.SELECTION_ACTIONS_TAG
import com.dewijones92.totum.ui.common.SELECTION_BAR_TAG
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.music.MusicAlbumScreen
import com.dewijones92.totum.ui.waitForNode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PickSongsAndDownloadPlaylistsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val activity get() = rule.activity
    private val downloads = FakeDownloadManager()

    @After
    fun forgetRequests() = PlaylistRequests.consumed()

    private fun url(id: String) = HttpUrl.of("https://www.youtube.com/watch?v=$id")

    private fun track(id: String, title: String) = MusicSong(id, title, "Erik Satie", null, 180, null, url(id))

    private val album = MusicAlbum(
        browseId = "MPREb_album",
        title = "Gymnopedies",
        artist = "Erik Satie",
        artistBrowseId = null,
        year = "1888",
        kind = MusicReleaseKind.ALBUM,
        summary = null,
        description = null,
        thumbnailUrl = null,
        playlistId = null,
        tracks = listOf(
            track("firstsong01", "First song"),
            track("secondsong2", "Second song"),
            track("thirdsong03", "Third song"),
        ),
    )

    private fun playable(id: String, title: String, kind: MediaContentKind = MediaContentKind.STANDARD) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = title,
            publishedAt = null,
            duration = null,
            mediaUrl = url(id),
            contentKind = kind,
        ),
        PlayHandle.Video(url(id)),
    )

    private fun song(id: String, title: String) = playable(id, title, MediaContentKind.MUSIC)

    private fun container() = FakeAppContainer(
        downloadManager = downloads,
        musicCatalogue = FakeYouTubeMusicCatalogue(albumsById = mapOf(album.browseId to album)),
    )

    private fun FakeAppContainer.playlist(name: String, vararg items: PlayableItem): PlaylistId = runBlocking {
        localPlaylistStore.create(name).also { id -> localPlaylistStore.addAll(id, name, items.toList()) }
    }

    private fun show(container: FakeAppContainer, onSearch: () -> Unit = {}, screen: @Composable () -> Unit) {
        rule.setContent {
            TotumTheme {
                val host = remember { SnackbarHostState() }
                CompositionLocalProvider(
                    LocalSnackbarOffers provides rememberSnackbarOffers(host),
                    LocalOpenSearch provides onSearch,
                ) {
                    ProvidePlayStates(container, onOpenSource = {}) {
                        Scaffold(snackbarHost = { SnackbarHost(host) }) { inner ->
                            Box(Modifier.padding(inner)) { screen() }
                        }
                        CollectionDownloadAsk(container.collectionDownloads)
                        EpisodePicker(container.episodeDownloads, container.downloadManager, remembered = null)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun reveal(title: String) {
        rule.onAllNodes(hasScrollToIndexAction() and !hasTestTag(SELECTION_ACTIONS_TAG)).onFirst()
            .performScrollToNode(hasText(title))
        rule.waitForIdle()
    }

    private fun longPress(title: String) {
        rule.onNodeWithText(title).performTouchInput { longClick(percentOffset(HOLD_X, HOLD_Y)) }
        rule.waitForIdle()
    }

    private fun tapChip(label: Int) {
        val text = activity.getString(label)
        rule.onNodeWithTag(SELECTION_ACTIONS_TAG).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    private fun holdToConfirm() {
        rule.onNodeWithTag(HOLD_TO_CONFIRM_TAG).performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
    }

    private fun soundOnlyAsked() = downloads.requested.associate { it.first.value to it.second }

    private fun waitForText(text: String) = rule.waitForNode(hasText(text, substring = true), TIMEOUT_MS)

    @Test
    fun `pick two songs on an album and make a playlist of them then open it`() {
        val container = container()
        show(container) {
            var open by remember { mutableStateOf<PlaylistId?>(null) }
            AnswerPlaylistRequests(consume = true) { open = it }
            open?.let { LocalPlaylistDetailScreen(container, it, onBack = {}) }
                ?: MusicAlbumScreen(container, MusicPage.Album(album.browseId, title = album.title)) {}
        }
        waitForText(album.title)
        reveal("Third song")
        reveal("First song")

        longPress("First song")
        reveal("Second song")
        rule.onNodeWithText("Second song").performClick()
        rule.onNodeWithText(activity.resources.getQuantityString(R.plurals.selected_count, 2, 2)).assertIsDisplayed()
        TestShots.take("album-two-songs-picked")

        tapChip(R.string.playlist_add_to)
        rule.onNodeWithText(activity.getString(R.string.playlist_new_name)).performTextInput("Road trip")
        rule.onNodeWithText(activity.getString(R.string.playlist_create_add)).performClick()

        waitForText("Added 2 to “Road trip”")
        rule.onAllNodesWithTag(SELECTION_BAR_TAG).assertCountEquals(0)
        TestShots.take("added-to-playlist-says-so")
        rule.onNodeWithText(activity.getString(R.string.playlist_added_open)).performClick()

        waitForText("Second song")
        rule.onNodeWithText("First song").assertIsDisplayed()
        rule.onNodeWithText("Second song").assertIsDisplayed()
        rule.onAllNodesWithText("Third song").assertCountEquals(0)
        rule.onNodeWithTag(OFFLINE_LINE_TAG).assertTextContains("0 of 2 on this phone", substring = true)
    }

    @Test
    fun `a playlist brought back with undo opens again and stays open`() {
        val container = container()
        val road = container.playlist("Road trip", song("firstsong01", "First song"))
        var open by mutableStateOf(true)
        show(container) { if (open) LocalPlaylistDetailScreen(container, road, onBack = { open = false }) }
        waitForText("First song")

        rule.onAllNodesWithContentDescription(activity.getString(R.string.queue_menu)).onFirst().performClick()
        waitForText(activity.getString(R.string.playlist_delete))
        rule.onNodeWithText(activity.getString(R.string.playlist_delete)).performClick()
        waitForText(activity.getString(R.string.undo))
        assertEquals("deleting leaves the page", false, open)
        rule.onNodeWithText(activity.getString(R.string.undo)).performClick()
        rule.waitForIdle()
        open = true

        waitForText("First song")
        rule.waitForIdle()
        assertEquals("the page closed itself again", true, open)
    }

    @Test
    fun `the menu button on an album song still opens its menu`() {
        val container = container()
        show(container) { MusicAlbumScreen(container, MusicPage.Album(album.browseId, title = album.title)) {} }
        waitForText(album.title)
        reveal("First song")

        rule.onAllNodesWithContentDescription(activity.getString(R.string.queue_menu)).onFirst().performClick()

        waitForText(activity.getString(R.string.queue_play_next))
        rule.onAllNodesWithTag(SELECTION_BAR_TAG).assertCountEquals(0)
    }

    @Test
    fun `a playlist of songs downloads what is missing after one hold and then says it is all here`() {
        val container = container()
        val songs = arrayOf(song("firstsong01", "First song"), song("secondsong2", "Second song"), song("t3", "Third"))
        val road = container.playlist("Road trip", *songs)
        runBlocking { downloads.download(songs.first(), audioOnly = true) }
        downloads.requested.clear()
        show(container) { LocalPlaylistDetailScreen(container, road, onBack = {}) }
        waitForText("1 of 3 on this phone")
        rule.onNodeWithTag(DOWNLOAD_ALL_TAG).assertIsEnabled()
            .assertTextContains(activity.getString(R.string.music_download_album))
        TestShots.take("playlist-page-download")

        rule.onNodeWithTag(DOWNLOAD_ALL_TAG).performClick()
        waitForText("Download 2 songs of “Road trip”")
        TestShots.take("playlist-download-confirm")
        assertTrue("nothing starts before the hold", downloads.requested.isEmpty())
        holdToConfirm()

        waitForText("All 3 on this phone")
        assertEquals(mapOf("secondsong2" to true, "t3" to true), soundOnlyAsked())
        rule.onNodeWithTag(DOWNLOAD_ALL_TAG).assertIsNotEnabled()
            .assertTextContains(activity.getString(R.string.download_all_here))
        TestShots.take("playlist-page-all-here")
    }

    @Test
    fun `a playlist with a video in it asks once in the sheet and not per item`() {
        val container = container()
        val mixed = container.playlist("Mixed", song("firstsong01", "First song"), playable("v1", "A film"))
        show(container) { LocalPlaylistDetailScreen(container, mixed, onBack = {}) }
        waitForText("0 of 2 on this phone")

        rule.onNodeWithTag(DOWNLOAD_ALL_TAG)
            .assertTextContains(activity.getString(R.string.download_all))
            .performClick()

        rule.waitForNode(hasTestTag(EPISODE_PICKER_TAG), TIMEOUT_MS)
        rule.onAllNodesWithTag(HOLD_TO_CONFIRM_TAG).assertCountEquals(0)
        TestShots.take("mixed-playlist-sheet")
        rule.onNodeWithText(activity.getString(R.string.episodes_download, 2)).performClick()

        rule.waitUntil(TIMEOUT_MS) { downloads.requested.size == 2 }
        assertEquals(mapOf("firstsong01" to true, "v1" to false), soundOnlyAsked())
    }

    @Test
    fun `an empty playlist says how to fill it and offers Search`() {
        val container = container()
        val empty = container.playlist("Road trip")
        var searches = 0
        show(container, onSearch = { searches++ }) { LocalPlaylistDetailScreen(container, empty, onBack = {}) }
        waitForText("Road trip")

        rule.onNodeWithText(activity.getString(R.string.playlist_empty_hint)).assertIsDisplayed()
        rule.onAllNodesWithTag(DOWNLOAD_ALL_TAG).assertCountEquals(0)
        TestShots.take("empty-playlist")
        rule.onNodeWithText(activity.getString(R.string.playlist_empty_search)).performClick()

        assertEquals(1, searches)
    }

    @Test
    fun `the playlists list shows what is offline and downloads two at once with a shared song fetched once`() {
        val container = container()
        val first = song("firstsong01", "First song")
        val second = song("secondsong2", "Second song")
        container.playlist("Road trip", first, second)
        container.playlist("Sleep", second)
        runBlocking { downloads.download(first, audioOnly = true) }
        downloads.requested.clear()
        show(container) { LocalPlaylistsScreen(container, onBack = {}, onOpen = {}) }
        waitForText("1 of 2 on this phone")
        waitForText("0 of 1 on this phone")

        longPress("Road trip")
        rule.onNodeWithText("Sleep").performClick()
        rule.onNodeWithText(activity.resources.getQuantityString(R.plurals.selected_count, 2, 2)).assertIsDisplayed()
        TestShots.take("playlists-list-two-picked")
        tapChip(R.string.download_all)
        waitForText("Download 1 song of “2 playlists”")
        holdToConfirm()

        waitForText("All 2 on this phone")
        assertEquals(listOf("secondsong2"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `asking for a playlist opens it in the Library over whatever music page was showing`() {
        val container = container()
        val road = container.playlist("Road trip", song("onlyhere001", "Only in the playlist"))
        rule.setContent {
            TotumTheme {
                AppShell(
                    container,
                    askForNotifications = {},
                    openMusicPage = MusicPage.Album(album.browseId, title = album.title),
                )
            }
        }
        waitForText(album.title)

        rule.runOnUiThread { PlaylistRequests.open(road, "a test") }

        waitForText("Only in the playlist")
        rule.waitUntil(TIMEOUT_MS) { PlaylistRequests.requested.value == null }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(album.title).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag(DOWNLOAD_ALL_TAG).assertIsDisplayed()
    }

    @Test
    fun `what an add did is said in the same words whatever was added`() {
        fun said(added: Int, already: Int = 0, couldNot: Int = 0) =
            addedText(activity.resources, PlaylistAddition(PlaylistId("x"), "Mix", added, already, couldNot))

        assertEquals("✅ Added 5 to “Mix”", said(5))
        assertEquals("✅ Added 5 to “Mix” · 2 already there", said(5, already = 2))
        assertEquals("✅ Added 1 to “Mix” · 2 already there · 🚫 1 could not be added", said(1, 2, 1))
        assertEquals("👌 Already in “Mix”", said(0, already = 1))
        assertEquals("👌 All 3 are already in “Mix”", said(0, already = 3))
        assertEquals("❌ Nothing could be added to “Mix”", said(0, couldNot = 2))
    }

    @Test
    fun `adding the same songs again says they were there and adds nothing`() {
        val container = container()
        val road = container.playlist("Road trip", song("firstsong01", "First song"))
        val again = runBlocking {
            container.localPlaylistStore.addAll(road, "Road trip", listOf(song("firstsong01", "First song")))
        }

        assertEquals("👌 Already in “Road trip”", addedText(activity.resources, again))
        assertEquals(1, runBlocking { container.localPlaylistStore.observeItems(road).first().size })
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val HOLD_X = 0.1f
        const val HOLD_Y = 0.5f
    }
}
