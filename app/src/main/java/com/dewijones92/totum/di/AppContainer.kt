package com.dewijones92.totum.di

import android.content.Context
import android.os.Process
import android.os.SystemClock
import androidx.core.os.LocaleListCompat
import com.dewijones92.totum.BuildConfig
import com.dewijones92.totum.R
import com.dewijones92.totum.SharedPages
import com.dewijones92.totum.account.SharedPrefsTokenStore
import com.dewijones92.totum.ai.AiFeatures
import com.dewijones92.totum.ai.FOR_YOU_PLAYLIST
import com.dewijones92.totum.ai.aiFeaturesOf
import com.dewijones92.totum.ai.homeAiJobs
import com.dewijones92.totum.audiobooks.BookPlayer
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.asBackupSettings
import com.dewijones92.totum.backup.drive.DriveBackup
import com.dewijones92.totum.backup.drive.driveBackupFor
import com.dewijones92.totum.backup.drive.startDriveBackups
import com.dewijones92.totum.backup.toBackup
import com.dewijones92.totum.bedtime.Bedtime
import com.dewijones92.totum.bedtime.SharedPrefsBedtimeStore
import com.dewijones92.totum.bedtime.withBedtime
import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.busy.BusyInterceptor
import com.dewijones92.totum.busy.BusyYtDlpEngine
import com.dewijones92.totum.cast.AndroidNearbyScanner
import com.dewijones92.totum.cast.CastTarget
import com.dewijones92.totum.cast.DeviceSendPorts
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.cast.RememberingScanner
import com.dewijones92.totum.cast.SharedPrefsAirPlayCredentialStore
import com.dewijones92.totum.cast.nearbySearchWanted
import com.dewijones92.totum.cast.settleCastHandOver
import com.dewijones92.totum.clock.ClockCodec
import com.dewijones92.totum.clock.ClockController
import com.dewijones92.totum.clock.clockController
import com.dewijones92.totum.clock.withClock
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.SafeXml
import com.dewijones92.totum.common.SharedGate
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.ThrottleLedger
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.dailyAlarmController
import com.dewijones92.totum.dailyalarms.hasOnlyUntouchedReadyMade
import com.dewijones92.totum.dailyalarms.restoredOnANewPhone
import com.dewijones92.totum.dailyalarms.withDailyAlarms
import com.dewijones92.totum.data.ask.AskChatStore
import com.dewijones92.totum.data.ask.AskCopies
import com.dewijones92.totum.data.ask.AskKind
import com.dewijones92.totum.data.ask.AskService
import com.dewijones92.totum.data.ask.FileAskChats
import com.dewijones92.totum.data.ask.HttpAskService
import com.dewijones92.totum.data.audiobook.ArchiveBookSearchSource
import com.dewijones92.totum.data.bbc.BbcProgrammes
import com.dewijones92.totum.data.bbc.BbcSearchSource
import com.dewijones92.totum.data.captions.CaptionWish
import com.dewijones92.totum.data.captions.PodcastCaptionOffers
import com.dewijones92.totum.data.captions.RoutedCaptionOffers
import com.dewijones92.totum.data.channel.ChannelLatestUploads
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.DefaultChannelRepository
import com.dewijones92.totum.data.channel.FileChannelCheckMemory
import com.dewijones92.totum.data.content.ContentRefresher
import com.dewijones92.totum.data.content.PodcastSubscriptionItemsSource
import com.dewijones92.totum.data.content.SeenItemsTracker
import com.dewijones92.totum.data.diagnostics.FileExitMarker
import com.dewijones92.totum.data.diagnostics.FileReportedCrashes
import com.dewijones92.totum.data.diagnostics.ProcessExits
import com.dewijones92.totum.data.download.CaptionsOfHomeCopies
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadedCaptions
import com.dewijones92.totum.data.download.HttpDownloadStrategy
import com.dewijones92.totum.data.download.LockingDownloadManager
import com.dewijones92.totum.data.download.SkipSegmentsOnDisk
import com.dewijones92.totum.data.download.phoneDownloadRoutes
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.ControlledDevice
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.family.FamilyPairing
import com.dewijones92.totum.data.family.FamilyPhone
import com.dewijones92.totum.data.family.FamilyRelayApi
import com.dewijones92.totum.data.family.FamilyRelayClient
import com.dewijones92.totum.data.family.FamilyTablet
import com.dewijones92.totum.data.family.FamilyTargets
import com.dewijones92.totum.data.family.nameOf
import com.dewijones92.totum.data.feed.FeedCache
import com.dewijones92.totum.data.group.ChannelSourceItems
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.data.group.PodcastSourceItems
import com.dewijones92.totum.data.group.RoutedSourceItems
import com.dewijones92.totum.data.group.SourceGroupStore
import com.dewijones92.totum.data.history.KnownItems
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.home.DeviceBookClient
import com.dewijones92.totum.data.home.DeviceTeller
import com.dewijones92.totum.data.home.FileLastHeard
import com.dewijones92.totum.data.home.FileOutbox
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobsClient
import com.dewijones92.totum.data.home.HomeSignIn
import com.dewijones92.totum.data.home.HomeSignInClient
import com.dewijones92.totum.data.home.JellyfinApi
import com.dewijones92.totum.data.home.JellyfinClient
import com.dewijones92.totum.data.home.SignedInDevicesClient
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.data.home.seriesRunOf
import com.dewijones92.totum.data.importexport.OpmlExporter
import com.dewijones92.totum.data.importexport.SubscriptionImportParser
import com.dewijones92.totum.data.inbox.FileNewFromPhones
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.inbox.PhoneInboxClient
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.NotebookOnDisk
import com.dewijones92.totum.data.labels.pages.PagesNotebook
import com.dewijones92.totum.data.labels.pages.PagesNotes
import com.dewijones92.totum.data.labels.pages.WatchPageReader
import com.dewijones92.totum.data.labels.voices.VoicesAsker
import com.dewijones92.totum.data.labels.voices.VoicesNotebook
import com.dewijones92.totum.data.labels.voices.VoicesNotes
import com.dewijones92.totum.data.labels.voices.soundWithoutASureAnswer
import com.dewijones92.totum.data.moments.FileMomentStore
import com.dewijones92.totum.data.moments.Moments
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.net.TimedCacheFetcher
import com.dewijones92.totum.data.network.JudgedNetworkHealth
import com.dewijones92.totum.data.network.LinkTrouble
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.data.network.linkLooksSoFar
import com.dewijones92.totum.data.notforme.FileNotForMeStore
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.data.phone.google.GooglePhotosConfig
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.shared.PlaylistSharing
import com.dewijones92.totum.data.playlist.shared.PlaylistSyncClient
import com.dewijones92.totum.data.playlist.shared.SharingDevice
import com.dewijones92.totum.data.podcast.DefaultPodcastRepository
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.subscribedSources
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.search.FallbackSearchSource
import com.dewijones92.totum.data.search.HomeHoldings
import com.dewijones92.totum.data.search.InnerTubeMusicAlbumSearchSource
import com.dewijones92.totum.data.search.InnerTubeMusicArtistSearchSource
import com.dewijones92.totum.data.search.InnerTubeMusicSearchSource
import com.dewijones92.totum.data.search.InnerTubeVideoSearchSource
import com.dewijones92.totum.data.search.ItunesPodcastSearchSource
import com.dewijones92.totum.data.search.SearchHistoryStore
import com.dewijones92.totum.data.search.SearchSource
import com.dewijones92.totum.data.search.TorrentSearchSource
import com.dewijones92.totum.data.search.YoursSearchSource
import com.dewijones92.totum.data.search.YtDlpVideoSearchSource
import com.dewijones92.totum.data.shuffle.WholeSource
import com.dewijones92.totum.data.source.ChannelCredits
import com.dewijones92.totum.data.source.DefaultSourceLocator
import com.dewijones92.totum.data.source.SourceLocator
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.data.torrent.Apibay
import com.dewijones92.totum.data.torrent.Cinemeta
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.data.torrent.HttpHomeTorrentServer
import com.dewijones92.totum.data.torrent.TorrentCategory
import com.dewijones92.totum.data.torrent.TorrentProgress
import com.dewijones92.totum.data.torrent.TorrentSidecarSubtitles
import com.dewijones92.totum.data.torrent.Torrentio
import com.dewijones92.totum.data.torrent.TorrentsSeen
import com.dewijones92.totum.data.torrent.hasAudioOnlyFetch
import com.dewijones92.totum.data.torrent.sendingTheHomeToken
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.GitHubLatestRelease
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.WhatsNewLists
import com.dewijones92.totum.data.update.leadsTo
import com.dewijones92.totum.data.words.FileWordsChoices
import com.dewijones92.totum.data.words.LrcLib
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.database.RoomAccountProgressOutbox
import com.dewijones92.totum.database.RoomChannelLatestStore
import com.dewijones92.totum.database.RoomDownloadStore
import com.dewijones92.totum.database.RoomFeedCache
import com.dewijones92.totum.database.RoomItemLabelStore
import com.dewijones92.totum.database.RoomLocalPlaylistStore
import com.dewijones92.totum.database.RoomPlayHistoryStore
import com.dewijones92.totum.database.RoomPlaybackProgressStore
import com.dewijones92.totum.database.RoomPlaylistNotes
import com.dewijones92.totum.database.RoomQueueStore
import com.dewijones92.totum.database.RoomReconciledAccountProgress
import com.dewijones92.totum.database.RoomSourceGroupStore
import com.dewijones92.totum.database.RoomSubscriptionStore
import com.dewijones92.totum.database.TotumDatabase
import com.dewijones92.totum.diagnostics.AccountReportValues
import com.dewijones92.totum.diagnostics.ActivitySnapshotter
import com.dewijones92.totum.diagnostics.AndroidBuildMemory
import com.dewijones92.totum.diagnostics.CrashReporter
import com.dewijones92.totum.diagnostics.DiagnosticSnapshot
import com.dewijones92.totum.diagnostics.DiagnosticsStore
import com.dewijones92.totum.diagnostics.DiagnosticsUploader
import com.dewijones92.totum.diagnostics.DrainTrigger
import com.dewijones92.totum.diagnostics.EncodedScreenshot
import com.dewijones92.totum.diagnostics.HomeReports
import com.dewijones92.totum.diagnostics.InstallId
import com.dewijones92.totum.diagnostics.NetworkReturnNudge
import com.dewijones92.totum.diagnostics.ReportFate
import com.dewijones92.totum.diagnostics.ReportSink
import com.dewijones92.totum.diagnostics.ReportSubmitter
import com.dewijones92.totum.diagnostics.StateBuildJournal
import com.dewijones92.totum.diagnostics.StateDumpSource
import com.dewijones92.totum.diagnostics.UploaderHomeReports
import com.dewijones92.totum.diagnostics.WorkManagerReportRetry
import com.dewijones92.totum.diagnostics.announceDeliveredReports
import com.dewijones92.totum.diagnostics.fate
import com.dewijones92.totum.diagnostics.featureDiagnostics
import com.dewijones92.totum.diagnostics.installAndroidLogSink
import com.dewijones92.totum.diagnostics.installFlightRecorder
import com.dewijones92.totum.diagnostics.knownHomeHosts
import com.dewijones92.totum.diagnostics.memoryNow
import com.dewijones92.totum.diagnostics.preferencesOf
import com.dewijones92.totum.diagnostics.readProcessExits
import com.dewijones92.totum.diagnostics.reportMessage
import com.dewijones92.totum.diagnostics.reportRedactorFor
import com.dewijones92.totum.diagnostics.reportSecrets
import com.dewijones92.totum.diagnostics.reportsOwedAState
import com.dewijones92.totum.diagnostics.runningOnAnEmulator
import com.dewijones92.totum.diagnostics.runningUnderInstrumentation
import com.dewijones92.totum.diagnostics.thisDevice
import com.dewijones92.totum.domain.AccountProgressOutbox
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlayerSpot
import com.dewijones92.totum.domain.ReconciledAccountProgress
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.artworkById
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.karaokeOrNull
import com.dewijones92.totum.domain.listening
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.titleIsKnown
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.downloads.DownloadCancel
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.downloads.EpisodeDownloads
import com.dewijones92.totum.downloads.PendingDownloadDeletes
import com.dewijones92.totum.downloads.PrefsDownloadLocks
import com.dewijones92.totum.downloads.PrefsPendingDeletes
import com.dewijones92.totum.downloads.freeSpaceForDownloads
import com.dewijones92.totum.downloads.home.DeletesAtHomeToo
import com.dewijones92.totum.downloads.home.HomeAhead
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.HomeMemory
import com.dewijones92.totum.downloads.home.HomeNotifications
import com.dewijones92.totum.downloads.home.Pacing
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.downloads.home.PrefsKeptAtHome
import com.dewijones92.totum.downloads.home.chosenForHome
import com.dewijones92.totum.downloads.home.sendHome
import com.dewijones92.totum.downloads.home.tellBigForItsSound
import com.dewijones92.totum.downloads.home.tellLargerThanAsked
import com.dewijones92.totum.downloads.observeStandings
import com.dewijones92.totum.durations.LengthBackfill
import com.dewijones92.totum.durations.lengthBackfillOf
import com.dewijones92.totum.durations.startLearningLengthsFromPlayback
import com.dewijones92.totum.exsurge.ExsurgeController
import com.dewijones92.totum.exsurge.ExsurgeLiveUpdate
import com.dewijones92.totum.exsurge.ExsurgeState
import com.dewijones92.totum.exsurge.TakeoverActivity
import com.dewijones92.totum.exsurge.exsurgeController
import com.dewijones92.totum.external.ExternalAppOpener
import com.dewijones92.totum.family.ControlledHere
import com.dewijones92.totum.family.ControlledQueue
import com.dewijones92.totum.family.FamilyControl
import com.dewijones92.totum.family.FamilyEnds
import com.dewijones92.totum.family.HeardSignOuts
import com.dewijones92.totum.family.PrefsAdopted
import com.dewijones92.totum.family.ToldFromAfar
import com.dewijones92.totum.family.WatchedAdopted
import com.dewijones92.totum.family.tellFromAfar
import com.dewijones92.totum.groups.FileGroupNewsStore
import com.dewijones92.totum.groups.GroupNews
import com.dewijones92.totum.groups.GroupNewsNotifier
import com.dewijones92.totum.groups.PublishDays
import com.dewijones92.totum.groups.diagnostics
import com.dewijones92.totum.homeserver.HomeServerSignIn
import com.dewijones92.totum.homeserver.MyDevices
import com.dewijones92.totum.homeserver.PrefsChosenName
import com.dewijones92.totum.homeserver.PrefsHomeSignInStore
import com.dewijones92.totum.homeserver.PrefsSeenSignIns
import com.dewijones92.totum.homeserver.PrivateDeviceWords
import com.dewijones92.totum.homeserver.SignInName
import com.dewijones92.totum.homeserver.deviceLabelsKeptOn
import com.dewijones92.totum.homeserver.factsOfThisDevice
import com.dewijones92.totum.homeserver.modelOfThisDevice
import com.dewijones92.totum.homeserver.nameGivenInAndroid
import com.dewijones92.totum.homeserver.withDeviceLabels
import com.dewijones92.totum.importexport.SubscriptionImporter
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.innertube.actions.HttpYouTubeActions
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.HttpYouTubeAuth
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.channel.HttpYouTubeChannel
import com.dewijones92.totum.innertube.channel.YouTubeChannel
import com.dewijones92.totum.innertube.comments.HttpYouTubeComments
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.innertube.feeds.HttpYouTubeFeeds
import com.dewijones92.totum.innertube.feeds.SeenProgress
import com.dewijones92.totum.innertube.feeds.YouTubeFeeds
import com.dewijones92.totum.innertube.history.HttpYouTubeWatchHistory
import com.dewijones92.totum.innertube.history.YouTubeWatchHistory
import com.dewijones92.totum.innertube.music.HttpYouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.HttpYouTubeMusicLibrary
import com.dewijones92.totum.innertube.music.HttpYouTubeMusicSearch
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.YouTubeMusicLibrary
import com.dewijones92.totum.innertube.player.HttpEmbedHostFlagsSource
import com.dewijones92.totum.innertube.player.HttpSignatureTimestampSource
import com.dewijones92.totum.innertube.player.HttpVisitorIdSource
import com.dewijones92.totum.innertube.player.HttpYouTubeChannelCredits
import com.dewijones92.totum.innertube.player.MemoisedNSolver
import com.dewijones92.totum.innertube.player.NSolver
import com.dewijones92.totum.innertube.player.SignatureSolver
import com.dewijones92.totum.innertube.playlists.HttpYouTubePlaylists
import com.dewijones92.totum.innertube.playlists.YouTubePlaylists
import com.dewijones92.totum.innertube.related.HttpYouTubeRelated
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.innertube.search.HttpYouTubeSearch
import com.dewijones92.totum.innertube.subscriptions.HttpYouTubeSubscriptions
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.SharedPrefsLastRunStore
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.PrefsKaraokeChoices
import com.dewijones92.totum.karaoke.SongVolumes
import com.dewijones92.totum.karaoke.page
import com.dewijones92.totum.karaoke.songTracksDir
import com.dewijones92.totum.karaoke.songVolumesFor
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.KidMode
import com.dewijones92.totum.kidlock.KidRules
import com.dewijones92.totum.kidlock.KidTv
import com.dewijones92.totum.kidlock.kidTvFor
import com.dewijones92.totum.kidlock.withKidTv
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.kidsCornerFor
import com.dewijones92.totum.kids.withKidsCorner
import com.dewijones92.totum.labels.ChargingRules
import com.dewijones92.totum.labels.LabelsWhileCharging
import com.dewijones92.totum.labels.SpokenWords
import com.dewijones92.totum.labels.WatchPages
import com.dewijones92.totum.labels.WhoTalksAtHome
import com.dewijones92.totum.labels.followQueue
import com.dewijones92.totum.labels.noteRefusals
import com.dewijones92.totum.live.LiveNoticeLabels
import com.dewijones92.totum.live.LiveNotifier
import com.dewijones92.totum.live.LiveRefresher
import com.dewijones92.totum.live.LiveStartWatcher
import com.dewijones92.totum.longones.LongOnes
import com.dewijones92.totum.longones.longOnesOf
import com.dewijones92.totum.mobiledata.MobileDataMeter
import com.dewijones92.totum.mobiledata.SharedPrefsMobileDataStore
import com.dewijones92.totum.mobiledata.reachedLimit
import com.dewijones92.totum.moments.withMoments
import com.dewijones92.totum.music.AccountFollows
import com.dewijones92.totum.music.AlbumYears
import com.dewijones92.totum.music.HeardSongs
import com.dewijones92.totum.music.KeptArtistSongs
import com.dewijones92.totum.music.MusicFavourites
import com.dewijones92.totum.music.MusicRadio
import com.dewijones92.totum.music.artistShuffle
import com.dewijones92.totum.music.discoverEngine
import com.dewijones92.totum.notforme.withNotForMe
import com.dewijones92.totum.notifications.DataSaverNotifier
import com.dewijones92.totum.notifications.DownloadNotifier
import com.dewijones92.totum.notifications.ItemNotificationActions
import com.dewijones92.totum.notifications.SharedPrefsSeenItemsTracker
import com.dewijones92.totum.notifications.YouTubeSubscriptionItemsSource
import com.dewijones92.totum.notifications.endWhatTheLastRunLeftGoing
import com.dewijones92.totum.notifications.findNotifiedItems
import com.dewijones92.totum.notifications.itemActionMessage
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.ownvoice.ownVoiceFor
import com.dewijones92.totum.phonemedia.PhoneMediaServices
import com.dewijones92.totum.phoneuse.AndroidPhoneUsePorts
import com.dewijones92.totum.phoneuse.PhoneUse
import com.dewijones92.totum.phoneuse.PhoneUseContext
import com.dewijones92.totum.phoneuse.SharedPrefsPhoneUseStore
import com.dewijones92.totum.phoneuse.withPhoneUse
import com.dewijones92.totum.pictures.PicturesOnThisPhone
import com.dewijones92.totum.pictures.picturesOnThisPhone
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.pins.PinPlayer
import com.dewijones92.totum.pins.PinStore
import com.dewijones92.totum.pins.RecentActions
import com.dewijones92.totum.pins.SharedPrefsPinStore
import com.dewijones92.totum.pins.SharedPrefsRecentActions
import com.dewijones92.totum.pins.withPins
import com.dewijones92.totum.pins.withRecent
import com.dewijones92.totum.playback.ActiveMode
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.ExploreMode
import com.dewijones92.totum.playback.HandPlayedProgressStore
import com.dewijones92.totum.playback.MeteredAudioSwitch
import com.dewijones92.totum.playback.NextUpPrefetcher
import com.dewijones92.totum.playback.OtherKindsOfSegmentsAtOnce
import com.dewijones92.totum.playback.PhoneFolders
import com.dewijones92.totum.playback.PlayRoutes
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.playback.PlaybackTee
import com.dewijones92.totum.playback.PlaybackVitals
import com.dewijones92.totum.playback.QueueStays
import com.dewijones92.totum.playback.SharedPrefsPlaybackSpeedStore
import com.dewijones92.totum.playback.SharedPrefsVolumeBoostStore
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.StallWatchdog
import com.dewijones92.totum.playback.StreamHold
import com.dewijones92.totum.playback.TvRefusals
import com.dewijones92.totum.playback.activeModesFor
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.PrefsPairedTvs
import com.dewijones92.totum.playback.cast.ScreenQueues
import com.dewijones92.totum.playback.cast.VideoHeightProbe
import com.dewijones92.totum.playback.cast.castTools
import com.dewijones92.totum.playback.dataSaverSound
import com.dewijones92.totum.playback.exploreModeFor
import com.dewijones92.totum.playback.followsByItself
import com.dewijones92.totum.playback.handOverFinishedDownloads
import com.dewijones92.totum.playback.playRelatedAfterQueue
import com.dewijones92.totum.playback.preloadableUrl
import com.dewijones92.totum.playback.queueStaysAfter
import com.dewijones92.totum.playback.startActiveModes
import com.dewijones92.totum.playback.startPlaybackContext
import com.dewijones92.totum.playback.startStreamRecovery
import com.dewijones92.totum.playback.withPlayerChoices
import com.dewijones92.totum.playlists.CopiesOfFiles
import com.dewijones92.totum.playlists.PlaylistsBeforeSharing
import com.dewijones92.totum.playlists.SharedPlaylists
import com.dewijones92.totum.playlists.SharingMoments
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.polite.PrefsVisitorIdStore
import com.dewijones92.totum.queue.BesideStream
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.queue.FetchWindow
import com.dewijones92.totum.queue.GroupDownloads
import com.dewijones92.totum.queue.ListeningSwitcher
import com.dewijones92.totum.queue.MetadataLookups
import com.dewijones92.totum.queue.PictureRule
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlayTrail
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.PrefsTrailStore
import com.dewijones92.totum.queue.QueueAutoDownloader
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.QueueSkips
import com.dewijones92.totum.queue.QueueTidy
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.queue.RepeatOneRule
import com.dewijones92.totum.queue.SavedRows
import com.dewijones92.totum.queue.TidyUndoStore
import com.dewijones92.totum.queue.TrailNavigation
import com.dewijones92.totum.queue.isSound
import com.dewijones92.totum.queue.keepTheQueuesPlace
import com.dewijones92.totum.queue.onlyOtherKindAhead
import com.dewijones92.totum.queue.passOverReason
import com.dewijones92.totum.queue.playFromTheTop
import com.dewijones92.totum.queue.repeatGroupAfter
import com.dewijones92.totum.queue.restore
import com.dewijones92.totum.queue.startSharedMetadataRepair
import com.dewijones92.totum.queue.streamHolds
import com.dewijones92.totum.recorder.RecorderChoiceStore
import com.dewijones92.totum.recorder.RecorderDiagnostics
import com.dewijones92.totum.recorder.withRecorderChoices
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.screens.PhoneIdentity
import com.dewijones92.totum.screens.PhoneNow
import com.dewijones92.totum.screens.PhoneScreenQueue
import com.dewijones92.totum.screens.ScreenAnnouncer
import com.dewijones92.totum.screens.ScreenReadiness
import com.dewijones92.totum.screens.ScreenRowSources
import com.dewijones92.totum.screens.startScreenReady
import com.dewijones92.totum.search.SharedPrefsSearchHistoryStore
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.NetworkConnectivity
import com.dewijones92.totum.settings.NetworkStatus
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.settings.SharedPrefsAppPreferences
import com.dewijones92.totum.settings.listeningIn
import com.dewijones92.totum.sharedPagesOf
import com.dewijones92.totum.shuffle.AppSourcePages
import com.dewijones92.totum.shuffle.ShuffleAll
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import com.dewijones92.totum.stars.Stars
import com.dewijones92.totum.stats.PlayStatsRecorder
import com.dewijones92.totum.stats.PlayedPictures
import com.dewijones92.totum.stats.StatsLog
import com.dewijones92.totum.targets.ContextTargetWords
import com.dewijones92.totum.targets.DeviceMarks
import com.dewijones92.totum.targets.DevicePlacesProgressStore
import com.dewijones92.totum.targets.HomeWifiPhoneFiles
import com.dewijones92.totum.targets.KaraokeOnDevices
import com.dewijones92.totum.targets.MovedWhilePaused
import com.dewijones92.totum.targets.PlacesFromDevices
import com.dewijones92.totum.targets.PlacesToSend
import com.dewijones92.totum.targets.PrefsPlayCursor
import com.dewijones92.totum.targets.PrefsPlayOn
import com.dewijones92.totum.targets.PrefsTargetColours
import com.dewijones92.totum.targets.RequesterIdentity
import com.dewijones92.totum.targets.SendToTarget
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.targets.castTo
import com.dewijones92.totum.targets.phoneNow
import com.dewijones92.totum.targets.queuePlayedOn
import com.dewijones92.totum.targets.startOnADevice
import com.dewijones92.totum.targets.tallestWhereItPlays
import com.dewijones92.totum.targets.wake.ContextWakeWords
import com.dewijones92.totum.targets.wake.WakeGate
import com.dewijones92.totum.targets.wake.Wakes
import com.dewijones92.totum.targets.wake.WayBack
import com.dewijones92.totum.targets.wake.WorkManagerLaterLook
import com.dewijones92.totum.targets.withPlayOn
import com.dewijones92.totum.targets.withTargetColours
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.treat.Treat
import com.dewijones92.totum.treat.treatFor
import com.dewijones92.totum.treat.withTreat
import com.dewijones92.totum.trip.TripMode
import com.dewijones92.totum.trip.tripModeFor
import com.dewijones92.totum.ui.ask.AskLatest
import com.dewijones92.totum.ui.ask.AskStatePorts
import com.dewijones92.totum.ui.ask.AskStateSource
import com.dewijones92.totum.ui.ask.PASSED_OVER_STATS
import com.dewijones92.totum.ui.common.ChannelChooser
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.common.KeptTally
import com.dewijones92.totum.ui.common.formatClock
import com.dewijones92.totum.ui.player.GestureLock
import com.dewijones92.totum.ui.player.sharedPrefsGestureLockStore
import com.dewijones92.totum.ui.queue.OrderPicksOfQueues
import com.dewijones92.totum.ui.settings.signedInToHome
import com.dewijones92.totum.update.AppUpdateInstaller
import com.dewijones92.totum.update.BrowserCompanionAsset
import com.dewijones92.totum.update.CompanionAssetPrompts
import com.dewijones92.totum.update.PrefsCompanionAssetPromptStore
import com.dewijones92.totum.update.PrefsLastSeenVersion
import com.dewijones92.totum.update.WhatsNew
import com.dewijones92.totum.uploads.LatestUploads
import com.dewijones92.totum.uploads.NewUploads
import com.dewijones92.totum.uploads.newUploadsOf
import com.dewijones92.totum.video.AccountChannel
import com.dewijones92.totum.video.AccountPlaybackProgressStore
import com.dewijones92.totum.video.AccountReadsWhileShown
import com.dewijones92.totum.video.AccountResumePositions
import com.dewijones92.totum.video.AccountSubscriptions
import com.dewijones92.totum.video.AndroidSabrRoute
import com.dewijones92.totum.video.CaptionsBeside
import com.dewijones92.totum.video.CastAwareCodecSupport
import com.dewijones92.totum.video.ChannelAccountProgress
import com.dewijones92.totum.video.EmbeddedPlayer
import com.dewijones92.totum.video.FileLiveStatesStore
import com.dewijones92.totum.video.FileLookupStore
import com.dewijones92.totum.video.InnerTubePlayerStreams
import com.dewijones92.totum.video.JellyfinResumeStore
import com.dewijones92.totum.video.LinkNow
import com.dewijones92.totum.video.LinkStallStepper
import com.dewijones92.totum.video.LiveStates
import com.dewijones92.totum.video.LiveStreamManifest
import com.dewijones92.totum.video.PictureLimit
import com.dewijones92.totum.video.PictureStallStepper
import com.dewijones92.totum.video.PlatformVideoCodecSupport
import com.dewijones92.totum.video.PlayedByHandReporter
import com.dewijones92.totum.video.PlayedStateRepair
import com.dewijones92.totum.video.ProgressOutboxDrain
import com.dewijones92.totum.video.ReadyAhead
import com.dewijones92.totum.video.ResolveHandOver
import com.dewijones92.totum.video.RowPlayStates
import com.dewijones92.totum.video.SharedPrefsDecodeLimits
import com.dewijones92.totum.video.SignedInTvPlayer
import com.dewijones92.totum.video.StreamChoices
import com.dewijones92.totum.video.StreamStatus
import com.dewijones92.totum.video.UnsentPositions
import com.dewijones92.totum.video.VideoCaptionOffers
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.video.WatchHistorySync
import com.dewijones92.totum.video.bestHeight
import com.dewijones92.totum.video.decodesAtAll
import com.dewijones92.totum.video.decodesTenBitHevc
import com.dewijones92.totum.video.limitOn
import com.dewijones92.totum.video.solvingChallenges
import com.dewijones92.totum.video.videoAndPodcastDownloads
import com.dewijones92.totum.workapps.SharedPrefsWorkAppsStore
import com.dewijones92.totum.workapps.WorkAppsNotifier
import com.dewijones92.totum.workapps.WorkAppsQuiet
import com.dewijones92.totum.workapps.withWorkApps
import com.dewijones92.totum.ytdlp.InteractiveFirstEngine
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.chaquopy.ChaquopyYtDlpEngine
import com.dewijones92.totum.ytdlp.chaquopy.YtDlpUpdater
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

