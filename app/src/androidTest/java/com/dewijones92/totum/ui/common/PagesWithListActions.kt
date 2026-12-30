package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.inbox.InMemoryNewFromPhones
import com.dewijones92.totum.data.inbox.InboxAnswer
import com.dewijones92.totum.data.inbox.InboxMessage
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.phone.ImportedPhoneMedia
import com.dewijones92.totum.data.phone.InMemoryPhoneMedia
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchSource
import com.dewijones92.totum.data.search.TorrentPicks
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.data.torrent.fake.FakeHomeTorrentServer
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicListing
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.innertube.playlists.PlaylistVideosResult
import com.dewijones92.totum.innertube.playlists.fake.FakeYouTubePlaylists
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.phonemedia.PhoneMediaServices
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.ui.inbox.NewFromPhonesScreen
import com.dewijones92.totum.ui.library.DOWNLOADS_RETRY_ALL_TAG
import com.dewijones92.totum.ui.library.DownloadSort
import com.dewijones92.totum.ui.library.DownloadsContent
import com.dewijones92.totum.ui.library.LibraryViewModel
import com.dewijones92.totum.ui.library.PhoneMediaScreen
import com.dewijones92.totum.ui.library.PhotoGridTab
import com.dewijones92.totum.ui.library.Sections
import com.dewijones92.totum.ui.music.ArtistSongsScreen
import com.dewijones92.totum.ui.music.MusicAlbumScreen
import com.dewijones92.totum.ui.playlist.PlaylistScreen
import com.dewijones92.totum.ui.podcasts.PodcastFeedScreen
import com.dewijones92.totum.ui.podcasts.PodcastsScreen
import com.dewijones92.totum.ui.search.SearchRequests
import com.dewijones92.totum.ui.search.SearchScreen
import com.dewijones92.totum.ui.search.TorrentShelf
import com.dewijones92.totum.ui.videos.VideosContent
import com.dewijones92.totum.ui.videos.VideosViewModel
import java.nio.file.Files
import java.time.Instant

/** A real page, the tag of what acts on its whole list, and what makes that list long when it does not start so. */
internal class PageWithActions(
    val container: AppContainer,
    val actions: String = LIST_ACTIONS_TAG,
    val makeLong: (ComposeTestRule, list: () -> SemanticsNodeInteraction) -> Unit = { _, _ -> },
    val content: @Composable (AppContainer) -> Unit,
)

/** Every page whose list has actions of its own (ADR 326). A new one is one more line here. */
internal object PagesWithListActions {

    const val PLAYLIST = "account-playlist"
    const val EPISODE_PICKER = "episode-picker"
    const val PHONE_VIDEOS = "phone-videos"

    private val makers: Map<String, () -> PageWithActions> = mapOf(
        PLAYLIST to ::accountPlaylist,
        "album" to ::album,
        "artist-songs" to ::artistSongs,
        "new-from-phones" to ::newFromPhones,
        "podcast" to ::podcast,
        "podcasts" to ::podcasts,
        "videos" to ::videos,
        PHONE_VIDEOS to ::phoneVideos,
        "phone-photos" to ::phonePhotos,
        "torrent-results" to ::torrentResults,
        EPISODE_PICKER to ::episodePicker,
        "downloads-failed" to ::failedDownloads,
    )

    val names: Set<String> = makers.keys

    fun make(name: String): PageWithActions = makers.getValue(name)()

    private const val ROWS = 150
    private const val TIMES_MORE = 4
    private val numbers = 1..ROWS
    private val feedUrl = HttpUrl.of("https://feeds.example.com/show.rss")
    private val feed = MediaSource.PodcastFeed(SourceId(feedUrl.value), "The Show", feedUrl)

    private fun url(n: Int) = HttpUrl.of("https://www.youtube.com/watch?v=${videoId(n)}")

    private fun videoId(n: Int) = "row%08d".format(n)

