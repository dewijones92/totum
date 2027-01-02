package com.dewijones92.totum.di.fake

import com.dewijones92.totum.SharedPages
import com.dewijones92.totum.ai.AiFeatures
import com.dewijones92.totum.audiobooks.BookPlayer
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.bedtime.Bedtime
import com.dewijones92.totum.bedtime.InMemoryBedtimeStore
import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.cast.CastStarts
import com.dewijones92.totum.cast.DeviceSendPorts
import com.dewijones92.totum.cast.EmptyNearbyScanner
import com.dewijones92.totum.cast.InMemoryAirPlayCredentialStore
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.clock.ClockController
import com.dewijones92.totum.clock.InMemoryClockStore
import com.dewijones92.totum.clock.NoClockPorts
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.InMemoryDailyAlarmStore
import com.dewijones92.totum.dailyalarms.NoDailyAlarmPorts
import com.dewijones92.totum.data.ask.AskCopies
import com.dewijones92.totum.data.ask.AskService
import com.dewijones92.totum.data.channel.ChannelLatestUploads
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.InMemoryChannelLatestStore
import com.dewijones92.totum.data.channel.fake.FakeChannelRepository
import com.dewijones92.totum.data.content.ContentRefresher
import com.dewijones92.totum.data.content.SeenItemsTracker
import com.dewijones92.totum.data.content.fake.InMemorySeenItemsTracker
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.InMemoryDownloadLocks
import com.dewijones92.totum.data.download.LockingDownloadManager
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.AdoptedInMemory
import com.dewijones92.totum.data.family.ControlledDevice
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.family.FamilyPairing
import com.dewijones92.totum.data.family.FamilyPhone
import com.dewijones92.totum.data.family.FamilyRelayApi
import com.dewijones92.totum.data.family.FamilyTablet
import com.dewijones92.totum.data.family.nameOf
import com.dewijones92.totum.data.feed.FeedCache
import com.dewijones92.totum.data.feed.NoOpFeedCache
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.data.group.SourceGroupStore
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceTeller
import com.dewijones92.totum.data.home.HomeSignIn
import com.dewijones92.totum.data.home.HomeSignInClient
import com.dewijones92.totum.data.home.InMemoryHomeSignInStore
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.importexport.OpmlExporter
import com.dewijones92.totum.data.importexport.SubscriptionImportParser
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.NotebookInMemory
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.data.labels.voices.VoicesNotebook
import com.dewijones92.totum.data.labels.voices.VoicesNotes
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.playlist.fake.InMemoryPlaylistNotes
import com.dewijones92.totum.data.playlist.shared.PlaylistSharing
import com.dewijones92.totum.data.playlist.shared.SharingDevice
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.search.InnerTubeMusicAlbumSearchSource
import com.dewijones92.totum.data.search.InnerTubeMusicArtistSearchSource
import com.dewijones92.totum.data.search.SearchHistoryStore
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchSource
import com.dewijones92.totum.data.search.YtDlpVideoSearchSource
import com.dewijones92.totum.data.search.fake.InMemorySearchHistoryStore
import com.dewijones92.totum.data.shuffle.WholeSource
import com.dewijones92.totum.data.source.ChannelCredits
import com.dewijones92.totum.data.source.DefaultSourceLocator
import com.dewijones92.totum.data.source.SourceLocator
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.data.torrent.TorrentSidecarSubtitles
import com.dewijones92.totum.data.torrent.TorrentsSeen
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.data.words.WordsAnswer
import com.dewijones92.totum.data.words.fake.InMemoryWordsChoices
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.NoReconciledAccountProgress
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.ReconciledAccountProgress
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.downloads.DownloadCancel
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.downloads.EpisodeDownloads
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.NoHomeNotices
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.exsurge.ExsurgeController
import com.dewijones92.totum.exsurge.InMemoryExsurgeStore
import com.dewijones92.totum.exsurge.NoExsurgePorts
import com.dewijones92.totum.family.ControlledHere
import com.dewijones92.totum.family.ControlledQueue
import com.dewijones92.totum.family.FamilyControl
import com.dewijones92.totum.family.FamilyEnds
import com.dewijones92.totum.family.WatchedAdopted
import com.dewijones92.totum.groups.GroupNews
import com.dewijones92.totum.groups.InMemoryGroupNewsStore
import com.dewijones92.totum.homeserver.DeviceLabelStore
import com.dewijones92.totum.homeserver.HomeServerSignIn
import com.dewijones92.totum.homeserver.InMemoryChosenName
import com.dewijones92.totum.homeserver.InMemorySeenSignIns
import com.dewijones92.totum.homeserver.MyDevices
import com.dewijones92.totum.homeserver.SignInName
import com.dewijones92.totum.importexport.SubscriptionImporter
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.channel.YouTubeChannel
import com.dewijones92.totum.innertube.channel.fake.FakeYouTubeChannel
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.innertube.comments.fake.FakeYouTubeComments
import com.dewijones92.totum.innertube.feeds.YouTubeFeeds
import com.dewijones92.totum.innertube.feeds.fake.FakeYouTubeFeeds
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.YouTubeMusicLibrary
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicLibrary
import com.dewijones92.totum.innertube.player.ChannelCreditsResult
import com.dewijones92.totum.innertube.player.LiveCheck
import com.dewijones92.totum.innertube.playlists.YouTubePlaylists
import com.dewijones92.totum.innertube.playlists.fake.FakeYouTubePlaylists
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.innertube.related.fake.FakeYouTubeRelated
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.jobs.InMemoryLastRunStore
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.karaoke.InMemoryKaraokeChoices
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.NoSongPlayer
import com.dewijones92.totum.karaoke.SongTracksMaker
import com.dewijones92.totum.karaoke.SongVolumes
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.InMemoryKidsStore
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.NobodyElseSounds
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.live.LiveRefresher
import com.dewijones92.totum.mobiledata.InMemoryMobileDataStore
import com.dewijones92.totum.mobiledata.MobileDataMeter
import com.dewijones92.totum.music.AccountFollows
import com.dewijones92.totum.music.AlbumYears
import com.dewijones92.totum.music.HeardSongs
import com.dewijones92.totum.music.KeptArtistSongs
import com.dewijones92.totum.music.MusicFavourites
import com.dewijones92.totum.music.MusicRadio
import com.dewijones92.totum.music.artistShuffle
import com.dewijones92.totum.music.discoverEngine
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.ownvoice.NoMicrophone
import com.dewijones92.totum.ownvoice.OwnRecordings
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.phoneuse.InMemoryPhoneUseStore
import com.dewijones92.totum.phoneuse.NoPhoneUsePorts
import com.dewijones92.totum.phoneuse.PhoneUse
import com.dewijones92.totum.phoneuse.PhoneUseContext
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.pins.InMemoryPinStore
import com.dewijones92.totum.pins.PinPlayer
import com.dewijones92.totum.pins.PinStore
import com.dewijones92.totum.pins.RecentActions
import com.dewijones92.totum.playback.ActiveMode
import com.dewijones92.totum.playback.ExploreMode
import com.dewijones92.totum.playback.NoOpPlaybackProgressStore
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.playback.QueueStays
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.playlists.CopiesOfFiles
import com.dewijones92.totum.playlists.SharedPlaylists
import com.dewijones92.totum.playlists.SharingMoments
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.queue.GroupDownloads
import com.dewijones92.totum.queue.ListeningSwitcher
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlayTrail
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueSkips
import com.dewijones92.totum.queue.QueueTidy
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.queue.TrailNavigation
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.sharedPagesOf
import com.dewijones92.totum.shuffle.AppSourcePages
import com.dewijones92.totum.shuffle.ShuffleAll
import com.dewijones92.totum.stars.Stars
import com.dewijones92.totum.stats.StatsLog
import com.dewijones92.totum.ui.common.ChannelChooser
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.player.GestureLock
import com.dewijones92.totum.ui.player.InMemoryGestureLockStore
import com.dewijones92.totum.ui.queue.OrderPicksOfQueues
import com.dewijones92.totum.update.AppUpdateInstaller
import com.dewijones92.totum.update.CompanionAssetPrompts
import com.dewijones92.totum.update.InMemoryCompanionAssetPromptStore
import com.dewijones92.totum.update.WhatsNew
import com.dewijones92.totum.uploads.InboxSources
import com.dewijones92.totum.uploads.NewUploads
import com.dewijones92.totum.uploads.QueueForUploads
import com.dewijones92.totum.uploads.UploadsState
import com.dewijones92.totum.uploads.UploadsStore
import com.dewijones92.totum.video.AccountSubscriptions
import com.dewijones92.totum.video.LiveStates
import com.dewijones92.totum.video.ReadyAhead
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.workapps.InMemoryWorkAppsStore
import com.dewijones92.totum.workapps.WorkAppsQuiet
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import okhttp3.OkHttpClient
import java.io.File