/** The app's dependency graph. Manual DI: construction is code, errors are compile-time. */
interface AppContainer {
    /**
     * For work that must outlive the screen that started it.
     *
     * Starting playback is the case that matters: a tap kicks off an extraction that takes
     * a second or two, and a composition-bound scope dies the moment the user changes tabs,
     * cancelling it silently. A real report caught exactly that — extraction completed, the
     * user switched tab 1.7s later, and nothing ever played.
     */
    val applicationScope: CoroutineScope

    /** The one way to tell something in passing, whether or not a page is open. */
    val teller: Teller

    /**
     * Whether we are LISTENING right now, resolving [PlaybackMode.AUTO] against the network.
     *
     * On the interface because the UI needs the SAME answer playback uses. It did not have it: rows
     * hand-rolled `mode == AUDIO`, which is false on AUTO however metered the connection — and AUTO is
     * the default. So on mobile data the app played audio while every row offered "Listen only" and
     * never offered the picture back. See [listeningIn].
     */
    val listeningNow: Boolean

    val podcastRepository: PodcastRepository
    val channelRepository: ChannelRepository
    val ytDlpEngine: YtDlpEngine
    val playbackController: PlaybackController
    val chosenSpeed: StateFlow<Float>
    val podcastSearchSource: SearchSource
    val videoSearchSource: SearchSource

    /** YouTube Music songs — the same seam, a different catalogue. */
    val musicSearchSource: SearchSource

    /**
     * Torrents from the home server, or null when it has not been configured.
     *
     * Null rather than a source that always fails, so the UI can leave the whole thing out
     * instead of showing an error for a feature nobody has set up.
     */
    val torrentSearchSource: SearchSource?
    val askService: AskService?
    val aiFeatures: AiFeatures
    val homeDownloads: HomeDownloads
    val downloadCancel: DownloadCancel
    val targets: TargetsRepository
    val nearbyDevices: NearbyDeviceController
    val deviceMarks: DeviceMarks
    val sendToTarget: SendToTarget
    val jellyfin: JellyfinApi?
    val karaoke: Karaoke
    val songWords: SongWordsFinder
    val songVolumes: SongVolumes
    val phoneMedia: PhoneMediaServices
    val trail: TrailNavigation
    val askCopies: AskCopies
    val askStateSource: AskStateSource?

    /** Adds a torrent to the home server and turns it into queue items; null when unconfigured. */
    val homeTorrentServer: HomeTorrentServer?

    /** Signs this phone in to the home server. */
    val homeServerSignIn: HomeServerSignIn

    /** What this device is called there. */
    val signInName: SignInName

    /** Every device signed in to the home server, and what is known about each. */
    val myDevices: MyDevices

    /** One signed-in device controlling another: this one's side of it, whichever that is. */
    val family: FamilyControl
    val torrentSubtitles: TorrentSidecarSubtitles?
    val torrentsSeen: TorrentsSeen?

    /** Whether automatic downloads may run on the current connection — see the implementation. */
    fun autoDownloadAllowedNow(): Boolean

    /** The free space and the floor while automatic downloads are on and held for want of room; null otherwise. */
    val autoDownloadsPausedForRoom: StateFlow<DownloadRoom?>

    /** Whether there is no usable network — what makes a non-downloaded queue row unplayable. */
    fun isOffline(): Boolean

    val offlineChanges: Flow<Boolean>

    /** How good the connection is right now: the one answer to "is the network ok / metered / weak". */
    val networkHealth: NetworkHealth get() = NetworkHealth.ALWAYS_GOOD

    /** Recent search queries, offered again in the search screen's idle state. */
    val searchHistoryStore: SearchHistoryStore
    val recentSearches: (scope: String) -> SearchHistoryStore
    val skipSegmentSource: SkipSegmentSource
    val downloadManager: DownloadManager
    val lockingDownloads: LockingDownloadManager
    val pendingDownloadDeletes: PendingDownloadDeletes? get() = null
    val kidLock: KidLock
    val gestureLock: GestureLock
    val folds: Folds
    val kidTv: KidTv? get() = null
    val kidsCorner: KidsCorner
    val ownVoice: OwnVoice
    val treat: Treat? get() = null
    val tripMode: TripMode? get() = null
    val longOnes: LongOnes? get() = null
    val phoneInbox: PhoneInboxHub? get() = null
    val lengthBackfill: LengthBackfill? get() = null
    val pictures: PicturesOnThisPhone? get() = null
    val downloadChooser: DownloadChooser
    val collectionDownloads: CollectionDownloads
    val placementChooser: PlacementChooser

    /** The numbers of "Put in order", which outlive the queue's page. */
    val orderPicks: OrderPicksOfQueues
    val channelChooser: ChannelChooser

    /** Full backup / restore of everything that is not re-downloadable. */
    val backupService: BackupService

    val driveBackup: DriveBackup

    /** Free space where downloads live; null when it cannot be read. */
    fun freeDownloadSpaceBytes(): Long?
    val videoResolver: VideoResolver
    val liveStates: LiveStates
    val liveRefresher: LiveRefresher
    val videoPlaybackLauncher: VideoPlaybackLauncher

    /** Named groups of sources, read as one merged feed. */
    /** Last-known feed contents, so the Videos tab opens with something on it. */
    val feedCache: FeedCache

    val channelLatestUploads: ChannelLatestUploads

    val sourceGroupStore: SourceGroupStore
    val groupNews: GroupNews

    /** Reads a group's members as one newest-first feed, across both pillars. */
    val groupFeed: GroupFeed

    /** Sleep timer that pauses playback after a chosen delay. */
    val sleepTimer: SleepTimer
    val bedtime: Bedtime

    val exsurge: ExsurgeController
    val dailyAlarms: DailyAlarmController
    val clock: ClockController
    val workApps: WorkAppsQuiet
    val phoneUse: PhoneUse

    /** The unified up-next queue (what plays after the current item), both pillars. */
    val playbackQueue: PlaybackQueue
    val readyAhead: ReadyAhead

    /** Persists the queue so it survives a restart. */
    val queueStore: QueueStore

    /**
     * Starts fetching the audio of everything in the queue (honouring the
     * auto-download settings), so the queue is listenable offline.
     */
    fun startQueueAutoDownload()

    /** Starts reporting download progress, completions and failures in the shade. */
    fun startDownloadNotifications()

    /**
     * Installs the crash handler and sends any reports left by a previous run. Called
     * first at startup so a failure during the rest of it is still reported.
     */
    fun installCrashReporting()

    /**
     * Captures the app's current state and event trail and sends it, with no crash
     * involved — for "this behaved wrongly", which is how most bugs actually present.
     */
    fun sendDiagnostics(
        note: String,
        screenshots: List<EncodedScreenshot> = emptyList(),
        onDone: (ReportFate) -> Unit = {},
    )

    val reportSubmitter: ReportSubmitter

    val homeReports: HomeReports

    /** User-curated local playlists, mixing podcasts and videos. */
    val localPlaylistStore: LocalPlaylistStore