    private fun item(n: Int) = MediaItem(
        id = MediaItemId(videoId(n)),
        sourceId = feed.id,
        title = "Row $n",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://x.test/$n.mp3"),
    )

    private fun song(n: Int) = MusicSong(videoId(n), "Row $n", "Erik Satie", null, 180, null, url(n))

    private fun accountPlaylist(): PageWithActions {
        val videos = numbers.map { FeedVideo(videoId(it), "Row $it", "A channel", 600, null, url(it)) }
        val playlists = FakeYouTubePlaylists(videos = PlaylistVideosResult.Success(Page.last(videos)))
        return PageWithActions(FakeAppContainer(youTubePlaylists = playlists)) {
            PlaylistScreen(it, Playlist("VLlong", "A long playlist", null, null), onBack = {})
        }
    }

    private fun album(): PageWithActions {
        val album = MusicAlbum(
            browseId = "MPREb_long",
            title = "Every Gymnopedie",
            artist = "Erik Satie",
            artistBrowseId = null,
            year = "1888",
            kind = MusicReleaseKind.ALBUM,
            summary = null,
            description = null,
            thumbnailUrl = null,
            playlistId = null,
            tracks = numbers.map(::song),
        )
        val catalogue = FakeYouTubeMusicCatalogue(albumsById = mapOf(album.browseId to album))
        return PageWithActions(FakeAppContainer(musicCatalogue = catalogue)) {
            MusicAlbumScreen(it, MusicPage.Album(browseId = album.browseId, title = album.title), onBack = {})
        }
    }

    private fun artistSongs(): PageWithActions {
        val catalogue = FakeYouTubeMusicCatalogue(listingPages = mapOf(null to Page.last(numbers.map(::song))))
        return PageWithActions(FakeAppContainer(musicCatalogue = catalogue)) {
            ArtistSongsScreen(it, MusicPage.ArtistSongs(MusicListing("VLsatie", null), "Erik Satie"), onBack = {})
        }
    }