/** In-memory [AppContainer] for previews and UI tests. */
class FakeAppContainer(
    override val appUpdate: AppUpdateCheck = AppUpdateCheck("0.1.0-dev", { ReleaseLookup.Unavailable("fake") }),
    override val appInstaller: AppUpdateInstaller? = null,
    override val browser: BrowserApp? = null,
    override val companionAssetPrompts: CompanionAssetPrompts = CompanionAssetPrompts(
        assets = emptyList(),
        store = InMemoryCompanionAssetPromptStore(),
        checkOnLaunch = false,
    ),
    override val whatsNew: WhatsNew? = null,
    override val homeReports: com.dewijones92.totum.diagnostics.HomeReports =
        com.dewijones92.totum.diagnostics.NoHomeReports,
    override val polite: com.dewijones92.totum.polite.Politeness = com.dewijones92.totum.polite.Politeness(),
    override val podcastRepository: PodcastRepository = FakePodcastRepository(),
    override val channelRepository: ChannelRepository = FakeChannelRepository(),
    override val ytDlpEngine: YtDlpEngine = FakeYtDlpEngine(),
    override val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    override val playbackController: PlaybackController = FakePlaybackController(),
    override val podcastSearchSource: SearchSource = SearchSource { _, _, _ ->
        SearchOutcome.Success(Page.empty())
    },
    /** Null by default: previews and most tests have no home server, which is the common case. */
    override val torrentSearchSource: SearchSource? = null,
    private val targetsApi: com.dewijones92.totum.data.home.TargetsApi? = null,
    private val targetWords: com.dewijones92.totum.targets.TargetWords? = null,
    private val targetWakes: com.dewijones92.totum.targets.wake.Wakes = com.dewijones92.totum.targets.wake.Wakes(),
    override val askService: AskService? = null,
    override val aiFeatures: AiFeatures = AiFeatures.fake(applicationScope),
    override val askCopies: AskCopies = AskCopies({ emptyList() }),
    override val askStateSource: com.dewijones92.totum.ui.ask.AskStateSource? = null,
    override val homeTorrentServer: HomeTorrentServer? = null,
    override val torrentSubtitles: TorrentSidecarSubtitles? = null,
    override val torrentsSeen: TorrentsSeen? = null,
    override val videoSearchSource: SearchSource = YtDlpVideoSearchSource(ytDlpEngine),
    // Empty rather than absent: previews and tests get the section, with nothing in it.
    override val musicSearchSource: SearchSource = SearchSource { _, _, _ ->
        SearchOutcome.Success(Page.last(emptyList()))
    },
    override val searchHistoryStore: SearchHistoryStore = InMemorySearchHistoryStore(),
    private val scopedSearches: MutableMap<String, SearchHistoryStore> = mutableMapOf(),
    override val playHistoryStore: PlayHistoryStore = InMemoryPlayHistoryStore(),
    override val playbackProgressStore: PlaybackProgressStore = NoOpPlaybackProgressStore,
    override val reconciledAccountProgress: ReconciledAccountProgress = NoReconciledAccountProgress,
    override val rowPlayStates: Flow<Map<MediaItemId, PlayState>> = playbackProgressStore.observeStates(),
    override val sourceLocator: SourceLocator = DefaultSourceLocator(podcastRepository, ytDlpEngine),
    override val skipSegmentSource: SkipSegmentSource = SkipSegmentSource { emptyList() },
    override val downloadManager: DownloadManager = FakeDownloadManager(),
    override val lockingDownloads: LockingDownloadManager =
        LockingDownloadManager(downloadManager, InMemoryDownloadLocks()),
    override val kidLock: KidLock = KidLock(),
    override val autoDownloadsPausedForRoom: StateFlow<DownloadRoom?> = MutableStateFlow(null),
    override val gestureLock: GestureLock = GestureLock(InMemoryGestureLockStore()),
    override val folds: Folds = Folds(),
    override val feedCache: FeedCache = NoOpFeedCache,
    override val channelLatestUploads: ChannelLatestUploads = ChannelLatestUploads(
        fetcher = { FetchResult.Failure("no network in the fake") },
        store = InMemoryChannelLatestStore(),
    ),
    override val sourceGroupStore: SourceGroupStore = FakeSourceGroupStore(),
    override val groupFeed: GroupFeed = GroupFeed { emptyList() },
    override val liveStates: LiveStates = LiveStates(),
    override val liveRefresher: LiveRefresher = LiveRefresher(
        CoroutineScope(SupervisorJob()),
        liveStates,
        queued = { emptyList() },
        check = { LiveCheck.Unknown("the fake container asks nobody") },
        onLearned = {},
    ),
    override val videoResolver: VideoResolver = VideoResolver(
        ytDlpEngine,
        skipSegmentSource,
        liveStates = liveStates
    ),
    override val videoPlaybackLauncher: VideoPlaybackLauncher =
        VideoPlaybackLauncher(videoResolver, playbackController, FakeYouTubeWatchHistory(), playHistoryStore),
    override val sleepTimer: SleepTimer = SleepTimer(playbackController, CoroutineScope(SupervisorJob())),
    override val bedtime: Bedtime = Bedtime(
        InMemoryBedtimeStore(),
        sleepTimer,
        playbackController.state,
        kidLocked = { false },
        scope = CoroutineScope(SupervisorJob()),
    ),
    override val groupNews: GroupNews = GroupNews(
        InMemoryGroupNewsStore(),
        latest = { null },
        notify = { _, _ -> false }
    ),
    override val ownVoice: OwnVoice = OwnVoice(
        OwnRecordings(File("nowhere")),
        NoMicrophone,
        NobodyElseSounds,
        kidLock.locked,
        alarmRings = emptyFlow(),
        scope = applicationScope,
    ),
    override val karaoke: Karaoke = Karaoke(InMemoryKaraokeChoices(), { FetchResult.Failure("no page here") }),
    override val songWords: SongWordsFinder =
        SongWordsFinder({ WordsAnswer.Found(emptyList()) }, InMemoryWordsChoices()),
    override val kidsCorner: KidsCorner = KidsCorner(InMemoryKidsStore(), kidLock, SilentKidsVoice(), ownVoice),
    override val clock: ClockController = ClockController(InMemoryClockStore(), NoClockPorts),
    override val dailyAlarms: DailyAlarmController = DailyAlarmController(InMemoryDailyAlarmStore(), NoDailyAlarmPorts),
    override val phoneUse: PhoneUse = PhoneUse(
        InMemoryPhoneUseStore(),
        NoPhoneUsePorts,
        record = {},
        context = PhoneUseContext({ false }, { false }, kidLock, { false }, "com.dewijones92.totum"),
        scope = CoroutineScope(SupervisorJob()),
    ),
    override val workApps: WorkAppsQuiet = WorkAppsQuiet(InMemoryWorkAppsStore(), accessGranted = {
        false
    }, onChanged = {}),
    override val exsurge: ExsurgeController = ExsurgeController(
        InMemoryExsurgeStore(),
        NoExsurgePorts,
        sensorStepsAvailable = { false }
    ),
    override val queueStore: QueueStore = InMemoryQueueStore(),
    override val readyAhead: ReadyAhead = ReadyAhead({ true }, videoResolver::prefetch, applicationScope),
    override val playbackQueue: PlaybackQueue =
        PlaybackQueue(playbackController, videoPlaybackLauncher, CoroutineScope(SupervisorJob()), queueStore),
    override val jellyfin: com.dewijones92.totum.data.home.JellyfinApi? = null,
    override val phoneMedia: com.dewijones92.totum.phonemedia.PhoneMediaServices =
        com.dewijones92.totum.phonemedia.PhoneMediaServices.inMemory(
            device = com.dewijones92.totum.data.phone.InMemoryPhoneMedia(),
            imports = com.dewijones92.totum.data.phone.ImportedPhoneMedia(
                java.nio.file.Files.createTempDirectory("totum-fake-phone-media").toFile(),
            ),
        ),
    override val localPlaylistStore: LocalPlaylistStore = InMemoryLocalPlaylistStore(),
    override val sharedPlaylists: SharedPlaylists = notSharedPlaylists(),
    override val appPreferences: AppPreferences = InMemoryAppPreferences(),
    override val youTubeAccount: YouTubeAccount = YouTubeAccount(FakeYouTubeAuth(), InMemoryTokenStore()),
    override val accountSubscriptions: AccountSubscriptions = AccountSubscriptions(
        subscriptions = FakeYouTubeSubscriptions(),
        actions = FakeYouTubeActions(),
        account = youTubeAccount,
        scope = CoroutineScope(SupervisorJob()),
    ),
    override val youTubeFeeds: YouTubeFeeds = FakeYouTubeFeeds(),
    override val youTubeComments: YouTubeComments = FakeYouTubeComments(),
    override val youTubeRelated: YouTubeRelated = FakeYouTubeRelated(),
    override val youTubeChannel: YouTubeChannel = FakeYouTubeChannel(),
    override val youTubeActions: YouTubeActions = FakeYouTubeActions(),
    override val youTubePlaylists: YouTubePlaylists = FakeYouTubePlaylists(),
    override val musicCatalogue: YouTubeMusicCatalogue = FakeYouTubeMusicCatalogue(),
    override val musicLibrary: YouTubeMusicLibrary = FakeYouTubeMusicLibrary(),
    override val musicFavourites: MusicFavourites =
        MusicFavourites(musicLibrary, youTubeActions, AccountFollows(accountSubscriptions)),
    override val musicAlbumSearchSource: SearchSource = InnerTubeMusicAlbumSearchSource(musicCatalogue),
    override val musicArtistSearchSource: SearchSource = InnerTubeMusicArtistSearchSource(musicCatalogue),
    override val bellSeenTracker: SeenItemsTracker = InMemorySeenItemsTracker(),
    override val contentRefresher: ContentRefresher = ContentRefresher(emptyList(), InMemorySeenItemsTracker()),
    override val subscriptionImporter: SubscriptionImporter = SubscriptionImporter(
        parser = SubscriptionImportParser(),
        exporter = OpmlExporter(),
        podcasts = podcastRepository,
        channels = accountSubscriptions,
        channelResolver = channelRepository,
    ),
    override val backupService: BackupService = BackupService(
        subscriptions = InMemorySubscriptionStore(),
        playlists = InMemoryLocalPlaylistStore(),
        queueStore = InMemoryQueueStore(),
        progress = NoOpPlaybackProgressStore,
        settings = object : BackupService.BackupSettings {
            override fun export(): Map<String, String> = emptyMap()
            override fun restore(values: Map<String, String>) = Unit
        },
        appVersion = "preview",
    ),
) : AppContainer {
    override val chosenSpeed: StateFlow<Float> = MutableStateFlow(1f)

    override val downloadChooser: DownloadChooser by lazy {
        DownloadChooser(appPreferences, downloadManager, applicationScope)
    }

    override val collectionDownloads: CollectionDownloads by lazy {
        CollectionDownloads(downloadManager, episodeDownloads, downloadChooser, applicationScope, operations)
    }

    override val placementChooser: PlacementChooser by lazy { PlacementChooser(appPreferences) }

    override val orderPicks = OrderPicksOfQueues()

    override val channelChooser: ChannelChooser by lazy {
        ChannelChooser(ChannelCredits { ChannelCreditsResult.Failure("the fake container has no network") }, operations)
    }

    override val musicRadio: MusicRadio by lazy {
        MusicRadio(
            musicCatalogue,
            playbackQueue,
            applicationScope,
            recentActions,
            discover = discoverEngine(),
            operations = operations,
            placementChooser = placementChooser,
            variety = { appPreferences.settings.value.radioVariety },
            heard = { HeardSongs { statsLog.all("the radio") }.read() },
        )
    }

    override val shuffleAll: ShuffleAll by lazy {
        ShuffleAll(
            WholeSource(AppSourcePages(youTubeChannel, channelRepository, podcastRepository)),
            playbackQueue,
            recentActions,
            statsLog,
            randomStarts,
            operations = operations,
        )
    }

    override val operations: Operations = Operations()
    override val songVolumes: SongVolumes = SongVolumes(
        karaoke,
        SongTracksMaker(File("nowhere"), ending = ".wav", fetch = { null }, decode = { null }),
        NoSongPlayer,
        operations,
        metered = { false },
        label = "the parts",
    )

    override val sharedPages: SharedPages by lazy { sharedPagesOf(this) }

    override val homeServerSignIn: HomeServerSignIn by lazy {
        HomeServerSignIn(
            HomeSignIn(InMemoryHomeSignInStore()),
            HomeSignInClient(OkHttpClient()),
            appPreferences,
            operations,
            applicationScope,
            "Signing in",
        )
    }

    override val signInName: SignInName = SignInName({ "a3f9c1d2" }, { "Example Phone" }, InMemoryChosenName())

    val signedInDevices: FakeSignedInDevices = FakeSignedInDevices()
    val deviceBook: FakeDeviceBook = FakeDeviceBook()
    var deviceFacts: DeviceFacts = DeviceFacts(kind = DeviceFacts.PHONE, model = "Example Phone", totum = "0.1.0")
    override val myDevices: MyDevices by lazy {
        val token = { appPreferences.settings.value.homeServerToken }
        MyDevices(
            signedInDevices,
            deviceBook,
            DeviceTeller(signedInDevices, deviceBook, token, { "a3f9c1d2" }, { deviceFacts }),
            InMemorySeenSignIns(),
            DeviceLabelStore(),
        )
    }

    /** Two containers that share one are a phone and a device that it can control. */
    var familyRelay: FamilyRelayApi = FamilyOnATable()
    var familyId: FamilyId = FamilyId("a3f9c1d2", "Example Phone")
    var familyController: Adopted? = null
    override val family: FamilyControl by lazy {
        val me = { familyId }
        val devices = WatchedAdopted()
        val controllers = WatchedAdopted(AdoptedInMemory(listOfNotNull(familyController)))
        val labels = myDevices.labels.labels
        FamilyControl(
            devices = devices,
            phone = FamilyPhone(me, familyRelay, devices, labelOf = { labels.value.nameOf(it) }),
            pairing = FamilyPairing(me, familyRelay, devices),
            ends = FamilyEnds({ me().id }, devices, controllers, signedInDevices, deviceBook, myDevices.labels),
            here = {
                ControlledHere(controllers, kidLock.locked, applicationScope, labels) { onShown ->
                    FamilyTablet(
                        me,
                        familyRelay,
                        controllers,
                        ControlledDevice(ControlledQueue(playbackQueue, playbackController, applicationScope)),
                        android.os.SystemClock::elapsedRealtime,
                        onShown = onShown,
                    )
                }
            },
        )
    }

    override val trail: TrailNavigation by lazy {
        TrailNavigation(PlayTrail(), playbackQueue, CoroutineScope(SupervisorJob()))
    }

    override val askChats: com.dewijones92.totum.data.ask.AskChatStore =
        com.dewijones92.totum.data.ask.InMemoryAskChats()
    override val notForMe: com.dewijones92.totum.data.notforme.NotForMe = com.dewijones92.totum.data.notforme.NotForMe()
    override val moments: com.dewijones92.totum.data.moments.Moments = com.dewijones92.totum.data.moments.Moments()
    override val itemNotificationActions: com.dewijones92.totum.notifications.ItemNotificationActions by lazy {
        com.dewijones92.totum.notifications.ItemNotificationActions(
            playbackQueue,
            downloadChooser,
            moments,
            find = { emptyList() },
            momentLabel = { "Moment" },
            reply = {},
        )
    }
    override val askLatest: com.dewijones92.totum.ui.ask.AskLatest =
        com.dewijones92.totum.ui.ask.AskLatest({ emptyList() }, { null })

    /** Without a page to show it a message is lost here: there is no phone to make a toast on. */
    override val teller: com.dewijones92.totum.tell.Teller =
        com.dewijones92.totum.tell.Teller(applicationScope, toast = {})
    override val homeAhead: com.dewijones92.totum.downloads.home.HomeAhead by lazy {
        com.dewijones92.totum.downloads.home.HomeAhead(null, applicationScope)
    }
    override val homeDownloads: HomeDownloads by lazy {
        HomeDownloads(
            null,
            PhoneSide({ null }, { emptyList() }, { true }),
            downloadManager,
            operations,
            NoHomeNotices,
            MainScope(),
        )
    }
    override val downloadCancel: DownloadCancel by lazy {
        DownloadCancel(
            downloadManager,
            homeDownloads,
            applicationScope
        )
    }
    override val targets: com.dewijones92.totum.targets.TargetsRepository by lazy {
        com.dewijones92.totum.targets.TargetsRepository(
            targetsApi,
            { com.dewijones92.totum.data.targets.Requester("fake", "Fake phone") },
            com.dewijones92.totum.targets.InMemoryTargetColours(),
            applicationScope,
            operations,
            playLog = { item, on, atMs -> playHistoryStore.record(item, on, atMs) },
            known = com.dewijones92.totum.data.history.KnownItems.inHistory(playHistoryStore),
            words = targetWords,
            phonePicked = { nearbyDevices.giveUp("this phone was chosen") },
            elapsed = { android.os.SystemClock.elapsedRealtime() + laterMs },
            wakes = targetWakes,
        )
    }

    /** How much later it is for what is given up after a while. */
    @Volatile
    var laterMs = 0L
    val nearbyScanner: EmptyNearbyScanner = EmptyNearbyScanner()
    override val nearbyDevices: NearbyDeviceController by lazy {
        NearbyDeviceController(
            scanner = nearbyScanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playbackController,
            selectPhoneTarget = { targets.select(null) },
            playOnPhone = { playable -> playbackQueue.playNow(playable) },
            ports = DeviceSendPorts(
                starts = CastStarts(android.os.SystemClock::elapsedRealtime),
                operations = operations,
                connecting = { device -> "Connecting to $device" },
                settleHandOver = {},
                playsAskedFor = playbackQueue.playsAskedFor,
                homeDevicePicks = targets.devicePicks,
            ),
            scope = applicationScope,
            tvs = PairedTvsInMemory("this-phone", "This phone"),
        )
    }
    override val deviceMarks: com.dewijones92.totum.targets.DeviceMarks by lazy {
        com.dewijones92.totum.targets.DeviceMarks(
            targets,
            kotlinx.coroutines.flow.flowOf(null),
            playHistoryStore.observePlayedOn(),
            applicationScope
        )
    }
    override val sendToTarget: com.dewijones92.totum.targets.SendToTarget by lazy {
        com.dewijones92.totum.targets.SendToTarget(
            targets,
            playbackQueue,
            playbackController,
            operations,
            applicationScope
        )
    }
    override val keptArtistSongs: KeptArtistSongs = KeptArtistSongs(null)

    override val transcripts: TranscriptLoader = TranscriptLoader(
        fetcher = { com.dewijones92.totum.data.net.FetchResult.Failure("offline") },
    )

    override val newUploads: NewUploads by lazy {
        NewUploads(
            latest = { com.dewijones92.totum.uploads.UploadsLook.NotRead },
            queue = QueueForUploads(playbackQueue),
            inboxSources = { InboxSources(emptyList(), complete = true) },
            store = object : UploadsStore {
                private var state = UploadsState()
                override suspend fun load() = state
                override suspend fun save(state: UploadsState) {
                    this.state = state
                }
            },
        )
    }

    override val pinStore: PinStore = InMemoryPinStore()

    override val recentActions: RecentActions = RecentActions()
    override val activeModes: StateFlow<List<ActiveMode>> = MutableStateFlow(emptyList())
    override val queueStays: QueueStays = QueueStays(MutableStateFlow(null), {}, {})
    override val lastRuns: LastRuns = LastRuns(InMemoryLastRunStore())
    override val queueTidy: QueueTidy by lazy {
        QueueTidy(playbackQueue, playbackProgressStore, downloadManager, { emptySet() })
    }
    override val mobileData: MobileDataMeter by lazy {
        MobileDataMeter(InMemoryMobileDataStore(), applicationScope, { null }, { false }, { 0 })
    }
    override val exploreMode: ExploreMode = ExploreMode(
        initiallyOn = false,
        related = { null },
        peek = { false },
        nowPlaying = { null },
    )
    override val statsLog: StatsLog = StatsLog(null, applicationScope)
    override val playStats: com.dewijones92.totum.stats.PlayStatsRecorder by lazy {
        com.dewijones92.totum.stats.PlayStatsRecorder(
            controller = playbackController,
            targets = targets.targets,
            health = com.dewijones92.totum.data.network.NetworkHealth.ALWAYS_GOOD,
            log = statsLog,
            pictures = com.dewijones92.totum.stats.PlayedPictures(),
            scope = applicationScope,
        )
    }
    override val groupDownloads: GroupDownloads = GroupDownloads(null, applicationScope)
    override val labelBook: LabelBook by lazy { LabelBook(InMemoryItemLabelStore(), applicationScope) }
    override val voicesNotes: VoicesNotes by lazy { VoicesNotes(NotebookInMemory(VoicesNotebook())) }
    override val albumYears: AlbumYears by lazy { AlbumYears(musicCatalogue, applicationScope, null) }
    override val stars: Stars by lazy {
        Stars(localPlaylistStore) { id, title, liked -> musicFavourites.setSongLiked(id, title, liked) }
    }
    override val randomStarts: RandomStarts by lazy { RandomStarts(playbackProgressStore, null, applicationScope) }
    override val episodeDownloads: EpisodeDownloads by lazy { EpisodeDownloads(downloadManager, applicationScope) }
    override val audiobookSearchSource: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.empty()) }
    override val yoursSearchSource: SearchSource? = null
    override val bbcSearchSource: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.empty()) }
    override val audiobookTorrentSource: SearchSource? = null
    override val bookPlayer: BookPlayer by lazy {
        BookPlayer(
            podcastRepository,
            playbackQueue,
            { playbackProgressStore.observeStates().first() },
            operations,
            placementChooser,
        )
    }

    override val queueSkips: QueueSkips by lazy {
        QueueSkips(
            applicationScope,
            next = { count -> exploreMode.next() ?: playbackQueue.playNextInQueue(count) },
            previous = { playbackQueue.playPreviousInQueue() },
        )
    }

    override val pinPlayer: PinPlayer by lazy {
        PinPlayer(
            playbackQueue,
            musicCatalogue,
            youTubePlaylists,
            musicRadio,
            podcastRepository,
            playState = { PlayState.Unplayed },
            shuffleAll = shuffleAll,
            artistShuffle = artistShuffle(),
        )
    }

    override val listeningSwitcher: ListeningSwitcher by lazy {
        ListeningSwitcher(
            playbackQueue,
            playbackController,
            recentActions,
            { pinPlayer.play(it, "music toggle", ChosenWay.SWITCH) },
            applicationScope,
        )
    }

    override val homeScreenShortcuts: HomeScreenShortcuts? = null

    /**
     * Watching, so a preview shows the controls a video row has rather than a headphones glyph.
     *
     * A fixed answer on purpose: a preview has no network that could be metered.
     */
    override val listeningNow: Boolean = false

    /** Previews and tests always look "allowed", so the queue shows its normal state. */
    /** Previews and tests are "online" unless a case says otherwise. */
    val offlineNow = kotlinx.coroutines.flow.MutableStateFlow(false)

    override fun isOffline(): Boolean = offlineNow.value

    override val recentSearches: (scope: String) -> SearchHistoryStore = { scope ->
        scopedSearches.getOrPut(scope) { InMemorySearchHistoryStore() }
    }

    override val offlineChanges: kotlinx.coroutines.flow.Flow<Boolean> = offlineNow

    override fun autoDownloadAllowedNow(): Boolean = true

    override fun refreshExtractorEngine() = Unit

    override fun startQueueAutoDownload() = Unit

    override fun startDownloadNotifications() = Unit

    override fun installCrashReporting() = Unit

    override fun sendDiagnostics(
        note: String,
        screenshots: List<com.dewijones92.totum.diagnostics.EncodedScreenshot>,
        onDone: (com.dewijones92.totum.diagnostics.ReportFate) -> Unit,
    ) = onDone(com.dewijones92.totum.diagnostics.ReportFate.Sent)

    override val reportSubmitter: com.dewijones92.totum.diagnostics.ReportSubmitter =
        com.dewijones92.totum.diagnostics.ReportSubmitter(
            scope = applicationScope,
            send = this::sendDiagnostics,
        )

    override fun startWatchHistorySync() = Unit

    override fun refreshSubscriptions() = Unit

    override fun freeDownloadSpaceBytes(): Long? = null
    override val driveBackup: com.dewijones92.totum.backup.drive.DriveBackup by lazy {
        val folder = com.dewijones92.totum.backup.drive.LocalBackupFolder(
            java.io.File(System.getProperty("java.io.tmpdir"), "totum-fake-drive"),
        )
        com.dewijones92.totum.backup.drive.DriveBackup(
            backupService,
            com.dewijones92.totum.backup.drive.InMemoryBackupLocationStore(),
            open = { folder },
            phoneCopies = folder,
        )
    }
}

/** Sharing without a home server, as most installs have it. */
fun notSharedPlaylists(scope: CoroutineScope = CoroutineScope(SupervisorJob())): SharedPlaylists = SharedPlaylists(
    PlaylistSharing(
        own = InMemoryLocalPlaylistStore(),
        notes = InMemoryPlaylistNotes(),
        api = { null },
        on = MutableStateFlow(true),
        device = SharingDevice({ DeviceWord.PHONE }, emptySet(), {}),
    ),
    SharingMoments(MutableStateFlow(true), emptyFlow(), emptyFlow(), emptyFlow()),
    CopiesOfFiles(flowOf(PiKnowledge.NoPi), flowOf(emptyMap())),
    scope,
    offers = { _, _ -> },
)