    /** The same playlists on every device signed in to the Pi (ADR 296). */
    val sharedPlaylists: SharedPlaylists

    /** Recently-played items across both pillars. */
    val playHistoryStore: PlayHistoryStore

    /** Finds the source (channel / feed) a media row came from, for "go to channel". */
    val sourceLocator: SourceLocator

    /**
     * Resume positions and played/unplayed state. Exposed so every list can label its
     * rows from one source, rather than each screen carrying its own copy.
     */
    val playbackProgressStore: PlaybackProgressStore

    /** Marks items played or unplayed by hand; unplayed also stops the account's position winning them back. */
    val progressByHand: PlaybackProgressStore get() = playbackProgressStore

    /** Account-scoped figures already acted on; the account screen clears them on sign-out. */
    val reconciledAccountProgress: ReconciledAccountProgress

    /**
     * What every ROW shows: this device's play state merged with the account's watched position,
     * by the same rule resuming uses. A video half-watched on the website shows half-watched here.
     */
    val rowPlayStates: Flow<Map<MediaItemId, PlayState>>

    /** User settings (per-network default quality, …). */
    val appPreferences: AppPreferences

    /** The signed-in account's subscribed channels, read live (no local copy). */
    val accountSubscriptions: AccountSubscriptions

    val sourceArtwork: Flow<Map<SourceId, HttpUrl>>
        get() = subscribedSources(podcastRepository, accountSubscriptions.channels).map { it.artworkById() }

    /** The signed-in YouTube account seam (device-code login, token upkeep). */
    val youTubeAccount: YouTubeAccount

    /** The signed-in account's video feeds (home, subs, watch later, history). */
    val youTubeFeeds: YouTubeFeeds

    /** A video's comments (public; no sign-in needed). */
    val youTubeComments: YouTubeComments

    /** A video's related / "up next" list (public; no sign-in needed). */
    val youTubeRelated: YouTubeRelated

    /** A channel's public tabs — Videos / Shorts / Playlists (no sign-in needed). */
    val youTubeChannel: YouTubeChannel

    /** Authenticated write actions (like, subscribe, comment). */
    val youTubeActions: YouTubeActions

    val youTubePlaylists: YouTubePlaylists

    val musicCatalogue: YouTubeMusicCatalogue

    val musicLibrary: YouTubeMusicLibrary

    val musicFavourites: MusicFavourites
    val stars: Stars

    val musicRadio: MusicRadio

    val pinStore: PinStore

    val pinPlayer: PinPlayer
    val listeningSwitcher: ListeningSwitcher

    val homeScreenShortcuts: HomeScreenShortcuts?

    val musicAlbumSearchSource: SearchSource

    val musicArtistSearchSource: SearchSource

    /** Seen-state for the in-app bell (new since the user last opened the list). */
    val bellSeenTracker: SeenItemsTracker

    /** Finds new content across both pillars for the background notifications. */
    val contentRefresher: ContentRefresher

    /** Imports subscriptions from other apps (OPML / NewPipe / Takeout) and exports them as OPML. */
    val subscriptionImporter: SubscriptionImporter

    /**
     * Kick off background upkeep on app start (currently: fetch the latest
     * yt-dlp so YouTube-breaking changes get fixed without an app update).
     * Safe to call on every launch; never blocks and never touches Python.
     */
    fun refreshExtractorEngine()

    /**
     * Start mirroring video watch-progress to YouTube's servers as playback
     * advances (History + cross-device resume). No-ops while signed out.
     *
     * Also starts the account-side values a diagnostics report reads, which have to be in memory
     * before one is captured — and one of which decides where a finished item resumes, so this is
     * called unconditionally at app start rather than when an account appears.
     */
    fun startWatchHistorySync()

    /**
     * Load the signed-in account's subscribed channels into [accountSubscriptions]
     * (read live, never copied). Runs in the background on launch; no-ops while
     * signed out.
     */
    fun refreshSubscriptions()

    val appUpdate: AppUpdateCheck

    val appInstaller: AppUpdateInstaller?

    val browser: BrowserApp?

    val companionAssetPrompts: CompanionAssetPrompts

    val whatsNew: WhatsNew?

    val polite: Politeness

    val shuffleAll: ShuffleAll
    val operations: Operations
    val sharedPages: SharedPages
    val keptArtistSongs: KeptArtistSongs

    val newUploads: NewUploads

    val transcripts: TranscriptLoader

    val recentActions: RecentActions
    val exploreMode: ExploreMode
    val activeModes: StateFlow<List<ActiveMode>>
    val queueStays: QueueStays
    val lastRuns: LastRuns
    val queueTidy: QueueTidy
    val mobileData: MobileDataMeter
    val queueSkips: QueueSkips
    val episodeDownloads: EpisodeDownloads
    val audiobookSearchSource: SearchSource
    val yoursSearchSource: SearchSource?

    val bbcSearchSource: SearchSource
    val audiobookTorrentSource: SearchSource?
    val bookPlayer: BookPlayer
    val statsLog: StatsLog
    val playStats: PlayStatsRecorder
    val groupDownloads: GroupDownloads
    val homeAhead: HomeAhead
    val askLatest: AskLatest
    val askChats: AskChatStore
    val notForMe: NotForMe
    val moments: Moments
    val itemNotificationActions: ItemNotificationActions
    val randomStarts: RandomStarts
    val albumYears: AlbumYears
    val labelBook: LabelBook
    val voicesNotes: VoicesNotes
    val labelsWhileCharging: LabelsWhileCharging? get() = null
}