    private fun newFromPhones(): PageWithActions {
        val api = object : PhoneInboxApi {
            override suspend fun poll(me: Requester): HomeAnswer<InboxAnswer> = HomeAnswer.Ok(InboxAnswer())

            override suspend fun send(send: InboxSend): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)

            override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
        }
        val me = Requester("phone-a", "Phone A")
        val received = NewFromPhones(InMemoryNewFromPhones())
        received.add(
            InboxMessage(
                "send-1",
                "phone-b",
                "Phone B",
                sentAtMs = System.currentTimeMillis(),
                items = numbers.map { item(it).asPlayable().toBackup() },
            ),
        )
        val hub = PhoneInboxHub(
            received,
            PhoneInboxSync({ api }, { me }, received),
            { error("nothing is sent in this test") },
            { me },
            Operations(),
        )
        val container = object : AppContainer by FakeAppContainer() {
            override val phoneInbox: PhoneInboxHub = hub
        }
        return PageWithActions(container) { NewFromPhonesScreen(it, onBack = {}) }
    }

    private fun withTheShow() = FakeAppContainer(
        podcastRepository = FakePodcastRepository(
            initialSubscriptions = listOf(Subscription(feed, Instant.EPOCH)),
            initialEpisodes = numbers.map(::item),
        ),
    )

    private fun podcast() = PageWithActions(withTheShow()) { PodcastFeedScreen(it, feed, onBack = {}) }

    private fun podcasts() = PageWithActions(withTheShow()) { PodcastsScreen(it) }

    private fun videos() = PageWithActions(FakeAppContainer()) {
        VideosContent(
            state = VideosViewModel.UiState(videos = numbers.map(::item), signedIn = true),
            newUploadsCount = 0,
            actions = rememberMediaItemActions(it),
            onSubscribe = {},
            onDialogClosed = {},
            onPlay = {},
            onDownload = {},
            onDeleteDownload = {},
            onSelectFeed = {},
            onChannelClick = {},
            onSwitchMode = {},
            onGoToChannel = {},
            onOpenPlaylists = {},
            onOpenShorts = {},
            onOpenNotifications = {},
            onRefresh = {},
            onSetSort = {},
            onLoadMore = {},
            filter = MediaFilter.ALL,
            onSetFilter = {},
        )
    }

    private fun withPhoneMedia(kind: PhoneMediaKind, extension: String) = FakeAppContainer(
        phoneMedia = PhoneMediaServices.inMemory(
            device = InMemoryPhoneMedia(
                numbers.map { n ->
                    val file = "/made-up/row-$n.$extension"
                    PhoneMediaEntry(kind, "$n", "Row $n", file, "file://$file", addedAtSeconds = n.toLong())
                },
            ),
            imports = ImportedPhoneMedia(Files.createTempDirectory("list-actions").toFile()),
        ),
    )

    private fun phoneVideos() =
        PageWithActions(withPhoneMedia(PhoneMediaKind.VIDEO, "mp4")) { PhoneMediaScreen(it, onBack = {}) }

    private fun phonePhotos() = PageWithActions(withPhoneMedia(PhoneMediaKind.PHOTO, "jpg")) {
        PhotoGridTab(it, it.phoneMedia.device, onOpenPhoto = {})
    }

    private fun torrentResults(): PageWithActions {
        val hits = numbers.map { n ->
            SearchHit.Torrent(
                title = "Public Domain Film $n",
                subtitle = null,
                artworkUrl = null,
                link = TorrentLink.ViaIndexer("/$n/download"),
                seeders = n,
                sizeBytes = 1,
                indexer = "x",
                resolution = TorrentPicks.RESOLUTIONS[n % TorrentPicks.RESOLUTIONS.size],
                trusted = n % 3 == 0,
            )
        }
        val source = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(hits)) }
        val container = FakeAppContainer(torrentSearchSource = source, homeTorrentServer = FakeHomeTorrentServer())
        return PageWithActions(container, makeLong = ::showMoreTorrents) {
            SearchScreen(it, initialRequest = SearchRequests.Request(1, "public domain film"))
        }
    }

    private fun showMoreTorrents(compose: ComposeTestRule, list: () -> SemanticsNodeInteraction) {
        val more = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .getQuantityString(R.plurals.torrent_show_more, TorrentShelf.PAGE, TorrentShelf.PAGE)
        repeat(TIMES_MORE) {
            list().performScrollToNode(hasText(more))
            compose.onNodeWithText(more).performClick()
            compose.waitForIdle()
        }
        list().performScrollToIndex(0)
        compose.waitForIdle()
    }

    private fun episodePicker(): PageWithActions {
        val container = FakeAppContainer()
        val episodes = numbers.map { PlayableItem(item(it), PlayHandle.Video(url(it))) }
        return PageWithActions(container) {
            EpisodePicker(container.episodeDownloads, container.downloadManager, DownloadChoice.Video(720))
            LaunchedEffect(Unit) { container.episodeDownloads.ask("A long series", episodes) }
        }
    }

    private fun failedDownloads() = PageWithActions(FakeAppContainer(), DOWNLOADS_RETRY_ALL_TAG) {
        DownloadsContent(
            downloaded = emptyList(),
            inProgress = emptyList(),
            failed = numbers.map { LibraryViewModel.Failed(item(it), "no space") },
            storage = StorageUsage(itemCount = 0, usedBytes = 0, freeBytes = null),
            sort = DownloadSort.DEFAULT,
            onBack = {},
            onPlay = {},
            onDelete = {},
            onCancel = {},
            onCancelAll = {},
            onRetry = {},
            onDismiss = {},
            onAddToPlaylist = {},
            onSetSort = {},
            sections = Sections(current = DownloadsSection.FAILED),
        )
    }
}