// The count is the app's whole integration surface — every start*/install* entry point the
// Application calls, plus the few private wire-ups they need. Splitting it would scatter the
// one place the graph is built, which is the point of the class.
@Suppress("TooManyFunctions", "LargeClass")
class DefaultAppContainer(
    private val context: Context,
    private val screenShown: StateFlow<Boolean>,
) : AppContainer {

    /**
     * The client for long transfers, WITHOUT the busy interceptor.
     *
     * A podcast download runs for minutes on this stack, and a global indicator lit for the
     * whole of it would say nothing — the bar exists to tell working from idle. Downloads
     * have their own progress row and notification instead.
     */
    override val polite: Politeness = Politeness().also { SharedGate.use(it.gate) }

    private val transferClient: OkHttpClient = polite.gated(OkHttpClient.Builder())
        .sendingTheHomeToken()
        .connectTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * Everything interactive. One interceptor here is what makes the global loading bar
     * work for InnerTube, podcast feeds, SponsorBlock and the iTunes directory at once,
     * with no screen having to remember to report itself.
     */
    private val httpClient: OkHttpClient = transferClient.newBuilder()
        .addInterceptor(BusyInterceptor())
        .build()

    private val database: TotumDatabase = TotumDatabase.build(context)

    override val podcastRepository: PodcastRepository by lazy {
        DefaultPodcastRepository(
            fetcher = textFetcher,
            store = RoomSubscriptionStore(database.podcastDao(), RoomSubscriptionStore.SourceType.PODCAST),
            onWords = { labelBook.read(it, "a feed") },
        )
    }

    override val labelBook: LabelBook by lazy {
        LabelBook(RoomItemLabelStore(database.itemLabelDao()), applicationScope)
    }

    override val voicesNotes: VoicesNotes by lazy {
        val file = File(context.filesDir, "who-talks-asked.json")
        VoicesNotes(NotebookOnDisk(file, VoicesNotebook.serializer(), VoicesNotebook()))
    }

    private val voicesAsker: VoicesAsker by lazy {
        val sources = WhoTalksAtHome(
            words = SpokenWords(transcripts, { videoResolver }, downloadedCaptions::tracksFor),
            settings = { appPreferences.settings.value },
            sponsorBlock = sponsorBlock::lookup,
            jobs = { homeAiJobs(this, httpClient) },
            link = networkHealth::now,
        )
        VoicesAsker(voicesNotes, labelBook, sources)
    }

    private val pagesNotes: PagesNotes by lazy {
        val file = File(context.filesDir, "watch-pages-read.json")
        PagesNotes(NotebookOnDisk(file, PagesNotebook.serializer(), PagesNotebook()))
    }

    /** The words of one video that was looked up anyway, so that its page is not read a second time for them. */
    private suspend fun learnWords(item: MediaItem, via: String) {
        labelBook.read(item, via)
        if (!item.description.isNullOrBlank()) pagesNotes.readAnyway(item.id)
    }

    override val labelsWhileCharging: LabelsWhileCharging by lazy {
        val rules = ChargingRules(
            switchedOn = { appPreferences.settings.value.labelsWhileCharging },
            inUse = { screenShown.value || playbackController.state.value?.isPlaying == true },
            metered = { networkHealth.now().metered },
        )
        val refused = voicesNotes::restsFromYouTube
        val sources = WatchPages(youTubeRelated, lengthBackfill::lengthOf, rules, refused) { learned ->
            withContext(Dispatchers.Main) {
                playbackQueue.adoptFacts(learned)
                downloadManager.learnFacts(learned)
            }
        }
        LabelsWhileCharging(
            WatchPageReader(pagesNotes, labelBook, sources),
            voicesAsker,
            labelBook,
            playbackQueue.state,
            rules,
        )
    }

    override val channelRepository: ChannelRepository by lazy {
        DefaultChannelRepository(engine = ytDlpEngine)
    }

    // Shared between the engine (activates a cached rescue wheel) and the updater
    // (downloads into it), so a rescue yt-dlp takes effect next start.
    private val ytDlpUpdateDir = File(context.filesDir, "ytdlp-update")

    private val chaquopyEngine by lazy {
        ChaquopyYtDlpEngine(
            context,
            dispatcher = ENGINE_THREADS,
            updateCacheDir = ytDlpUpdateDir,
        )
    }

    private val watchedEngine: YtDlpEngine by lazy {
        ytDlpUpdater.watching(
            chaquopyEngine,
            rescueInUse = { chaquopyEngine.activeRescueVersion },
            onWanted = { applicationScope.launch { ytDlpUpdater.fetchRescueIfWanted() } },
        )
    }

    override val ytDlpEngine: YtDlpEngine by lazy { politeEngine(watchedEngine, polite) }

    private val ytDlpUpdater by lazy { YtDlpUpdater(httpClient, ytDlpUpdateDir) }

    override fun refreshExtractorEngine() {
        applicationScope.launch {
            ytDlpUpdater.fetchRescueIfWanted()
            delay(RESCUE_SELF_CHECK_DELAY_MS)
            ytDlpUpdater.proveRescue(ytDlpEngine::extract) { chaquopyEngine.activeRescueVersion }
        }
    }

    override val shuffleAll: ShuffleAll by lazy { shuffleAllOf(this) }
    override val operations: Operations = Operations()
    override val sharedPages: SharedPages by lazy { sharedPagesOf(this) }
    override val liveStates: LiveStates =
        LiveStates(store = FileLiveStatesStore(File(context.filesDir, "live-states.json")))
    override val liveRefresher: LiveRefresher by lazy {
        LiveRefresher(
            applicationScope,
            liveStates,
            queued = { playbackQueue.state.value.entries.map { it.item.item } },
            check = videoResolver::liveCheck,
            onLearned = { item ->
                playbackQueue.adoptFacts(item)
                downloadManager.learnFacts(item)
            },
        )
    }
    override val keptArtistSongs: KeptArtistSongs by lazy { KeptArtistSongs(File(context.filesDir, "artist-songs")) }

    override val transcripts: TranscriptLoader by lazy { TranscriptLoader(textFetcher) }

    override val newUploads: NewUploads by lazy {
        newUploadsOf(this, latestUploads, File(context.filesDir, "new_uploads.json"))
    }

    internal val shufflePages by lazy { AppSourcePages(youTubeChannel, channelRepository, podcastRepository) }

    private val releaseSource: ReleaseSource by lazy {
        GitHubLatestRelease(OkHttpTextFetcher(transferClient), leadsTo = leadsTo(transferClient))
    }

    override val appUpdate: AppUpdateCheck by lazy { AppUpdateCheck(BuildConfig.VERSION_NAME, releaseSource) }

    override val appInstaller: AppUpdateInstaller by lazy {
        AppUpdateInstaller(context, transferClient, operations, applicationScope, appUpdate)
    }

    override val browser: BrowserApp? by lazy {
        BrowserApp.forThisChip(context, transferClient, operations, applicationScope)
    }

    override val companionAssetPrompts: CompanionAssetPrompts by lazy {
        CompanionAssetPrompts(
            assets = listOfNotNull(browser?.let(::BrowserCompanionAsset)),
            store = PrefsCompanionAssetPromptStore(context),
            checkOnLaunch = !runningUnderInstrumentation(),
        )
    }

    override val whatsNew: WhatsNew by lazy {
        val lists = WhatsNewLists(OkHttpTextFetcher(transferClient), File(context.filesDir, "whats-new.json"))
        WhatsNew(BuildConfig.VERSION_NAME, releaseSource, lists, PrefsLastSeenVersion(context)) {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        }
    }

    override val applicationScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main +
            CoroutineExceptionHandler { _, error ->
                Diag.warn("app", "dewidebug an application-scope coroutine failed; the app carries on", error)
            },
    )

    override val teller: Teller = Teller.onThePhone(context, applicationScope)

    override val playbackProgressStore: PlaybackProgressStore by lazy {
        RoomPlaybackProgressStore(database.playbackProgressDao())
    }

    /**
     * The local store, plus YouTube's opinion about where a video was left.
     *
     * A decorator rather than a second lookup at the call site: `Media3PlaybackController` asks one
     * thing where an item resumes, and that stays true. Podcasts fall straight through — YouTube has
     * no position for them, so the rule returns the local answer untouched.
     */
    /** The one reading of "auto-play next", shared by end-of-item advance, the stall watchdog and recovery. */
    private val autoPlayNextEnabled: () -> Boolean = { appPreferences.settings.value.autoPlayNext }

    private fun repeatNow(): RepeatMode = KidRules.repeat(
        kidLock.playsForKids.value,
        playbackQueue.state.value.current?.group?.id,
        appPreferences.settings.value.repeatMode,
    )

    /** What YouTube has already told this device, so a frozen number cannot keep winning. */
    override val reconciledAccountProgress: ReconciledAccountProgress by lazy {
        RoomReconciledAccountProgress(database.reconciledAccountProgressDao())
    }

    private val accountResumePositions: AccountResumePositions by lazy {
        AccountResumePositions(
            local = playbackProgressStore::playState,
            // A RECORD, not a position reached: the floor must not drop it, and it must not
            // touch whether the item is finished — which is this device's own knowledge.
            adopt = { id, position, duration ->
                playbackProgressStore.save(id, position, duration, Chosen.AS_A_RECORD)
            },
            history = youTubeWatchHistory,
            scope = applicationScope,
            reconciled = reconciledAccountProgress,
            // Known before asking, so an offline play never even starts the read that used to hang it.
            offline = ::isOffline,
            seen = SeenProgress.positions,
            resetsToSend = {
                accountProgressOutbox.pending().filter { it.positionMs == 0L && !it.finished }
                    .mapTo(mutableSetOf()) { it.itemId }
            },
        )
    }

    private val accountProgressStore: DevicePlacesProgressStore by lazy {
        DevicePlacesProgressStore(jellyfinResumeStore) { placesFromDevices }
    }

    private val placesFromDevices: PlacesFromDevices by lazy {
        PlacesFromDevices.saved(
            context,
            appPreferences.settings.value.homeServerBase,
            playbackProgressStore,
            inThePlayer = { playbackController.state.value?.itemId?.value },
            playing = { playbackController.state.value?.takeIf { it.wantsToPlay && !it.hasEnded }?.itemId?.value },
            linedUp = { playbackController.armedNext?.value },
            movedWhilePaused = { id, atMs -> movedWhilePaused.isMoved(id, atMs) },
        )
    }

    private val movedWhilePaused by lazy { MovedWhilePaused(playbackController.state) }

    private val jellyfinResumeStore: JellyfinResumeStore by lazy {
        JellyfinResumeStore(
            inner = AccountPlaybackProgressStore(playbackProgressStore, accountResumePositions, playedByHand),
            api = { jellyfin },
            offline = ::isOffline,
            scope = applicationScope,
            unsent = UnsentPositions.saved(context),
            signIn = { appPreferences.settings.value.homeServerToken },
        )
    }

    private val playedByHand: PlayedByHandReporter by lazy {
        PlayedByHandReporter(
            outbox = accountProgressOutbox,
            drain = progressOutboxDrain,
            durationOf = { id ->
                playbackProgressStore.durationMs(id) ?: accountResumePositions.knownDurationMs(id)
            },
            accountHolds = accountResumePositions::knows,
            held = ::reportsHeld,
        )
    }

    private val playedStateRepair: PlayedStateRepair by lazy {
        PlayedStateRepair(
            watched = accountResumePositions.watched,
            states = { localPlayStatesNow.value },
            outbox = accountProgressOutbox,
            drain = progressOutboxDrain,
            reconciled = reconciledAccountProgress,
            scope = applicationScope,
            held = ::reportsHeld,
            settleResets = accountResumePositions::settleResets,
        )
    }

    private fun reportsHeld(): Boolean =
        context.getSharedPreferences(TEST_HOLDS_PREFS, Context.MODE_PRIVATE).getBoolean(HOLD_YOUTUBE_REPORTS, false)

    override val progressByHand: PlaybackProgressStore by lazy {
        HandPlayedProgressStore(
            inner = randomStarts,
            resetPlayer = { playbackController.resetToStart(it) },
            resetTargets = { targets.resetToStart(it) },
        )
    }

    // Resumes and deliberate seeks are account-aware. `playState` deliberately delegates to the
    // raw store — it answers "what does THIS DEVICE know", which is the question the account
    // rule is built on rather than an answer it should already contain.
    override val randomStarts: RandomStarts by lazy {
        RandomStarts.saved(
            accountProgressStore,
            context,
            applicationScope,
            startsHere = { placesFromDevices.starts.startsElsewhere(it) },
        )
    }

    private val sharedPlayStates: RowPlayStates by lazy {
        RowPlayStates(
            savedHere = playbackProgressStore.observeStates(),
            watched = accountResumePositions.watched,
            // The same third input the tap gets, or a bar would still show the stale account
            // position for an item whose rewind the tap now honours.
            reconciled = reconciledAccountProgress.observeReconciled(),
            scope = applicationScope,
        )
    }

    override val rowPlayStates: Flow<Map<MediaItemId, PlayState>> get() = sharedPlayStates.rows

    private val playbackSpeedStore by lazy { SharedPrefsPlaybackSpeedStore(context) }
    private val volumeBoostStore by lazy { SharedPrefsVolumeBoostStore(context) }

    override val chosenSpeed: StateFlow<Float> get() = playbackSpeedStore.chosen

    override val playbackController: PlaybackController by lazy {
        playbackControllerOf(this, context, playbackSpeedStore, volumeBoostStore)
    }

    private val textFetcher: HttpTextFetcher by lazy {
        TimedCacheFetcher(
            OkHttpTextFetcher(httpClient),
            label = "bbc",
            ttlMs = BBC_CACHE_MS,
            maxEntries = BBC_CACHE_ENTRIES,
            cacheable = BbcProgrammes::isBbcApi,
        )
    }
    private val externalOpener by lazy { ExternalAppOpener(context, teller) }
    override val groupNews: GroupNews by lazy {
        GroupNews(
            FileGroupNewsStore(File(context.filesDir, "group_news.json")),
            latest = latestUploads::of,
            notify = groupNewsNotify(),
            muted = { group -> group.id.value in appPreferences.settings.value.quietGroups },
        )
    }

    private fun groupNewsNotify(): (SourceGroup, MediaItem) -> Boolean {
        val shield = aiFeatures.spoilerShield
        val notifier = GroupNewsNotifier(context, LiveNoticeLabels(context, liveStates, shield))
        val morning = aiFeatures.morningStore
        return { group, item ->
            val held = morning.holdForDigest(group.name, item.id.value, item.title) { shield.face(item).shielded }
            if (held) {
                Diag.log(
                    "group",
                    "\"${group.name}\": \"${item.title}\" goes into the morning digest, not a notification"
                )
                true
            } else {
                notifier.notify(group, item)
            }
        }
    }

    private val publishDays by lazy {
        PublishDays(File(context.filesDir, "publish_days.json"), PublishDays.asking(innerTubeClient))
    }
    val latestUploads: LatestUploads by lazy { LatestUploads(textFetcher, podcastRepository, shufflePages, notForMe) }

    override val podcastSearchSource: SearchSource by lazy {
        ItunesPodcastSearchSource(textFetcher)
    }

    /**
     * Configured only when a home server address is set, which is what makes the feature opt-in.
     *
     * The client carries no auth of its own: every request goes through the same OkHttp stack,
     * whose cookie jar holds the oauth2-proxy session obtained at sign-in. Authentication is
     * therefore a property of the HTTP client rather than something this class knows about.
     */
    override val homeTorrentServer: HomeTorrentServer? by lazy { homeTorrentServerOf(appPreferences, httpClient) }

    override val homeServerSignIn: HomeServerSignIn by lazy {
        HomeServerSignIn(
            HomeSignIn(PrefsHomeSignInStore(context)),
            HomeSignInClient(httpClient),
            appPreferences,
            operations,
            applicationScope,
            context.getString(R.string.home_server_signing_in),
        )
    }

    override val signInName: SignInName by lazy {
        SignInName({ requesterIdentity.requester().id }, { nameGivenInAndroid(context) }, PrefsChosenName(context))
    }

    private val deviceLabels by lazy { deviceLabelsKeptOn(context) }

    override val myDevices: MyDevices by lazy {
        val base = { appPreferences.settings.value.homeServerBase }
        val token = { appPreferences.settings.value.homeServerToken }
        val client = SignedInDevicesClient(httpClient, base, token)
        val signedIn = HeardSignOuts(client) { family.ends.signedOut(it) }
        val book = DeviceBookClient(httpClient, { "https://totum.${base()}/fetch" }, token)
        val teller = DeviceTeller(signedIn, book, token, { requesterIdentity.requester().id }, {
            val playsOn = playbackController.castDevice.value ?: playbackController.nearbyDeviceName.value
            withContext(Dispatchers.IO) { factsOfThisDevice(context) }
                .copy(waiting = playbackQueue.state.value.upNext.size, playsOn = playsOn.orEmpty())
        })
        val words = PrivateDeviceWords(modelOfThisDevice()) { deviceLabels.labels.value.words }
        MyDevices(signedIn, book, teller, PrefsSeenSignIns(context), deviceLabels, words)
    }

    override val family: FamilyControl by lazy {
        val base = { "https://totum.${appPreferences.settings.value.homeServerBase}/fetch" }
        val relay = FamilyRelayClient(httpClient, base) { appPreferences.settings.value.homeServerToken }
        val me = { FamilyId(requesterIdentity.requester().id, signInName.plain()) }
        val hide: (List<String>) -> Unit = { myDevices.words.add(it) }
        val devices = WatchedAdopted(PrefsAdopted(context, PrefsAdopted.DEVICES), hide)
        val controllers = WatchedAdopted(PrefsAdopted(context, PrefsAdopted.CONTROLLER), hide)
        FamilyControl(
            devices = devices,
            phone = FamilyPhone(me, relay, devices, SystemClock::elapsedRealtime, labelOf = ::nameHere),
            pairing = FamilyPairing(me, relay, devices),
            ends = FamilyEnds({ me().id }, devices, controllers, myDevices.signedIn, myDevices.book, deviceLabels),
            here = { controlledHere(me, relay, controllers) },
        )
    }

    private fun nameHere(device: Adopted): String = deviceLabels.labels.value.nameOf(device)

    private fun controlledHere(me: () -> FamilyId, relay: FamilyRelayApi, controllers: WatchedAdopted): ControlledHere {
        val told = ToldFromAfar(kidLock.gameOpen, applicationScope) { teller.tellFromAfar(it, context.resources) }
        return ControlledHere(controllers, kidLock.locked, applicationScope, deviceLabels.labels) { onShown ->
            val around = ControlledQueue.Around(
                repeat = ::repeatNow,
                gameOpen = { kidLock.gameOpen.value },
                sendsTo = { targets.selected.value },
            )
            FamilyTablet(
                me,
                relay,
                controllers,
                ControlledDevice(ControlledQueue(playbackQueue, playbackController, applicationScope, around)),
                SystemClock::elapsedRealtime,
                onShown = onShown,
                onOrder = told::hear,
                labelOf = ::nameHere,
            )
        }
    }

    override val torrentsSeen: TorrentsSeen? by lazy { TorrentsSeen(File(context.filesDir, "torrents-seen.json")) }

    override val torrentSubtitles: TorrentSidecarSubtitles? by lazy {
        homeTorrentServer?.let(
            ::TorrentSidecarSubtitles
        )
    }

    override val aiFeatures: AiFeatures by lazy {
        aiFeaturesOf(this, context, httpClient, context.filesDir) { id -> playStatesNow.value[id]?.isPlayed == true }
    }

    override val askService: AskService? by lazy {
        appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
            HttpAskService(httpClient, "https://totum.$base/fetch", { appPreferences.settings.value.tokenAt(base) })
        }
    }

    override val trail: TrailNavigation by lazy {
        TrailNavigation(PlayTrail(PrefsTrailStore(context)), playbackQueue, applicationScope)
    }

    private val homeWifi by lazy { HomeWifiPhoneFiles(controller = playbackController) }

    private val wakes by lazy {
        Wakes(
            WakeGate(
                onHomeLan = homeWifi::onHomeWifi,
                childHasIt = { kidLock.locked.value },
                words = ContextWakeWords(context),
                tell = { teller.failed(it, "targets") },
                nowMs = SystemClock::elapsedRealtime,
            ),
            WayBack(WorkManagerLaterLook(context), SystemClock::elapsedRealtime),
        )
    }

    override val targets: TargetsRepository by lazy {
        val client = appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
            TargetsClient(httpClient, "https://totum.$base/fetch", { appPreferences.settings.value.tokenAt(base) })
        }?.let { FamilyTargets(it, family.phone) }
        TargetsRepository(
            client,
            { requesterIdentity.requester() },
            PrefsTargetColours(context),
            applicationScope,
            operations,
            playHere = { items, mode, group, startAt -> playbackQueue.playHere(items, mode, group, startAt) },
            words = ContextTargetWords(context),
            sleepFade = { bedtime.fade },
            playOn = PrefsPlayOn(context),
            unmetered = { !networkHealth.now().metered },
            resumePointMs = ::resumePointFor,
            handOver = resolveHandOver::offer,
            phoneFiles = homeWifi,
            nowMs = SystemClock::elapsedRealtime,
            playLog = { item, on, atMs -> playHistoryStore.record(item, on, atMs) },
            playCursor = PrefsPlayCursor(context, appPreferences.settings.value.homeServerBase),
            known = KnownItems.inOrder(
                KnownItems { id -> karaoke.known(id) },
                KnownItems.inQueue { playbackQueue.state.value },
                KnownItems.downloaded(downloadManager),
                KnownItems.inHistory(playHistoryStore),
            ),
            skipCategories = { appPreferences.settings.value.skipCategories },
            places = placesFromDevices,
            placesToSend = PlacesToSend(placesFromDevices, { randomStarts.peek(it) != null }) { playStatesNow.value },
            phonePicked = { nearbyDevices.giveUp("this phone was chosen") },
            karaoke = KaraokeOnDevices(page = { karaoke.page() }, known = { karaoke.known(it) }),
            elapsed = SystemClock::elapsedRealtime,
            wakes = wakes,
        )
    }

    private val pairedTvs by lazy { PrefsPairedTvs(context) }

    override val nearbyDevices: NearbyDeviceController by lazy {
        NearbyDeviceController(
            scanner = RememberingScanner(
                search = AndroidNearbyScanner(
                    context = context,
                    homeTargets = targets.targets,
                    atHome = targets.atHome,
                    scope = applicationScope,
                    searchWanted = nearbySearchWanted(
                        kidLocked = kidLock.locked,
                        castingTo = CastTarget.device,
                        nearbyPlayingOn = playbackController.nearbyDeviceName,
                    ),
                ),
                tvs = pairedTvs,
                scope = applicationScope,
            ),
            credentials = SharedPrefsAirPlayCredentialStore(context),
            playbackController = playbackController,
            selectPhoneTarget = { targets.select(null) },
            playOnPhone = { playable -> playbackQueue.playNow(playable) },
            ports = DeviceSendPorts(
                starts = CastTarget.starts,
                operations = operations,
                connecting = { device -> context.getString(R.string.cast_connecting, device) },
                settleHandOver = { settleCastHandOver(operations, before = "the chosen item") },
                playsAskedFor = playbackQueue.playsAskedFor,
                homeDevicePicks = targets.devicePicks,
            ),
            scope = applicationScope,
            tvs = pairedTvs,
        )
    }

    private val resolveLookups: FileLookupStore by lazy { FileLookupStore(File(context.cacheDir, "lookups")) }

    private val resolveHandOver: ResolveHandOver by lazy { ResolveHandOver(resolveLookups) }

    private suspend fun resumePointFor(id: MediaItemId): Long? =
        randomStarts.startOnADevice(id, accountProgressStore)

    override val deviceMarks: DeviceMarks by lazy {
        DeviceMarks(
            targets,
            playbackController.state.map { it.phoneNow() },
            playHistoryStore.observePlayedOn(),
            applicationScope,
        )
    }

    private val requesterIdentity: RequesterIdentity by lazy { RequesterIdentity(context) }

    override val jellyfin: JellyfinApi? by lazy {
        appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
            JellyfinClient(httpClient, "https://totum.$base/fetch", { appPreferences.settings.value.tokenAt(base) })
        }
    }

    private fun phoneInboxApi(): PhoneInboxApi? =
        appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
            PhoneInboxClient(
                httpClient,
                "https://${HomeServerHosts.app(base)}/fetch",
                { appPreferences.settings.value.tokenAt(base) },
            )
        }

    override val phoneInbox: PhoneInboxHub by lazy {
        val received = NewFromPhones(FileNewFromPhones(File(context.filesDir, "home/new-from-phones.json")))
        val notices = HomeNotifications(context)
        PhoneInboxHub(
            received = received,
            sync = PhoneInboxSync(
                api = ::phoneInboxApi,
                me = { requesterIdentity.requester() },
                received = received,
                announce = notices::receivedFromPhone,
            ),
            home = { homeDownloads },
            me = { requesterIdentity.requester() },
            operations = operations,
        )
    }

    override val phoneMedia: PhoneMediaServices by lazy {
        PhoneMediaServices.build(
            context,
            httpClient,
            operations,
            applicationScope,
            GooglePhotosConfig(BuildConfig.GOOGLE_PHOTOS_CLIENT_ID, BuildConfig.GOOGLE_PHOTOS_CLIENT_SECRET),
            screenShown,
        )
    }

    override val sendToTarget: SendToTarget by lazy {
        SendToTarget(targets, playbackQueue, playbackController, operations, applicationScope)
    }

    override val downloadCancel: DownloadCancel by lazy {
        DownloadCancel(downloadManager, homeDownloads, applicationScope)
    }

    override val homeDownloads: HomeDownloads by lazy {
        val client = appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
            HomeJobsClient(
                transferClient,
                "https://totum.$base/fetch",
                { appPreferences.settings.value.tokenAt(base) }
            )
        }
        HomeDownloads(
            client = client,
            phone = PhoneSide(
                youTubeTokens = { SharedPrefsTokenStore(context).load() },
                decoders = { PlatformVideoCodecSupport().snapshot() },
                unmetered = { !networkHealth.now().metered },
                copyOnWifi = { appPreferences.settings.value.copyHomeOnWifi },
                kept = PrefsKeptAtHome(context),
                moving = PrefsKeptAtHome(context, "totum_moving_home"),
                movingToPhone = PrefsKeptAtHome(context, "totum_moving_to_phone"),
                freeBytes = ::freeDownloadSpaceBytes,
                identity = { requesterIdentity.requester() },
                online = networkStatus::isOnline,
                handedOff = PrefsKeptAtHome(context, "totum_handed_off_home"),
            ),
            downloads = lockingDownloads,
            operations = operations,
            notices = HomeNotifications(context),
            scope = applicationScope,
            pacing = Pacing(refreshWhen = networkStatus.onlineChanges(), screenShown = screenShown),
            memory = HomeMemory(
                lastHeard = FileLastHeard(File(context.filesDir, "home/last-heard-jobs.json")),
                io = Dispatchers.IO,
                outbox = FileOutbox(File(context.filesDir, "home/send-home-outbox.json")),
            ),
            phoneVersion = BuildConfig.VERSION_NAME,
            onNewerPi = { appUpdate.newerBuildSeen(it, "the Pi") },
            onPlaylistsNumber = { sharedPlaylists.heardOfNumber(it) },
        ).also {
            it.shareSender = { text -> sendHome().send(text) }
            it.phoneInbox = phoneInboxApi()
            it.watch()
        }
    }

    override val askCopies: AskCopies by lazy {
        AskCopies({ kind ->
            when (kind) {
                AskKind.FILM, AskKind.SERIES -> listOfNotNull(torrentSearchSource)
                AskKind.YOUTUBE -> listOf(videoSearchSource)
                AskKind.PODCAST -> listOf(podcastSearchSource)
                AskKind.AUDIOBOOK -> listOfNotNull(audiobookSearchSource, audiobookTorrentSource)
                AskKind.SONG, AskKind.RADIO -> listOf(musicSearchSource)
                AskKind.ALBUM -> listOf(musicAlbumSearchSource)
                AskKind.ARTIST -> listOf(musicArtistSearchSource)
                AskKind.LATEST, AskKind.APP -> emptyList()
            }
        })
    }

    override val torrentSearchSource: SearchSource? by lazy {
        homeTorrentServer?.let { TorrentSearchSource(it, prefersTenBitHevc = { tenBitHevc }) }
    }

    private val tenBitHevc: Boolean by lazy { decodesTenBitHevc() }

    override val videoSearchSource: SearchSource by lazy {
        // InnerTube first (it carries upload dates and needs no Python); the
        // engine's ytsearch stays as the fallback if YouTube's shape changes.
        FallbackSearchSource(
            // Attributed to the account when signed in, so a search feeds the recommendations
            // rather than crediting nobody; it falls back to the anonymous search on its own.
            primary = InnerTubeVideoSearchSource(HttpYouTubeSearch(innerTubeClient, ::searchToken)),
            fallback = YtDlpVideoSearchSource(ytDlpEngine),
        )
    }

    /**
     * No fallback, deliberately. yt-dlp has no music catalogue to fall back TO, and a section
     * that says it failed is better than one quietly filled with ordinary video results.
     */
    override val musicSearchSource: SearchSource by lazy {
        InnerTubeMusicSearchSource(HttpYouTubeMusicSearch(innerTubeClient))
    }

    /**
     * The account token for any request that can carry one, or null to leave it anonymous.
     *
     * Null on any problem rather than propagating one: an expired refresh must cost a request
     * nothing when there is an anonymous path right there.
     */
    private suspend fun searchToken() =
        (youTubeAccount.accessToken() as? AccessTokenResult.Available)?.token

    override val searchHistoryStore: SearchHistoryStore by lazy {
        SharedPrefsSearchHistoryStore(context)
    }

    private val scopedSearches = java.util.concurrent.ConcurrentHashMap<String, SearchHistoryStore>()

    override val recentSearches: (scope: String) -> SearchHistoryStore = { scope ->
        scopedSearches.getOrPut(scope) { SharedPrefsSearchHistoryStore(context, limit = RECENT_LIMIT, scope = scope) }
    }

    private val sponsorBlock: SponsorBlockSegmentSource by lazy {
        SponsorBlockSegmentSource(textFetcher) { appPreferences.settings.value.skipCategories }
    }

    override val skipSegmentSource: SkipSegmentSource get() = sponsorBlock

    private val downloadStore by lazy { RoomDownloadStore(database.downloadDao()) }

    private val skipSegmentsOnDisk by lazy { SkipSegmentsOnDisk(sponsorBlock, downloadStore) }

    private val downloadedCaptions: DownloadedCaptions by lazy { captionsKeptIn(downloadDir) }

    /** In the cache, where Android tidies up: the copy itself is at home, and can go without this phone being told. */
    private val captionsOfHomeCopies by lazy {
        val kept = captionsKeptIn(File(context.cacheDir, "home-captions"))
        CaptionsOfHomeCopies(kept, applicationScope, SystemClock::elapsedRealtime)
    }

    private fun captionsKeptIn(folder: File) = DownloadedCaptions(
        downloadDir = folder,
        offers = RoutedCaptionOffers(
            video = VideoCaptionOffers(videoResolver),
            podcast = PodcastCaptionOffers(transcripts),
        ),
        fetcher = textFetcher,
        wish = {
            val settings = appPreferences.settings.value
            CaptionWish(settings.captions.language, settings.secondCaptionLanguage)
        },
    )

    override fun freeDownloadSpaceBytes(): Long? = freeSpaceForDownloads(context)

    private val downloadDir = PhoneFolders.downloads(context)

    override val driveBackup: DriveBackup by lazy { driveBackupFor(context, backupService) }

    override val backupService: BackupService by lazy {
        BackupService(
            subscriptions = RoomSubscriptionStore(database.podcastDao(), RoomSubscriptionStore.SourceType.PODCAST),
            playlists = localPlaylistStore,
            queueStore = queueStore,
            progress = playbackProgressStore,
            settings = appPreferences.asBackupSettings().withPins(pinStore)
                .withRecent(recentActions).withNotForMe(notForMe).withBedtime(bedtime).withWorkApps(workApps)
                .withDailyAlarms(dailyAlarms).withClock(clock).withRecorderChoices(RecorderChoiceStore(context))
                .withKidTv(kidTv).withKidsCorner(kidsCorner).withTreat(treat).withPhoneUse(phoneUse)
                .withPlayOn { targets }.withTargetColours { targets }.withMoments(moments)
                .withPlayerChoices(playbackSpeedStore, volumeBoostStore).withDeviceLabels(deviceLabels),
            appVersion = BuildConfig.VERSION_NAME,
            extras = BackupService.Extras(
                groups = sourceGroupStore,
                history = playHistoryStore,
                downloads = downloadManager,
                places = sharedPlayStates.saved,
                runningQueue = { playbackQueue.restore(it) },
                others = listOf(
                    "not-for-me" to notForMe.items,
                    "moments" to moments.all,
                    "bedtime" to bedtime.settings,
                    "phone-use" to phoneUse.settings,
                    "work-apps" to workApps.settings,
                    "daily-alarms" to dailyAlarms.view.map { it.alarms }.distinctUntilChanged(),
                    "clock" to clock.view.map { ClockCodec.encodeKept(it) }.distinctUntilChanged(),
                    "target-colours" to flow { emitAll(targets.colourChoices) },
                    "device-labels" to flow { emitAll(deviceLabels.labels) },
                    "player-choices" to playbackSpeedStore.saves.combine(volumeBoostStore.saves, ::Pair),
                ),
                alarmsUntouched = dailyAlarms::hasOnlyUntouchedReadyMade,
                forYouName = context.getString(R.string.for_you_playlist_name),
                labels = labelBook,
                restoredOnANewPhone = dailyAlarms::restoredOnANewPhone,
            ),
        )
    }

    override val downloadManager: DownloadManager by lazy { pendingDownloadDeletes }

    override val pendingDownloadDeletes: PendingDownloadDeletes by lazy {
        PendingDownloadDeletes(
            inner = DeletesAtHomeToo(lockingDownloads) { homeDownloads },
            scope = applicationScope,
            store = PrefsPendingDeletes(context),
            isLocked = { id -> id in lockingDownloads.locks.locked.value },
            undos = teller,
        )
    }

    override val kidLock: KidLock = KidLock()

    override val gestureLock: GestureLock = GestureLock(sharedPrefsGestureLockStore(context))

    override val folds: Folds = Folds.keptOnThisPhone(context)

    override val kidTv: KidTv by lazy { kidTvFor(this, context) }

    override val karaoke: Karaoke by lazy { Karaoke(PrefsKaraokeChoices(context), textFetcher) }

    override val songVolumes: SongVolumes by lazy {
        songVolumesFor(this, context, transferClient).also { it.start(applicationScope) }
    }

    override val songWords: SongWordsFinder by lazy {
        SongWordsFinder(
            LrcLib.askedBy(BuildConfig.VERSION_NAME, httpClient, File(context.cacheDir, "song-words")),
            FileWordsChoices(File(context.filesDir, "song-words-choices.json")),
        )
    }

    override val kidsCorner: KidsCorner by lazy { kidsCornerFor(this, context) }

    override val ownVoice: OwnVoice by lazy { ownVoiceFor(this, context) }

    override val treat: Treat by lazy { treatFor(this, context) }

    override val tripMode: TripMode by lazy { tripModeFor(this, context) }

    override val longOnes: LongOnes by lazy {
        longOnesOf(
            this,
            context.filesDir,
            unmetered = { !networkHealth.now().metered },
            playStates = { playStatesNow.value },
            lengths = lengthBackfill.lengths,
        )
    }

    override val lengthBackfill: LengthBackfill by lazy {
        lengthBackfillOf(this, context.filesDir, unmetered = { !networkHealth.now().metered }, scope = applicationScope)
    }

    override val pictures: PicturesOnThisPhone by lazy { picturesOnThisPhone(this, context, applicationScope) }

    override val downloadChooser: DownloadChooser by lazy {
        DownloadChooser(
            appPreferences,
            downloadManager,
            applicationScope,
            homeDownloads,
            { networkHealth.now().metered },
            knownQualities = { item -> item.asPlayable().fetchUrl?.let(videoResolver::knownQualities).orEmpty() },
            limitOf = ::pictureLimitOf,
        )
    }

    override val collectionDownloads: CollectionDownloads by lazy {
        CollectionDownloads(
            downloadManager,
            episodeDownloads,
            downloadChooser,
            applicationScope,
            operations,
            finding = { title -> context.getString(R.string.collection_finding, title) },
        )
    }

    override val placementChooser: PlacementChooser by lazy { PlacementChooser(appPreferences) }

    override val orderPicks = OrderPicksOfQueues()

    override val channelChooser: ChannelChooser by lazy {
        ChannelChooser(ChannelCredits(HttpYouTubeChannelCredits(innerTubeClient)), operations) { title ->
            context.getString(R.string.channels_finding, title)
        }
    }

    override val lockingDownloads: LockingDownloadManager by lazy {
        LockingDownloadManager(plainDownloads, PrefsDownloadLocks(context))
    }

    private val plainDownloads: DownloadManager by lazy {
        DefaultDownloadManager(
            downloadDir = downloadDir,
            store = downloadStore,
            // Videos resolve+merge through the engine (bundled ffmpeg); podcast enclosures are a plain HTTP fetch.
            strategy = phoneDownloadRoutes(
                atHome = { item -> homeDownloads.atHome(item) },
                http = HttpDownloadStrategy(transferClient),
                tee = PlaybackTee,
                onItsOwn = videoAndPodcastDownloads(
                    engine = ytDlpEngine,
                    preferredAudioLanguages = streamChoices::preferredAudioLanguages,
                    resolver = videoResolver,
                    transferClient = transferClient,
                    sabr = AndroidSabrRoute,
                    codecs = phoneCodecs,
                ),
                tellLarger = { tellLargerThanAsked(context, it) },
                deviceBestHeight = { tallestHere },
            ),
            scope = applicationScope,
            onDownloaded = { item -> skipSegmentsOnDisk.refresh(item.item.id) },
            heightOf = { file -> withContext(Dispatchers.IO) { videoHeightProbe.heightOf(file) } },
            connectivity = NetworkConnectivity(networkStatus),
            automaticMayUse = { signal -> autoDownloadAllowedOn(metered = signal.metered) },
            health = networkHealth,
            captions = downloadedCaptions,
            tellTooBig = { tellBigForItsSound(context, it) },
            disk = Dispatchers.IO,
            ruleChanges = appPreferences.settings.map { it.autoDownloadWifiOnly }.distinctUntilChanged(),
        )
    }

    private val videoHeightProbe: VideoHeightProbe by lazy { VideoHeightProbe(context.castTools()) }

    override val feedCache: FeedCache by lazy { RoomFeedCache(database.cachedFeedDao()) }

    override val channelLatestUploads: ChannelLatestUploads by lazy {
        ChannelLatestUploads(
            textFetcher,
            RoomChannelLatestStore(database.channelLatestDao()),
            memory = FileChannelCheckMemory(java.io.File(context.filesDir, "channel-check-failures.tsv")),
            memoryNow = { memoryNow(context) },
        )
    }

    override val sourceGroupStore: SourceGroupStore by lazy {
        RoomSourceGroupStore(database.sourceGroupDao())
    }

    private val phoneCodecs: PlatformVideoCodecSupport by lazy { PlatformVideoCodecSupport() }
    private val tallestHere: Int? by lazy { phoneCodecs.bestHeight() }

    private fun pictureLimitOf(item: MediaItem): PictureLimit? =
        jellyfin?.videoOf(item.id)?.let { phoneCodecs.limitOn(it.codec, it.width, it.height) }

    override val videoResolver: VideoResolver by lazy {
        VideoResolver(
            ytDlpEngine,
            skipSegmentSource,
            CastAwareCodecSupport(phoneCodecs) { CastTarget.screen },
            // The InnerTube player source. Its PLAIN URLs are useless — measured
            // 2026-07-31, a ranged GET of an ANDROID-client stream serves the first megabyte
            // and then 403s at every offset beyond it, whatever the range size or User-Agent.
            // Everything past that is behind SABR, which is why this is wired as the SABR
            // path's source and NOT as a fallback for extraction.
            playerStreams = InnerTubePlayerStreams(
                innerTubeClient,
                accountPlayer,
                embedded = embeddedPlayer::player,
                // Only the anonymous response needs solving here; the account path already
                // solved its own, and doing it twice would transform an answer into nonsense.
                solveN = solvingChallenges(signatureTimestamps, nSolver, signatureSolver),
                // Signed in, ask the account FIRST. Its client is a TV one, which is what SmartTube is
                // — and SmartTube plays these videos in full on the same broadband where this app
                // cannot. The path existed and was unreachable: it only fired when the anonymous call
                // was refused, and the anonymous call succeeds and is then stripped of its video URLs by
                // YouTube's SABR-only experiment. A useless success is not a failure to a gate written
                // for failures.
                preferAccount = { accountSubscriptions.signedIn.value },
                botBackOff = polite.botBackOff,
                live = LiveStreamManifest(LiveStreamManifest.headsOver(httpClient), LocalManifests::publish),
                liveStates = liveStates,
            ),
            sabrEnabled = { appPreferences.settings.value.sabrPlayback },
            resumePositionMs = { id -> randomStarts.peek(id) ?: playbackProgressStore.resumePositionMs(id) },
            // The phone's own languages, best first. YouTube offers automatic dubs as ordinary
            // formats, so without this the app plays whichever the extractor happened to list
            // first — report 0.1.373 watched an English talk in German.
            preferredAudioLanguages = streamChoices::preferredAudioLanguages,
            lookupStore = resolveLookups,
            streamStatus = StreamStatus(httpClient)::of,
            liveStates = liveStates,
            linkKbps = networkStatus::downstreamKbps,
            online = networkStatus::isOnline,
            awaitOnline = { timeoutMs ->
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { networkStatus.awaitOnline() } != null
            },
        )
    }

    /**
     * ONE instance, shared by the resolver and the launcher. Two would be the bug it exists to
     * fix: the audio half is applied while resolving and the quality half after, and they have to
     * be talking about the same choice.
     */
    val streamChoices by lazy { StreamChoices(::deviceLanguages) }

    override val sleepTimer: SleepTimer by lazy {
        SleepTimer(
            playbackController,
            applicationScope,
            movesOnByItself = { followsByItself(movesOnByItself(), repeatNow()) },
            fade = { bedtime.fade },
        )
    }

    override val bedtime: Bedtime by lazy {
        Bedtime(
            SharedPrefsBedtimeStore(context),
            sleepTimer,
            playbackController.state,
            kidLocked = { kidLock.modeOn.value },
            scope = applicationScope,
        )
    }

    override val phoneUse: PhoneUse by lazy {
        PhoneUse(
            store = SharedPrefsPhoneUseStore(context),
            ports = AndroidPhoneUsePorts(context),
            record = statsLog::record,
            context = PhoneUseContext(
                exsurgeActive = ::exsurgeOnScreen,
                alarmRinging = { dailyAlarms.ringingNow },
                kidLock = kidLock,
                videoPlaying = { playbackController.state.value?.let { it.hasVideo && it.isPlaying } == true },
                ownPackage = context.packageName,
            ),
            scope = applicationScope,
        )
    }

    private fun exsurgeOnScreen(): Boolean = TakeoverActivity.resumed || exsurge.view.value.memory.state.let {
        it is ExsurgeState.Summoned || it is ExsurgeState.Rising || it is ExsurgeState.OnBreak
    }

    override val exsurge: ExsurgeController by lazy {
        exsurgeController(
            context,
            playbackController,
            applicationScope,
            record = statsLog::record,
            exemptBecause = ::kidTvPlaying,
        )
    }
    override val clock: ClockController by lazy { clockController(context, applicationScope) }

    override val dailyAlarms by lazy {
        dailyAlarmController(
            context,
            playbackController,
            applicationScope,
            screenShown,
            statsLog::record,
            workApps = { workApps.status() },
            onTick = workApps::noteBoundaries,
            exemptBecause = ::kidTvPlaying,
        )
    }

    private fun kidTvPlaying(): String? = kidLock.tv.value?.let { "Kid TV is playing on $it and is left alone" }
    override val workApps: WorkAppsQuiet by lazy {
        WorkAppsQuiet(
            SharedPrefsWorkAppsStore(context),
            accessGranted = { WorkAppsQuiet.accessGranted(context) },
            onChanged = { source -> dailyAlarms.tickAll(source) },
            announce = WorkAppsNotifier(context)::announce,
        )
    }

    override val queueStore: QueueStore by lazy { RoomQueueStore(database.queueDao()) }

    private val crashReporter by lazy {
        CrashReporter(
            context,
            stateProviders = ::diagnosticState,
            onReportWritten = { kind -> diagnosticsUploader.reportWritten(kind) },
            reportedCrashes = reportedCrashes,
        )
    }

    override fun startDownloadNotifications() {
        val startedAtMs = System.currentTimeMillis()
        applicationScope.launch { endWhatTheLastRunLeftGoing(context, startedAtMs) }
        DownloadNotifier(context, downloadManager, applicationScope) { id ->
            homeDownloads.jobs.value[id]?.state == HomeJobState.DONE
        }.start(screenShown)
    }

    /**
     * Mirrors a deliberate queue-add to YouTube's Watch Later.
     *
     * Dewi's ask: queueing something here should tell YouTube he likes it, so the algorithm
     * learns from what he lines up rather than only from what he finishes. Watch Later is the
     * right shelf for it — it is literally "I intend to watch this", which is what queueing
     * means — and it is a signal YouTube's own clients send.
     *
     * Only YouTube videos, and only while signed in. A podcast has no YouTube identity, and
     * signed out there is no account to teach. Both are silent no-ops rather than warnings,
     * because neither is a fault.
     */
    private suspend fun learnAccountProgressOf(queued: PlayableItem) {
        val handle = queued.handle as? PlayHandle.Video ?: return
        val why = when {
            !accountSubscriptions.signedIn.value -> "signed out"
            accountResumePositions.knows(queued.item.id) -> "the account's position is already known"
            realCopyFor(queued.item.id) != null -> "it is on the phone"
            isOffline() -> "offline"
            else -> null
        }
        if (why != null) return Diag.log("yt-sync", "not asking the account where ${queued.item.id.value} stands: $why")
        Diag.log("yt-sync", "asking the account where ${queued.item.id.value} stands (queued by hand)")
        videoResolver.prefetch(handle.watchUrl, queued.item.sourceId, queued.item.titleIsKnown)
    }

    private suspend fun saveToWatchLater(queued: PlayableItem) {
        val handle = queued.handle as? PlayHandle.Video ?: return
        if (!accountSubscriptions.signedIn.value) {
            Diag.log("yt-signal", "not saving \"${queued.item.title}\" to Watch Later: signed out")
            return
        }
        val videoId = queued.item.id.value
        val result = youTubeActions.setSavedToWatchLater(videoId, saved = true)
        // Logged either way: this is the proof that queueing reached the account, and a silent
        // failure here would look identical to the feature not existing.
        Diag.log("yt-signal", "watch-later += $videoId -> $result")
    }

    /**
     * Plays the top related video when the queue has run out — the end-of-queue fallback.
     *
     * App-side rather than through the player's view model, which is where it used to live:
     * the queue running dry has nothing to do with whether a screen is on, and reaching into
     * a view model would have put the UI's lifecycle back in the path this change exists to
     * remove.
     */
    private suspend fun playRelatedNext() {
        playRelatedAfterQueue(playbackQueue, youTubeRelated, notForMe)
    }

    private fun movesOnByItself(): Boolean = KidRules.autoPlay(kidLock.playsForKids.value, autoPlayNextEnabled())

    // Auto-advance is app-scoped for the same reason the recovery is: it must keep
    // working with the screen off. It used to be a composable effect fed by
    // collectAsStateWithLifecycle, which stops collecting when the activity stops — so a
    // phone in a pocket never advanced (proven: a 7-minute gap between an item ending
    // and the decision being reached).
    private val autoAdvancer by lazy {
        AutoAdvancer(
            events = playbackController.events,
            advance = { playbackQueue.continueInKind() },
            whenQueueEmpty = ::playRelatedNext,
            isEnabled = ::movesOnByItself,
            scope = applicationScope,
            repeat = ::repeatNow,
            replay = { playbackQueue.replayCurrent(positionMs = 0, reason = PlayReason.RepeatOne) },
            fromTheTop = { playbackQueue.playFromTheTop(repeatNow().reshuffles) },
            restartGroup = { ended -> playbackQueue.repeatGroupAfter(ended, repeatNow().reshuffles) },
            sleepsAfter = sleepTimer::firesAfter,
            explore = { ended -> KidRules.explores(kidLock.playsForKids.value) && exploreMode.afterEnded(ended) },
            otherKindLeft = playbackQueue::onlyOtherKindAhead,
            nothingLeftOf = playbackQueue.nothingLeftOf,
            isStillPlaying = { failed -> playbackQueue.nowPlaying.value?.item?.id == failed },
        )
    }

    private fun startAutoAdvance() {
        autoAdvancer.start()
        applicationScope.launch {
            OtherKindsOfSegmentsAtOnce(
                kinds = appPreferences.settings.map { it.skipCategories },
                nowPlaying = playbackQueue.nowPlaying,
                controller = playbackController,
                lookUp = skipSegmentsOnDisk::again,
            ).watch()
        }
        TvRefusals(
            events = playbackController.events,
            queue = playbackQueue,
            isEnabled = autoPlayNextEnabled,
            sleepsAfter = sleepTimer::firesAfter,
            scope = applicationScope,
        ).start()
    }

    private val reportedCrashes by lazy { FileReportedCrashes(File(context.filesDir, "reported-crashes.txt")) }

    private val processExits by lazy {
        ProcessExits(
            FileExitMarker(File(context.filesDir, "process-exit-marker.txt")),
            reportedCrashes = reportedCrashes,
            redact = { text ->
                val settings = appPreferences.settings.value
                reportRedactorFor(
                    settings.homeServerBase,
                    settings.homeServerToken,
                    settings.prowlarrApiKey,
                    karaoke = karaoke.settings.value,
                    devices = myDevices.words.all,
                ).redact(text)
            },
        )
    }

    private fun readWhyTheLastProcessEnded() {
        if (runningUnderInstrumentation()) return processExits.notRead("a test run is driving this process")
        applicationScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { readProcessExits(context, processExits, crashReporter::reportExits) }
                    .onFailure {
                        Diag.warn(ProcessExits.TAG, "dewidebug reading why earlier processes ended failed", it)
                    }
            }
        }
    }

    override fun installCrashReporting() {
        installAndroidLogSink()
        installFlightRecorder(context, BuildConfig.VERSION_NAME)
        crashReporter.install()
        readWhyTheLastProcessEnded()
        // Turns the event trail into a timeline: transitions alone never show a download
        // stuck at 40%, which is exactly when it is the problem.
        ActivitySnapshotter(playbackController, downloadManager, playbackQueue, applicationScope).start()
        // A signed streaming URL expires in hours, so anything paused overnight comes back
        // to nothing but 403s. Re-resolve and carry on rather than retrying a dead address.
        startAutoAdvance()
        // The advancer only ever hears about a clean end. An item that stops dead at its own
        // end without reporting one leaves the queue silently stopped — see StallWatchdog.
        // Protects mobile data when the phone walks off Wi-Fi mid-video: 15.2 MB/min against 2.1
        // for the audio alone, measured. Holds before acting, so a lift or a tunnel is a no-op.
        MeteredAudioSwitch(
            metered = { networkHealth.now().metered },
            // Only something actually SHOWING video can be downgraded. Already-audio, paused and
            // stopped all report nothing here, so none of them provokes a pointless re-prepare.
            playingVideoId = {
                playbackController.state.value?.takeIf { it.hasVideo && it.isPlaying }?.itemId
            },
            playsFromThisPhone = { PlayRoutes.playsFromThisPhone(it.value) },
            // The real "listen only" mode, not a private one — so the player's own toggle is
            // the undo, and the choice survives to the next item as the person would expect.
            sound = dataSaverSound(playbackQueue, playbackController, appPreferences),
            announce = { id ->
                dataSaverNotifier.switchedToAudio(
                    playbackController.state.value?.title ?: id.value,
                )
            },
            scope = applicationScope,
            overLimit = { mobileData.state.value.reachedLimit(appPreferences.settings.value.dataLimitMb) },
            announceOverLimit = { id ->
                dataSaverNotifier.reachedLimit(playbackController.state.value?.title ?: id.value)
            },
        ).also { it.start() }
        StallWatchdog(
            states = playbackController.state,
            advance = { playbackQueue.playNextInQueue() },
            // The same recovery ExpiredStreamRecovery uses. A hung request raises no error, so
            // that watcher never fires for it — this one has to reach the same rescue itself.
            replay = { id, positionMs -> playbackQueue.replayCurrent(positionMs, expected = id, askedBy = "stall") },
            isEnabled = autoPlayNextEnabled,
            scope = applicationScope,
            holdsItsPlace = { id -> id.value.startsWith(TorrentProgress.ITEM_PREFIX) },
            noteStall = { networkHealth.noteTrouble(LinkTrouble.PLAYBACK_STALL) },
        ).start()
        // Resolving one item ahead, defined ONCE. Two things want it for the same reason —
        // an extraction costs 20-25s on a phone, and any second of that spent while the user is
        // already in silence is a second wasted — so the prefetcher (near the end of an item)
        // and the recovery (the moment a stream fails) share this rather than each keeping a
        // copy of "how do I resolve a video".
        // Exhaustive rather than a cast, so a new kind of playable cannot quietly get no
        // preparation at all — which is what happened to torrents: this was written when only a
        // video cost anything to get ready, and a torrent's audio URL now has ~25s of ffmpeg on
        // the home server behind it. The compiler asks the question now.
        val prefetchOne: suspend (PlayableItem) -> Unit = ::readyAgain
        // Videos resolve just-in-time, which meant yt-dlp's ~7 seconds landed in the silence
        // AFTER the previous item ended. Same rule, started a minute earlier.
        readyAhead.followQueue(playbackQueue.nowPlaying, playbackQueue::peekNext) { id -> realCopyFor(id) != null }
        NextUpPrefetcher(
            states = playbackController.state,
            nextUp = playbackQueue::peekNext,
            prefetch = prefetchOne,
            scope = applicationScope,
        ).start()
        playbackQueue.startStreamRecovery(
            playbackController,
            videoResolver,
            networkStatus,
            prefetchOne,
            applicationScope,
            dropUnreadableCopy = downloadManager::markUnreadable,
            health = networkHealth,
            operations = operations,
            tellOfTheWholeFile = { dataSaverNotifier.goesOnFromTheWholeFile(it) },
        )
        playbackQueue.handOverFinishedDownloads(downloadManager, applicationScope)
        // `transferClient`, not `httpClient`: the latter carries BusyInterceptor and drives the
        // global BusyBar, so the launch after any crash flashed a loading bar for a background
        // upload nobody asked for. `transferClient` exists for exactly this.
        diagnosticsUploader.uploadPending()
        startReportNetworkWatch()
        // Kept current so [diagnosticState] can answer "was it downloaded?" without blocking.
        downloadManager.observeDownloads()
            .onEach { latestDownloadStates = it }
            .launchIn(applicationScope)
    }

    /**
     * The most recent download states, for diagnostics only.
     *
     * Volatile because it is written from the app scope and read on whichever thread is reporting
     * — often one that has just crashed.
     */
    @Volatile
    private var latestDownloadStates: Map<MediaItemId, DownloadState> = emptyMap()

    /**
     * Everything a report carries about the app's state at the moment it was sent. Its own class:
     * it is the largest single thing the container did, and none of it is wiring.
     */
    private val diagnosticSnapshot: DiagnosticSnapshot by lazy {
        DiagnosticSnapshot(
            playbackController = playbackController,
            playbackQueue = playbackQueue,
            accountSubscriptions = accountSubscriptions,
            live = DiagnosticSnapshot.Live(
                downloadStates = { latestDownloadStates },
                settings = { appPreferences.settings.value },
                accountSync = { progressOutboxDrain.status.value to accountReportValues.pendingUpdates() },
                reconciledAccountProgress = accountReportValues::actedOn,
                stuckAccountUpdates = accountReportValues::stuckUpdates,
                refusedAccountVideos = progressOutboxDrain::refusedVideos,
                isMetered = { networkHealth.now().metered },
                networkHealth = { networkHealth.now() },
                networkLooks = {
                    linkLooksSoFar(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
                },
                exsurge = {
                    exsurge.diagnostics + ExsurgeLiveUpdate.diagnostics(context) + dailyAlarms.diagnostics +
                        clock.diagnostics +
                        OverAPin.diagnostics(context) +
                        workApps.diagnostics + bedtime.diagnostics + phoneUse.diagnostics +
                        RecorderDiagnostics.values(context) +
                        listCounts() + kidTv.diagnostics + kidsCorner.diagnostics + treat.diagnostics +
                        tripMode.diagnostics
                },
                appUpdate = {
                    appUpdate.diagnostics() +
                        appInstaller.diagnostics() +
                        whatsNew.diagnostics() +
                        companionAssetPrompts.diagnostics()
                },
                polite = { polite.diagnostics() + ("explore.on" to exploreMode.on.value.toString()) },
                backup = { driveBackup.diagnostics() + groupNews.diagnostics() },
                screen = { screenReadiness?.diagnostics().orEmpty() },
                groupDownloads = { groupDownloads },
                cancelledDownloads = { downloadManager.cancelledByUser.value },
                repeat = ::repeatNow,
                modes = { activeModes.value },
                liveStreams = liveStates::diagnostics,
                radio = { mapOf("radio.live" to musicRadio.liveSummary()) },
                home = { homeDownloads.diagnostics() + sharedPlaylists.diagnostics() },
                pictureCeiling = { mediaId -> videoPlaybackLauncher.pictureCeilingOf(mediaId)?.text },
                decodeLimits = videoPlaybackLauncher::decodeLimitsExplained,
                firstUses = FirstUses::report,
                labels = {
                    val onPhone = it.filter { item -> latestDownloadStates[item.id] is DownloadState.Downloaded }
                    labelBook.summaryOf(it) + "; the AI at home: " + voicesAsker.summary() +
                        "; " + voicesAsker.notes.soundWithoutASureAnswer(onPhone, labelBook.known.value) +
                        "; while charging: " + labelsWhileCharging.summary()
                },
                songTracksBytes = { songTracksDir(context).listFiles().orEmpty().sumOf { it.length() } },
                features = {
                    featureDiagnostics(
                        morning = aiFeatures.morningStore.state.value,
                        shield = aiFeatures.spoilerShield.state.value,
                        signedInToHome = HomeServerAuth.signedIn(),
                        jobs = lastRuns.snapshot(),
                        targets = targets.targets.value,
                        nowMs = System.currentTimeMillis(),
                        deviceMarks = deviceMarks.marks.value,
                        sending = playbackController.state.value?.sending,
                    ) + SafeXml.diagnostics() + processExits.diagnostics() +
                        gestureLock.diagnostics() + diagnosticsUploader.diagnostics() +
                        stateBuilds.diagnostics() + pictures.diagnostics() + KeptTally.shared.diagnostics()
                },
            ),
        )
    }

    @Volatile
    private var screenReadiness: ScreenReadiness? = null

    private fun listCounts(): Map<String, String> = mapOf(
        "notForMe.count" to notForMe.items.value.size.toString(),
        "moments.count" to moments.all.value.size.toString(),
        "downloads.pendingDeletes" to pendingDownloadDeletes.pending.value.size.toString(),
    )

    private fun diagnosticState(): Map<String, String> = diagnosticSnapshot.capture()

    private val diagnosticsUploader by lazy {
        DiagnosticsUploader(
            pending = { DiagnosticsStore.pending(context) },
            tidy = { DiagnosticsStore.prune(context) },
            client = transferClient,
            scope = applicationScope,
            sendToHome = { appPreferences.settings.value.sendReportsToHome },
            dump = { who -> stateDumps.gzipped(who) },
            unfinishedBuildFor = { stateBuilds.takeUnfinished() },
            wentWithoutState = { report -> stateBuilds.wentWithout(report) },
            hasNetwork = networkStatus::isOnline,
            stateCacheFile = File(DiagnosticsStore.dir(context), DiagnosticsStore.STATE_CACHE_NAME),
            partSentFile = File(DiagnosticsStore.dir(context), DiagnosticsStore.PART_SENT_NAME),
            weakLink = { networkHealth.now().weak },
            scheduler = WorkManagerReportRetry(context),
            announceDelivery = { count -> announceDeliveredReports(context, count) },
            redactor = {
                val settings = appPreferences.settings.value
                reportRedactorFor(
                    settings.homeServerBase,
                    settings.homeServerToken,
                    settings.prowlarrApiKey,
                    keepIdentifiers = true,
                    karaoke = karaoke.settings.value,
                    devices = myDevices.words.all,
                )
            },
        )
    }

    private fun startReportNetworkWatch() {
        val nudge = NetworkReturnNudge(
            waiting = {
                diagnosticsUploader.refreshWaiting()
                diagnosticsUploader.waiting.value
            },
            now = System::currentTimeMillis,
            drain = { diagnosticsUploader.drainNow(DrainTrigger.NETWORK_BACK) },
        )
        networkHealth.changes().map { it.quality }.distinctUntilChanged()
            .onEach { quality -> kotlinx.coroutines.withContext(Dispatchers.IO) { nudge.onLink(quality) } }
            .launchIn(applicationScope)
    }

    private val stateDumps by lazy {
        StateDumpSource(
            inputs = { reading -> checkNotNull(askStateSource) { "no Ask state source" }.inputs(reading) },
            preferences = { preferencesOf(context) },
            installId = { InstallId.get(context) },
            memory = AndroidBuildMemory(context),
            journal = stateBuilds,
            owed = { reportsOwedAState(context) },
        )
    }

    private val stateBuilds by lazy {
        StateBuildJournal(File(DiagnosticsStore.dir(context), DiagnosticsStore.STATE_BUILDS_NAME))
    }

    override val homeReports: HomeReports by lazy { UploaderHomeReports(diagnosticsUploader, stateDumps) }

    override fun sendDiagnostics(note: String, screenshots: List<EncodedScreenshot>, onDone: (ReportFate) -> Unit) =
        sendDiagnostics(crashReporter, diagnosticsUploader, note, screenshots, onDone)

    override val reportSubmitter: ReportSubmitter by lazy {
        ReportSubmitter(
            scope = applicationScope,
            send = this::sendDiagnostics,
            operations = operations,
            subject = context.getString(R.string.send_report_working),
            announce = { fate -> teller.tell(reportMessage(context, fate)) },
            howFar = homeReports.waiting.map { waiting ->
                waiting.percentSent?.takeIf { waiting.reports > 0 }
                    ?.let { context.getString(R.string.report_sending_percent, it) }
            }.distinctUntilChanged(),
            stillWaiting = homeReports::stillWaiting,
        )
    }

    override fun startQueueAutoDownload() {
        followSkipRequests(this, context)
        ScreenQueues.use(
            PhoneScreenQueue(
                playbackQueue,
                ScreenRowSources(
                    playStates = playStatesNow,
                    shieldChanges = aiFeatures.spoilerShield.state,
                    learnedLengths = lengthBackfill.known,
                    live = liveStates.states,
                    sourceArtwork = sourceArtworkNow,
                ),
                applicationScope,
                choosesNext = { autoAdvancer.choosesNext },
            ),
        )
        announceScreens(this, httpClient, context)
        followLiveStarts(this, context)
        treat.resume()
        liveRefresher.start()
        screenReadiness = startScreenReady(context) { playbackController.refreshScreenPage() }
        startDriveBackups(this)
        applicationScope.startSharedMetadataRepair(
            playbackQueue,
            downloadManager,
            networkStatus,
            MetadataLookups(
                videoPlaybackLauncher,
                youTubeRelated,
                musicCatalogue,
                lengthBackfill,
                ::learnWords,
            ) { homeTorrentServer },
            SavedRows(localPlaylistStore, playHistoryStore, lastRuns, { networkHealth.now().metered }),
        )
        startLearningLengthsFromPlayback(playbackController, playbackQueue, lengthBackfill, applicationScope)
        voicesNotes.noteRefusals(polite.refusals, applicationScope)
        val mayHaveChanged = combine(appPreferences.settings, networkHealth.changes()) { _, _ -> }
        voicesAsker.followQueue(playbackQueue.state, mayHaveChanged, applicationScope)
        startQueueAutoDownloader(this)
        startHomeAhead(this)
        trail.start()
        KidMode(kidLock, playbackController, applicationScope).start()
        bedtime.start()
        tripMode.start()
        startActiveModes(this)
        startPlaybackContext(this)
    }

    override val readyAhead: ReadyAhead by lazy {
        ReadyAhead(
            { networkHealth.now().metered },
            videoResolver::prefetch,
            applicationScope,
            throttled = { polite.quiet },
        ).also { it.start() }
    }

    override val playbackQueue: PlaybackQueue by lazy {
        PlaybackQueue(
            playbackController,
            videoPlaybackLauncher,
            applicationScope,
            queueStore,
            onQueuedByUser = { queued ->
                saveToWatchLater(queued)
                learnAccountProgressOf(queued)
            },
            pictureRule = pictureRule,
            // Asked per play, so an item downloaded after it was queued still plays from disk.
            localCopy = { id -> realCopyFor(id) },
            atHome = homeDownloads::atHome,
            tallestHere = { playbackController.tallestWhereItPlays(tallestHere) },
            decodesAtAll = { height -> phoneCodecs.decodesAtAll(height) },
            lookUpKaraoke = { route -> karaoke.lookUp(route)?.also { songVolumes.beforeItStarts(route.song) } },
            playsTheOtherFile = { id -> songVolumes.playsTheOtherFile(id) },
            // Errs toward "there is a network" only when it can genuinely tell; NetworkStatus
            // itself errs the other way when unsure, which is the safe direction for data.
            offline = ::isOffline,
            readyThePicture = { item -> readyAhead.ready(item, "audio copy playing") },
            refresh = { item -> withContext(PoliteGate.background()) { readyAgain(item) } },
            sourceArtwork = { sourceArtworkNow.value },
            newerSkips = skipSegmentsOnDisk::again,
            passOver = { item ->
                passOverReason(
                    item,
                    appPreferences.settings.value.repeatMode,
                    music = item.item.listening == Listening.MUSIC,
                    playStatesNow.value,
                )?.let { reason ->
                    val here = localPlayStatesNow.value[item.item.id]?.isPlayed == true
                    if (here) "$reason here" else "$reason on YouTube"
                }
            },
            passOverChanges = combine(
                appPreferences.settings.map { it.repeatMode }.distinctUntilChanged(),
                playStatesNow,
                localPlayStatesNow,
            ) { repeat, states, here -> Triple(repeat, states, here) },
            liveRadioGroup = { musicRadio.activeGroupId },
            limitOf = ::pictureLimitOf,
            pictureIsElsewhere = ::playsOnAScreen,
            youTubeAsksToWait = { polite.asksToWait },
            repeatOneOffForRun = RepeatOneRule(
                chosen = { appPreferences.settings.value.repeatMode },
                kidLocked = { kidLock.playsForKids.value },
                setMode = appPreferences::setRepeatMode,
            )::switchOffForRunOf,
            shield = aiFeatures.spoilerShield,
            openExternally = { item, url -> externalOpener.open(url, item.item.title) },
            markPlayed = { id -> progressByHand.setPlayed(id, played = true) },
            seriesRun = { item -> jellyfin?.seriesRunOf(item) },
            operations = operations,
            loadingQueueLabel = context.getString(R.string.ops_queue_load),
        ).also {
            it.destination = targets
            it.origins = placesFromDevices.starts
            placesFromDevices.starts.tell = it::announce
            movedWhilePaused.follow(applicationScope)
        }
    }

    private val localPlayStatesNow get() = sharedPlayStates.savedNow

    private val playStatesNow get() = sharedPlayStates.rowsNow

    private val sourceArtworkNow by lazy { sourceArtwork.stateIn(applicationScope, SharingStarted.Eagerly, emptyMap()) }

    override val localPlaylistStore: LocalPlaylistStore by lazy { playlistSharing.store }

    private val playlistsBeforeSharing by lazy {
        PlaylistsBeforeSharing(context, { backupService.createOfPlaylists() })
    }

    private val sharePlaylists: StateFlow<Boolean> by lazy {
        appPreferences.settings.map { it.sharePlaylists }
            .stateIn(applicationScope, SharingStarted.Eagerly, appPreferences.settings.value.sharePlaylists)
    }

    private val playlistSharing: PlaylistSharing by lazy {
        PlaylistSharing(
            own = RoomLocalPlaylistStore(database.localPlaylistDao()),
            notes = RoomPlaylistNotes(database),
            api = {
                appPreferences.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let { base ->
                    PlaylistSyncClient(transferClient, "https://totum.$base/fetch") {
                        appPreferences.settings.value.tokenAt(base)
                    }
                }
            },
            on = sharePlaylists,
            device = SharingDevice(
                word = { DeviceWord.word },
                leftOut = setOf(FOR_YOU_PLAYLIST),
                keepCopy = playlistsBeforeSharing::keep,
                app = BuildConfig.VERSION_NAME,
            ),
        )
    }

    override val sharedPlaylists: SharedPlaylists by lazy {
        SharedPlaylists(
            playlistSharing,
            SharingMoments(
                on = sharePlaylists,
                signedIn = appPreferences.settings.map { it.signedInToHome() },
                screenShown = screenShown,
                online = networkStatus.onlineChanges(),
            ),
            CopiesOfFiles(homeDownloads.knowledge, downloadManager.observeStandings()),
            applicationScope,
            teller,
            atTheStart = { playlistsBeforeSharing.deleteOld() },
        )
    }

    override val sourceLocator: SourceLocator by lazy {
        DefaultSourceLocator(podcastRepository, ytDlpEngine, AccountChannel(youTubeAccount, innerTubeClient))
    }

    override val groupFeed: GroupFeed by lazy {
        // The only place a group's fanout knows pillars exist — exhaustive over the sealed
        // MediaSource, so a third pillar cannot be added without it failing to compile. Same
        // shape as RoutedDownloadStrategy, deliberately.
        GroupFeed(
            RoutedSourceItems(
                video = ChannelSourceItems(
                    channelRepository,
                    latestUploads::feedOf,
                    publishDays::dayOf,
                    ChannelAccountProgress(youTubeFeeds)::read,
                ),
                podcast = PodcastSourceItems(podcastRepository),
            ),
            File(context.filesDir, "group-feed.json"),
            Dispatchers.IO,
        )
    }

    override val playHistoryStore: PlayHistoryStore by lazy {
        RoomPlayHistoryStore(database.playHistoryDao())
    }

    private val youTubeWatchHistory: YouTubeWatchHistory by lazy {
        HttpYouTubeWatchHistory(
            youTubeAccount,
            httpClient,
            innerTubeClient,
            signatureTimestamps,
        )
    }

    private val accountPlayer: InnerTubePlayerStreams.AccountPlayer by lazy {
        SignedInTvPlayer(youTubeAccount, signatureTimestamps, innerTubeClient, nSolver, signatureSolver)
    }

    /**
     * Solves `n` with the QuickJS the app already bundles for yt-dlp.
     *
     * Wired here because this is the only place allowed to know both libraries: `:lib:innertube`
     * declares the port and `:lib:ytdlp` owns the JavaScript runtime, and the two stay
     * independent of each other so both remain separately publishable.
     */
    private val signatureSolver: SignatureSolver by lazy { SignatureSolver(ytDlpEngine::solveSignatures) }

    private val nSolver: NSolver by lazy {
        MemoisedNSolver(NSolver { challenges, playerUrl -> ytDlpEngine.solveN(challenges, playerUrl) })
    }

    private val signatureTimestamps by lazy { HttpSignatureTimestampSource(httpClient) }
    private val embedHostFlags by lazy { HttpEmbedHostFlagsSource(httpClient) }
    private val visitorIds by lazy { HttpVisitorIdSource(httpClient, store = PrefsVisitorIdStore(context)) }

    /**
     * The embedded player's answer, or null when one of its three inputs cannot be had. Each absence is
     * logged by its source; this only says that the ask did not happen.
     */
    private val embeddedPlayer by lazy {
        EmbeddedPlayer(
            innerTubeClient,
            visitorIds,
            embedHostFlags,
            signatureTimestamps
        )
    }

    override val appPreferences: AppPreferences by lazy { SharedPrefsAppPreferences(context) }

    private val networkStatus by lazy { NetworkStatus(context) }

    override val networkHealth: NetworkHealth by lazy {
        JudgedNetworkHealth(
            NetworkConnectivity(networkStatus),
            networkStatus::look,
            scope = applicationScope + Dispatchers.Default,
            serverBlamed = { ThrottleLedger.shared.blamedWithin() },
        )
    }

    /**
     * Whether playback should be audio-only right now.
     *
     * Auto means "video on Wi-Fi, audio on mobile data". ONE definition, read by the video
     * launcher and by the queue's torrent path alike — Listen has to mean the same thing on
     * both pillars, and two copies of this rule would eventually disagree about a video.
     */
    /**
     * The download record for [id], but only when the file it names is really there.
     *
     * A RECORD is not a FILE. Nothing revalidates a `Downloaded` row, so a copy the person deleted from
     * storage -- or a zero-byte one left by an older build -- still made `routeNow` prefer the disk,
     * where Media3 threw `FileDataSourceException` (an `IOException`, so recovery classed it
     * `Unreachable`), the retries replayed the same missing file, and the disk rung re-routed to it and
     * reset the budget. The item never played AND the queue never advanced past it, behind a green tick,
     * with deleting the download the only escape.
     *
     * The sibling rule already exists in `PlayerBackedDownloadStrategy`: "a file that exists is not a
     * file that plays". This is the read-side half, and it remediates records already on the device --
     * nothing else does.
     */
    private suspend fun realCopyFor(id: MediaItemId): LocalCopy? {
        val recorded = (downloadManager.observe(id).first() as? DownloadState.Downloaded) ?: return null
        val file = java.io.File(recorded.localPath)
        if (file.exists() && file.length() > 0) {
            return LocalCopy(
                recorded.localPath,
                recorded.audioOnly,
                skipSegmentsOnDisk.toSkip(id),
                downloadedCaptions.tracksFor(id),
            )
        }
        val why = if (file.exists()) "is empty" else "is missing"
        Diag.warn(
            "playback",
            "${id.value} is recorded as downloaded but ${recorded.localPath} $why — " +
                "ignoring the record and streaming instead",
        )
        return null
    }

    override val listeningNow: Boolean
        get() = pictureRule.listening()

    private fun playsOnAScreen(): Boolean = playbackController.playsOn.value?.showsPictures == true

    private val pictureRule by lazy {
        PictureRule(
            mode = { appPreferences.settings.value.playbackMode },
            metered = { networkHealth.now().metered },
            playsOn = { playbackController.playsOn.value },
        )
    }

    private suspend fun warmTheNextPicture(item: PlayableItem, handle: PlayHandle.Podcast) {
        val server = homeTorrentServer ?: return
        val stream = item.item.mediaUrl ?: return
        if (handle.audioUrl == null || handle.localPath != null) return
        when {
            listeningNow -> Diag.log("torrent", "not warming the picture of ${item.item.id.value}: listening")
            networkHealth.now().metered -> Diag.log(
                "torrent",
                "not warming the picture of ${item.item.id.value}: on metered data"
            )
            else -> server.warmStream(stream)
        }
    }

    /**
     * Whether automatic downloads may run on the connection we are on right now.
     *
     * ONE definition, read by both the downloader and the queue screen's summary — the screen
     * explains why nothing is downloading, and a second copy of this rule would eventually
     * explain the wrong reason.
     */
    override fun autoDownloadAllowedNow(): Boolean = autoDownloadAllowedOn(metered = networkHealth.now().metered)

    val downloadRoom: StateFlow<DownloadRoom> by lazy {
        DownloadRoom.watch(::freeDownloadSpaceBytes)
            .flowOn(Dispatchers.IO)
            .stateIn(applicationScope, SharingStarted.Eagerly, DownloadRoom(freeDownloadSpaceBytes()))
    }

    override val autoDownloadsPausedForRoom: StateFlow<DownloadRoom?> by lazy {
        DownloadRoom.pausedWhile(downloadRoom, appPreferences.settings.map { it.autoDownloadQueue })
            .stateIn(applicationScope, SharingStarted.Eagerly, null)
    }

    private fun autoDownloadAllowedOn(metered: Boolean): Boolean =
        FetchWindow.networkAllows(appPreferences.settings.value.autoDownloadWifiOnly, metered)

    private val dataSaverNotifier by lazy { DataSaverNotifier(context) }

    /**
     * The one "get this ready" routing, shared by the prefetcher and the stall rescue.
     *
     * Defined here rather than inline in both, so a torrent gaining a way to be warmed cannot be
     * picked up by one caller and missed by the other.
     */
    private suspend fun readyAgain(item: PlayableItem) {
        when (val handle = item.handle) {
            // A video's stream URL does not exist until it resolves, so the bytes are nominated
            // HERE, on the far side of the resolution, rather than in preloadBytesOf with the rest.
            is PlayHandle.Video -> videoResolver.prefetch(handle.watchUrl, item.item.sourceId, item.item.titleIsKnown)
                ?.let { resolved ->
                    // ASKED, not guessed. This used to pick a stream by its own rule and disagreed
                    // with the launcher's on every video with a quality ladder, so the bytes were
                    // held and then thrown away — twelve nominations, twelve wasted, in 0.1.390.
                    videoPlaybackLauncher.streamsThatWouldPlay(resolved)?.let { (url, audioUrl) ->
                        nominatePreload(item.item.id, url, audioUrl, videoPlaybackLauncher.captionsFor(resolved, url))
                    }
                }
            is PlayHandle.LocalVideo, is PlayHandle.External, is PlayHandle.Karaoke -> Unit
            is PlayHandle.Podcast -> {
                handle.audioUrl?.let { homeTorrentServer?.warmAudio(it) }
                warmTheNextPicture(item, handle)
            }
        }
        preloadBytesOf(item)
    }

    /**
     * Holds the first seconds of the next item's audio, on Wi-Fi only.
     *
     * Dewi, 2026-08-02: *"defo yes on wifi, but maybe not on mobile please"*. Thirty seconds is flat
     * in TIME and eight times apart in BYTES across the pillars — roughly 0.5MB for a podcast, 8MB
     * for 1080p video — so it is spent only where it is free.
     *
     * `NetworkStatus.look()` errs toward metered when it cannot tell, which is the right way to be wrong for
     * something that spends data.
     */
    private fun preloadBytesOf(item: PlayableItem) {
        // A local copy needs nothing, and a video's URL is not known until it resolves — so this
        // covers exactly what has a playable URL in hand right now.
        // NOT `localPath?.let { null } ?: …` — an elvis cannot tell a deliberate null from an
        // absent one, so that spelling fell straight through and preloaded a file already on
        // the device. Caught by PreloadOnWifiOnlyTest before it shipped.
        val url = item.preloadableUrl() ?: return
        nominatePreload(item.item.id, url)
    }

    /**
     * The one place bytes are actually asked for, so the Wi-Fi gate cannot be bypassed.
     *
     * [itemId] travels with the URL because it is what the preloader releases on — a stream URL is
     * re-signed per resolve and is routinely not the one the item ends up playing, so keying on it
     * meant nothing was ever released. See `PlaybackController.preloadNext`.
     */
    private fun nominatePreload(
        itemId: MediaItemId,
        url: HttpUrl?,
        audioUrl: HttpUrl? = null,
        captions: List<SubtitleTrack> = emptyList(),
    ) {
        if (url == null) return
        if (networkHealth.now().metered) {
            Diag.log("preload", "not preloading $itemId: on metered data")
            return
        }
        playbackController.preloadNext(itemId, url, audioUrl, captions)
    }

    override fun isOffline(): Boolean = !networkHealth.now().online

    override val offlineChanges: Flow<Boolean>
        get() = networkHealth.changes().map { !it.online }.distinctUntilChanged()

    val linkStalls: LinkStallStepper by lazy {
        LinkStallStepper(
            playing = { videoPlaybackLauncher.playingOnTheLink(it) },
            measuredKbps = PlaybackVitals::measuredKbps,
            stepDown = { id, kbps, why -> videoPlaybackLauncher.stepDownForLink(id, kbps, why) },
            announce = { playbackQueue.announce(QueueNotice.PictureSteppedDown(it.text, forTheLink = true)) },
        )
    }

    private fun linkNow(): LinkNow? = PlaybackVitals.measuredKbps()
        ?.takeIf { CastTarget.screen == null }
        ?.let { LinkNow(it, linkStalls.stalledLately()) }

    override val videoPlaybackLauncher: VideoPlaybackLauncher by lazy {
        VideoPlaybackLauncher(
            videoResolver,
            playbackController,
            youTubeWatchHistory,
            playHistory = playHistoryStore,
            audioPreferred = { pictureRule.of(it).isSound },
            preferredMaxHeight = {
                val settings = appPreferences.settings.value
                CastTarget.screen?.maxHeight
                    ?: if (networkHealth.now().metered) settings.cellularMaxHeight else settings.wifiMaxHeight
            },
            choices = streamChoices,
            onResolved = { resolved ->
                playbackQueue.adoptFacts(resolved)
                applicationScope.launch { learnWords(resolved, "a resolved video") }
            },
            background = applicationScope,
            onPlayBegun = { applicationScope.launch { accountResumePositions.refreshAhead() } },
            captionsBeside = CaptionsBeside(
                inAFile = { item -> torrentSubtitles?.forItem(item).orEmpty() },
                ofHomeCopy = { item -> captionsOfHomeCopies.of(item) },
            ),
            playedOn = { targets.queuePlayedOn(playbackController.castTo()) },
            playbackSpeed = { playbackSpeedStore.chosen.value },
            decodeLimits = decodeLimitsStore.load(),
            onDecodeLimitsLearned = decodeLimitsStore::save,
            onPictureChosen = playedPictures::note,
            link = ::linkNow,
        )
    }

    private val decodeLimitsStore by lazy {
        SharedPrefsDecodeLimits(context.getSharedPreferences("totum_decode_limits", Context.MODE_PRIVATE))
    }

    /** Progress the account has not been told about yet; drained by [progressOutboxDrain]. */
    private val accountProgressOutbox: AccountProgressOutbox by lazy {
        RoomAccountProgressOutbox(database.accountProgressOutboxDao())
    }

    private val progressOutboxDrain: ProgressOutboxDrain by lazy {
        ProgressOutboxDrain(accountProgressOutbox, youTubeWatchHistory, applicationScope)
    }

    private val watchHistorySync: WatchHistorySync by lazy {
        WatchHistorySync(
            playbackController,
            accountProgressOutbox,
            progressOutboxDrain,
            applicationScope,
            held = ::reportsHeld,
        )
    }

    /** Everything the account side of a report reads, kept in memory — see the class. */
    private val accountReportValues by lazy {
        AccountReportValues(accountProgressOutbox, reconciledAccountProgress)
    }

    override fun startWatchHistorySync() {
        watchHistorySync.start()
        playedStateRepair.start()
        accountReportValues.start(applicationScope)
        AccountReadsWhileShown(screenShown, accountResumePositions::refresh).start(applicationScope)
        // Whatever the last run could not send goes first; then again whenever the network comes
        // back, which is the moment offline listening can finally be reported. Sampled rather than
        // subscribed because NetworkStatus.awaitOnline returns at once while online, and a kick costs
        // a network round trip per held item, so only a genuine offline-to-online edge earns one.
        progressOutboxDrain.kick()
        applicationScope.launch { jellyfinResumeStore.sendUnsent("the app started") }
        applicationScope.launch {
            var wasOnline = networkHealth.now().online
            while (true) {
                delay(NETWORK_EDGE_SAMPLE_MS)
                val online = networkHealth.now().online
                if (online && !wasOnline) {
                    Diag.log("yt-sync", "network is back — trying to send held progress")
                    progressOutboxDrain.kick()
                    launch { jellyfinResumeStore.sendUnsent("the network is back") }
                }
                wasOnline = online
            }
        }
    }

    override fun refreshSubscriptions() {
        accountSubscriptions.refresh()
    }

    override val accountSubscriptions: AccountSubscriptions by lazy {
        AccountSubscriptions(
            subscriptions = HttpYouTubeSubscriptions(youTubeAccount, innerTubeClient),
            actions = youTubeActions,
            account = youTubeAccount,
            scope = applicationScope,
        )
    }

    override val youTubeAccount: YouTubeAccount by lazy {
        YouTubeAccount(
            auth = HttpYouTubeAuth(httpClient),
            store = SharedPrefsTokenStore(context),
            // Account-scoped, so it must not outlive the account — and this fires on a revoked
            // token as well as on the button, which the account screen could not have done.
            onSignedOut = {
                reconciledAccountProgress.forgetAll()
                // The held tracking URLs carry the OLD account's identity, and a session is
                // reused for the life of the process without revalidation.
                youTubeWatchHistory.forgetSessions()
                accountResumePositions.signedOut()
                SeenProgress.reset()
                // The OUTBOX is deliberately kept. A forced sign-out (a revoked refresh token)
                // is the likely way to get here and is almost always followed by signing back
                // into the SAME account, where clearing would destroy real listening — in
                // Dewi's case 123 updates. The cost of keeping it is that progress recorded
                // under one account would reach a DIFFERENT one if he ever switched; he has
                // one account, so that trade is stated here rather than silently taken.
                Diag.log("yt-sync", "signed out — forgetting every account position acted on")
                homeDownloads.forgetAccount()
            },
        )
    }

    /**
     * The token is supplied as a LAMBDA, not a value: the account is built later in this graph and
     * a token expires anyway, so it is fetched per request. See `Identity` for where it is attached
     * and, more importantly, where it must not be.
     */
    private val innerTubeClient by lazy { InnerTubeClient(httpClient, accountToken = ::searchToken) }

    override val youTubeFeeds: YouTubeFeeds by lazy {
        HttpYouTubeFeeds(youTubeAccount, innerTubeClient)
    }

    override val youTubeComments: YouTubeComments by lazy {
        HttpYouTubeComments(innerTubeClient)
    }

    override val youTubeRelated: YouTubeRelated by lazy {
        HttpYouTubeRelated(innerTubeClient)
    }

    override val youTubeChannel: YouTubeChannel by lazy {
        HttpYouTubeChannel(innerTubeClient)
    }

    override val youTubeActions: YouTubeActions by lazy {
        HttpYouTubeActions(youTubeAccount, innerTubeClient)
    }

    override val youTubePlaylists: YouTubePlaylists by lazy {
        HttpYouTubePlaylists(youTubeAccount, innerTubeClient)
    }

    override val musicCatalogue: YouTubeMusicCatalogue by lazy { HttpYouTubeMusicCatalogue(innerTubeClient) }

    override val musicLibrary: YouTubeMusicLibrary by lazy { HttpYouTubeMusicLibrary(youTubeAccount, innerTubeClient) }

    override val stars: Stars by lazy {
        Stars(localPlaylistStore) { id, title, liked -> musicFavourites.setSongLiked(id, title, liked) }
    }

    override val musicFavourites by lazy {
        MusicFavourites(
            musicLibrary,
            youTubeActions,
            AccountFollows(accountSubscriptions)
        )
    }

    override val musicRadio: MusicRadio by lazy {
        MusicRadio(
            musicCatalogue,
            playbackQueue,
            applicationScope,
            recentActions,
            File(context.filesDir, "radio.txt"),
            notForMe,
            discoverEngine(),
            operations,
            placementChooser,
            variety = { appPreferences.settings.value.radioVariety },
            heard = { HeardSongs { statsLog.all("the radio") }.read() },
        )
    }

    override val pinStore: PinStore by lazy { SharedPrefsPinStore(context) }

    override val recentActions: RecentActions by lazy { SharedPrefsRecentActions(context) }
    override val exploreMode: ExploreMode by lazy { exploreModeFor(this) }
    override val activeModes: StateFlow<List<ActiveMode>> by lazy {
        activeModesFor(this).stateIn(applicationScope, SharingStarted.Eagerly, emptyList())
    }
    override val queueStays: QueueStays by lazy {
        QueueStays(
            after = queueStaysAfter(this, autoAdvancer.staysAfter)
                .stateIn(applicationScope, SharingStarted.WhileSubscribed(), null),
            setAutoPlayNext = appPreferences::setAutoPlayNext,
            goOn = autoAdvancer::goOnAfterAll,
        )
    }

    override val lastRuns: LastRuns by lazy {
        LastRuns(SharedPrefsLastRunStore(context.getSharedPreferences("totum_periodic_jobs", Context.MODE_PRIVATE)))
    }

    override val queueTidy: QueueTidy by lazy {
        QueueTidy(
            playbackQueue,
            playbackProgressStore,
            downloadManager,
            { lockingDownloads.locks.locked.value },
            undoStore = TidyUndoStore(File(context.filesDir, "queue-tidy-undo.json")),
        )
    }

    override val mobileData: MobileDataMeter by lazy {
        MobileDataMeter(
            store = SharedPrefsMobileDataStore(context.getSharedPreferences("totum_mobile_data", Context.MODE_PRIVATE)),
            scope = applicationScope,
            metered = { networkHealth.now().metered },
            limitMb = { appPreferences.settings.value.dataLimitMb },
        ).also { it.start() }
    }

    override val episodeDownloads: EpisodeDownloads by lazy {
        EpisodeDownloads(
            downloadManager,
            applicationScope,
            operations,
            homeDownloads,
            pausedNote = { n -> context.resources.getQuantityString(R.plurals.downloads_batch_paused, n, n) },
            cancel = downloadCancel,
        )
    }

    override val audiobookSearchSource: SearchSource by lazy { ArchiveBookSearchSource(textFetcher) }

    override val yoursSearchSource: SearchSource? by lazy {
        YoursSearchSource(
            onPhone = { downloadManager.observeDownloaded().first() },
            atHome = homeDownloads.takeIf { it.available }?.let { home ->
                {
                    val rows = home.rowsRead.value ?: run {
                        home.refresh("search")
                        home.rowsRead.value
                    }
                    rows?.let { HomeHoldings.Read(it) } ?: HomeHoldings.NotRead
                }
            },
            jellyfin = jellyfin,
        )
    }
    override val bbcSearchSource: SearchSource by lazy { BbcSearchSource(textFetcher) }

    override val audiobookTorrentSource: SearchSource? by lazy {
        homeTorrentServer?.let { TorrentSearchSource(it, category = TorrentCategory.AUDIOBOOKS) }
    }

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
    override val statsLog: StatsLog by lazy { StatsLog(File(context.filesDir, "stats"), applicationScope) }

    private val playedPictures = PlayedPictures()

    override val playStats: PlayStatsRecorder by lazy {
        PlayStatsRecorder(
            controller = playbackController,
            targets = targets.targets,
            health = networkHealth,
            log = statsLog,
            pictures = playedPictures,
            scope = applicationScope,
        )
    }

    override val albumYears by lazy {
        AlbumYears(
            musicCatalogue,
            applicationScope,
            File(context.filesDir, "album-years.txt")
        )
    }
    override val askStateSource: AskStateSource? by lazy {
        AskStateSource(
            AskStatePorts(
                backup = { reading -> backupService.create(includeQueue = false, reading) },
                queue = { playbackQueue.state.value },
                downloaded = { downloadManager.observeDownloaded().first() },
                records = { downloadManager.observeRecords().first() },
                locked = { lockingDownloads.locks.locked.value.mapTo(mutableSetOf()) { it.value } },
                stats = { take -> statsLog.each("a state", PASSED_OVER_STATS, take) },
                trail = { trail.snapshot() },
                channels = {
                    subscribedSources(podcastRepository, accountSubscriptions.channels).first()
                        .filterIsInstance<MediaSource.VideoChannel>().map { it.toBackup(null) }
                },
                appVersion = BuildConfig.VERSION_NAME,
                starredName = STARRED_PLAYLIST_NAME,
                secrets = {
                    val settings = appPreferences.settings.value
                    reportSecrets(settings.homeServerToken, settings.prowlarrApiKey, karaoke.settings.value)
                },
                names = { (karaoke.settings.value.names + myDevices.words.all).toList() },
                hosts = { knownHomeHosts(appPreferences.settings.value.homeServerBase) },
                titleFor = { id, title, author -> aiFeatures.spoilerShield.titleOf(MediaItemId(id), title, author) },
                downloadFacts = { downloadManager.facts().first() },
            ),
        )
    }
    override val askChats: AskChatStore by lazy { FileAskChats(File(context.filesDir, "ask-chats.json")) }
    override val notForMe: NotForMe by lazy { NotForMe(FileNotForMeStore(File(context.filesDir, "not-for-me.json"))) }
    override val moments: Moments by lazy { Moments(FileMomentStore(File(context.filesDir, "moments.json"))) }
    override val itemNotificationActions: ItemNotificationActions by lazy {
        ItemNotificationActions(
            queue = playbackQueue,
            downloads = downloadChooser,
            moments = moments,
            find = { ids -> findNotifiedItems(playbackQueue, downloadManager, ids) },
            momentLabel = { ms -> context.getString(R.string.moment_default_label, formatClock(ms.milliseconds)) },
            reply = { teller.tell(itemActionMessage(context, it)) },
        )
    }

    override val askLatest: AskLatest by lazy {
        AskLatest({ subscribedSources(podcastRepository, accountSubscriptions.channels).first() }, latestUploads::of)
    }

    override val homeAhead: HomeAhead by lazy { HomeAhead(File(context.filesDir, "home-ahead.txt"), applicationScope) }

    override val groupDownloads: GroupDownloads by lazy {
        GroupDownloads.startedFor(
            playbackQueue,
            context,
            applicationScope
        )
    }

    override val pinPlayer: PinPlayer by lazy { pinPlayerOf(this) }
    override val listeningSwitcher: ListeningSwitcher by lazy { listeningSwitcherOf(this) }

    override val homeScreenShortcuts: HomeScreenShortcuts by lazy { HomeScreenShortcuts(context) }

    override val musicAlbumSearchSource: SearchSource by lazy { InnerTubeMusicAlbumSearchSource(musicCatalogue) }

    override val musicArtistSearchSource: SearchSource by lazy { InnerTubeMusicArtistSearchSource(musicCatalogue) }

    override val bellSeenTracker: SeenItemsTracker by lazy {
        SharedPrefsSeenItemsTracker(context, namespace = "bell")
    }

    override val contentRefresher: ContentRefresher by lazy {
        ContentRefresher(
            sources = listOf(
                PodcastSubscriptionItemsSource(podcastRepository),
                YouTubeSubscriptionItemsSource(youTubeFeeds),
            ),
            tracker = SharedPrefsSeenItemsTracker(context, namespace = "notifications"),
        )
    }

    override val subscriptionImporter: SubscriptionImporter by lazy {
        SubscriptionImporter(
            parser = SubscriptionImportParser(),
            exporter = OpmlExporter(),
            podcasts = podcastRepository,
            channels = accountSubscriptions,
            channelResolver = channelRepository,
        )
    }

    private companion object {
        /** How often the network is sampled for an offline-to-online edge; a kick per edge, not per tick. */
        const val NETWORK_EDGE_SAMPLE_MS = 15_000L

        const val HTTP_TIMEOUT_SECONDS = 20L
    }
}

/**
 * The phone's languages, best first — which audio track a video should play in.
 *
 * The whole locale list, not just the first: a phone set to English then Welsh should accept a
 * Welsh original over a French dub. Region is dropped (`en-GB` becomes `en`) because YouTube
 * labels its tracks by region and a track in `en-US` is still the English one.
 */
private fun deviceLanguages(): List<String> {
    val locales = LocaleListCompat.getDefault()
    return (0 until locales.size()).mapNotNull { locales[it]?.language?.ifBlank { null } }.distinct()
}

internal suspend fun recordPlay(
    history: PlayHistoryStore,
    downloads: DownloadManager,
    item: MediaItem,
    kind: MediaKind,
    on: PlayedOn? = null,
) {
    item.karaokeOrNull()?.let {
        history.record(it, on)
        return
    }
    val handle = when (kind) {
        MediaKind.PODCAST -> PlayHandle.Podcast()
        MediaKind.VIDEO -> item.mediaUrl?.takeIf { item.pillar == MediaKind.VIDEO }?.let(PlayHandle::Video)
    }
    handle?.let { history.record(PlayableItem(item, it), on) }
    downloads.noteOpened(item.id)
}

private fun shuffleAllOf(c: DefaultAppContainer): ShuffleAll = ShuffleAll(
    WholeSource(c.shufflePages),
    c.playbackQueue,
    c.recentActions,
    c.statsLog,
    c.randomStarts,
    c.newUploads,
    c.operations,
    c.notForMe,
)

/** Matches the home server's own 180s ceiling for a fan-out indexer search. */
private const val TORRENT_SEARCH_TIMEOUT_SECONDS = 180L
private const val RECENT_LIMIT = 8
private const val BBC_CACHE_MS = 15 * 60 * 1000L
private const val BBC_CACHE_ENTRIES = 40

private fun homeTorrentServerOf(prefs: AppPreferences, httpClient: OkHttpClient): HomeTorrentServer? {
    val settings = prefs.settings.value
    val base = settings.homeServerBase.takeIf { it.isNotBlank() } ?: return null
    return HttpHomeTorrentServer(
        // Its own read timeout, because a torrent search is nothing like the app's other
        // requests: it fans out to every indexer and waits for the slowest. Measured
        // 2026-08-02, one query answered in 10.7s and another was still going at 60s — both
        // well past the 20s that suits a feed fetch, and a cut-off would have looked to the
        // person searching exactly like "no results". Shares the connection pool, so this
        // costs nothing but the setting.
        client = httpClient.newBuilder()
            .readTimeout(TORRENT_SEARCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TORRENT_SEARCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build(),
        base = "https://totum.$base",
        // BOTH read per call, so signing in takes effect immediately rather than after a
        // restart. The key used to be captured here by value, which meant a fresh install
        // built this with no key and never picked up the one sign-in delivered.
        prowlarrApiKey = { prefs.settings.value.takeIf { it.isAt(base) }?.prowlarrApiKey.orEmpty() },
        token = { prefs.settings.value.tokenAt(base) },
        torrentio = Torrentio(httpClient),
        cinemeta = Cinemeta(httpClient),
        apibay = Apibay(httpClient),
    )
}

private fun listeningSwitcherOf(c: DefaultAppContainer) = ListeningSwitcher(
    c.playbackQueue,
    c.playbackController,
    c.recentActions,
    { c.pinPlayer.play(it, "music toggle", ChosenWay.SWITCH) },
    c.applicationScope,
)

private fun pinPlayerOf(c: DefaultAppContainer): PinPlayer = PinPlayer(
    c.playbackQueue,
    c.musicCatalogue,
    c.youTubePlaylists,
    c.musicRadio,
    c.podcastRepository,
    playState = c.playbackProgressStore::playState,
    shuffleAll = c.shuffleAll,
    artistShuffle = c.artistShuffle(),
)

private fun followLiveStarts(c: DefaultAppContainer, context: Context) {
    LiveStartWatcher(
        c.applicationScope,
        c.liveStates,
        check = c.videoResolver::liveCheck,
        operations = c.operations,
        notices = LiveNotifier(context),
        subjectFor = { title -> context.getString(R.string.live_wait_subject, title) },
    ).follow(c.playbackQueue.refusedTaps)
}

private fun announceScreens(c: DefaultAppContainer, client: OkHttpClient, context: Context) {
    val sink = ReportSink(client)
    ScreenAnnouncer(
        c.applicationScope,
        post = { body ->
            withContext(Dispatchers.IO) {
                if (!HomeServerAuth.signedIn()) {
                    Diag.log("screen", "not telling the Pi where the PC screen page is: signed out of the home server")
                    return@withContext false
                }
                runCatching { sink.post(body, "PC screen address") }.getOrElse {
                    Diag.warn("screen", "telling the Pi where the PC screen page is failed", it)
                    false
                }
            }
        },
        identity = { PhoneIdentity(InstallId.get(context), thisDevice()) },
        muted = {
            when {
                !HomeServerAuth.signedIn() -> "not signed in to a home server"
                runningUnderInstrumentation() -> "a test run"
                runningOnAnEmulator() -> "an emulator (its address would replace the phone's)"
                else -> null
            }
        },
    ).follow(
        c.playbackController.screens.map { it.pageUrl },
        c.playbackController.state.map { PhoneNow(it?.wantsToPlay == true, it?.title) },
    )
}

private fun followSkipRequests(c: DefaultAppContainer, context: Context) = c.applicationScope.launch {
    c.musicRadio
    c.randomStarts.follow(c.playbackQueue)
    keepTheQueuesPlace(c.playbackQueue, context, c.applicationScope)
    c.queueSkips.follow(c.playbackController.skipRequests)
    c.applicationScope.launch {
        c.playbackController.itemActionRequests.collect { request ->
            c.itemNotificationActions.perform(
                request.action,
                listOf(request.itemId),
                request.positionMs,
                request.from,
            )
        }
    }
    PictureStallStepper(
        c.applicationScope,
        stepDown = c.videoPlaybackLauncher::stepPictureDown,
        announce = { rung -> c.playbackQueue.announce(QueueNotice.PictureSteppedDown(rung.text)) },
        handled = c.playbackController::pictureStallHandled,
    ).follow(c.playbackController.pictureStalls)
    c.linkStalls.follow(c.applicationScope, c.playbackController.state)
}

private fun startHomeAhead(c: DefaultAppContainer) {
    if (!c.homeDownloads.available) return
    val present = combine(c.homeDownloads.jobsRead, c.downloadManager.observeDownloads()) { home, phone ->
        val onPhone = phone.filterValues { it is DownloadState.Downloaded || it is DownloadState.Downloading }.keys
        home?.let { it.keys + onPhone }
    }
    c.homeAhead.start(c.playbackQueue.state, present, { c.playbackQueue.passOver(it) != null }) {
        c.homeDownloads.start(it, chosenForHome(c.appPreferences.settings.value.downloadChoice), automatic = true)
    }
}

private fun startQueueAutoDownloader(c: DefaultAppContainer) {
    PlaybackTee.attach(languages = c.streamChoices::preferredAudioLanguages) { id ->
        c.playbackController.state.value?.takeIf { it.itemId.value == id }?.let {
            PlayerSpot(it.positionMs, it.durationMs, playing = it.wantsToPlay && !it.hasEnded)
        }
    }
    val holds = streamHolds(
        c.playbackQueue.streamingNow,
        PlaybackTee.teeableNow,
        PlayRoutes.changes,
        PlayRoutes::of,
    )
    QueueAutoDownloader(
        queue = c.playbackQueue.state,
        downloads = c.downloadManager,
        scope = c.applicationScope,
        isEnabled = { c.appPreferences.settings.value.autoDownloadQueue },
        isAllowedOnThisNetwork = {
            c.autoDownloadAllowedNow()
        },
        // The one place pillar routing lives. A torrent has no audio-only fetch — the server's
        // audio is HLS — so an automatic "fetch the audio" would silently pull a whole film.
        fetchesAudioOnly = { it.hasAudioOnlyFetch },
        // NOT the cursor: a peek leaves it at -1 by design, and a peek is how the reported case
        // arose — a Ms Rachel video 52 minutes in, first in a 47-item queue, with no download
        // event at all while the pass ground through a 403ing podcast ahead of it.
        playingNow = { c.playbackQueue.nowPlaying.value?.item?.id },
        heldWhileStreaming = holds.map { (it as? StreamHold.Hold)?.id?.let(::MediaItemId) }.distinctUntilChanged(),
        besideItsStream = holds.map { (it as? StreamHold.Beside)?.let { b -> BesideStream(MediaItemId(b.id), b.why) } }
            .distinctUntilChanged(),
        whyNotTeeable = { PlaybackTee.whyNotTeeable(it.value) },
        groupAllows = c.groupDownloads::allows,
        atHome = { c.homeDownloads.atHome(it) != null },
        groupChoicesChanged = c.groupDownloads.choices,
        fetchWindow = FetchWindow.changes(
            settings = c.appPreferences.settings.map { it.autoDownloadQueue to it.autoDownloadWifiOnly },
            metered = c.networkHealth.changes().map { it.metered }.onStart { emit(c.networkHealth.now().metered) },
            roomShort = c.downloadRoom.map { it.short },
        ),
        room = { DownloadRoom(c.freeDownloadSpaceBytes()) },
    ).start()
}

// Wrapped so extraction reports itself to the global loading bar. This is the slowest
// thing the app does — an embedded Python interpreter plus a JS runtime, ~8s of
// startup on first use — so it is the work most worth telling the user about.
private fun politeEngine(engine: YtDlpEngine, polite: Politeness): YtDlpEngine =
    BusyYtDlpEngine(polite.gated(InteractiveFirstEngine(engine)))

private const val RESCUE_SELF_CHECK_DELAY_MS = 15_000L

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val ENGINE_THREADS = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(16)

private fun startDriveBackups(c: DefaultAppContainer) = startDriveBackups(
    c.applicationScope,
    c.driveBackup,
    c.backupService.changes() + listOf(
        "pins" to c.pinStore.pins,
        "recent" to c.recentActions.recent,
        "settings" to c.appPreferences.settings,
    ),
)

private fun sendDiagnostics(
    reporter: CrashReporter,
    uploader: DiagnosticsUploader,
    note: String,
    screenshots: List<EncodedScreenshot>,
    onDone: (ReportFate) -> Unit,
) {
    val report = reporter.reportDiagnostics(note, screenshots)
    if (report == null) {
        Diag.warn("diagnostics", "dewidebug the report could not be written, so there is nothing to send")
        return onDone(ReportFate.NotWritten)
    }
    // `sendDiagnosticsNow`, not `uploadPending`: somebody tapped a button, so the EMULATOR
    // suppression does not apply — an emulator is where this app gets debugged, and a button
    // that silently did nothing while the UI said so would be worse than the noise it avoided.
    // A test run is still suppressed either way; the flood came through this exact path.
    uploader.sendDiagnosticsNow(report) { outcome -> onDone(outcome.fate(byItself = uploader.retriesByItself())) }
}

private const val TEST_HOLDS_PREFS = "totum_test_holds"
private const val HOLD_YOUTUBE_REPORTS = "hold_youtube_reports"
