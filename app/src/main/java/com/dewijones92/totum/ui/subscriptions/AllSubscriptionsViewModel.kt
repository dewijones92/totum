package com.dewijones92.totum.ui.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.channel.ChannelCheckProgress
import com.dewijones92.totum.data.channel.ChannelCheckSummary
import com.dewijones92.totum.data.channel.ChannelLatestUploads
import com.dewijones92.totum.data.feed.FeedCache
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.subscribedSources
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceActivity
import com.dewijones92.totum.domain.latestUploadFirst
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.innertube.feeds.AccountFeed
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.ui.videos.FeedChoice
import com.dewijones92.totum.ui.videos.cacheKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ChannelCheckWords(val subject: String, val done: (Int, Int) -> String)

class AllSubscriptionsViewModel(
    private val podcasts: PodcastRepository,
    channels: Flow<List<MediaSource.VideoChannel>>,
    private val feedCache: FeedCache,
    private val channelUploads: ChannelLatestUploads? = null,
    private val checkScope: CoroutineScope? = null,
    computation: CoroutineDispatcher = Dispatchers.Default,
    private val unsubscribeChannel: suspend (MediaSource.VideoChannel) -> Boolean = { false },
    private val operations: Operations? = null,
    private val unsubscribing: (Int) -> String = { "$it" },
    private val checkWords: ChannelCheckWords = ChannelCheckWords("") { done, all -> "$done/$all" },
) : ViewModel() {

    fun unsubscribe(sources: List<MediaSource>) {
        if (operations?.isRunning(UNSUBSCRIBE_KEY) == true) {
            return Diag.log(
                "subs",
                "bulk unsubscribe already running; tap ignored"
            )
        }
        (checkScope ?: viewModelScope).launch {
            operations.showing(UNSUBSCRIBE_KEY, unsubscribing(sources.size)) { unsubscribeNow(sources) }
        }
    }

    private suspend fun unsubscribeNow(sources: List<MediaSource>) {
        val channelsFailed = mutableListOf<String>()
        sources.forEach { source ->
            when (source) {
                is MediaSource.PodcastFeed -> podcasts.unsubscribe(source.id)
                is MediaSource.VideoChannel -> if (!unsubscribeChannel(source)) channelsFailed += source.title
            }
        }
        val shows = sources.count { it is MediaSource.PodcastFeed }
        val named = channelsFailed.take(FAILED_NAMED).joinToString(prefix = " [", postfix = "]")
            .takeIf { channelsFailed.isNotEmpty() }.orEmpty()
        Diag.log(
            "subs",
            "bulk unsubscribe: ${sources.size} (shows=$shows channels=${sources.size - shows} " +
                "channelsNotWrittenToAccount=${channelsFailed.size}$named)",
        )
    }

    val checking: StateFlow<ChannelCheckProgress?> = channelUploads?.progress ?: MutableStateFlow(null)

    val held: StateFlow<ChannelCheckSummary.HeldAfterServerErrors?> = (channelUploads?.showHeld ?: flowOf(null))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    private val subscribedChannels = channels

    private val checkedUploads: Flow<List<MediaItem>> = channelUploads?.latest() ?: flowOf(emptyList())

    fun refresh() {
        checkChannels(force = true)
        val scope = checkScope ?: return Diag.log("subs", "pull to refresh: no scope, shows not refreshed")
        scope.launch {
            val report = podcasts.refresh()
            Diag.log(
                "subs",
                "pull to refresh: shows updated=${report.updated.size} failed=${report.failures.size} " +
                    "allFailed=${report.allFailed}",
            )
        }
    }

    fun checkChannels(force: Boolean = false) {
        val uploads = channelUploads ?: return
        val scope = checkScope ?: return
        scope.launch {
            val channels = withTimeoutOrNull(CHANNELS_WAIT_MS) { subscribedChannels.first { it.isNotEmpty() } }
            if (channels == null) {
                Diag.log("subs", "no channel check (force=$force): no subscribed channels after ${CHANNELS_WAIT_MS}ms")
                return@launch
            }
            if (operations?.isRunning(CHECK_KEY) == true) {
                Diag.log("subs", "channel check already on the strip (force=$force): not starting a second")
                return@launch
            }
            val ids = channels.mapNotNull { it.youTubeChannelId }
            Diag.log("subs", "checking ${ids.size} channels for their latest upload (force=$force)")
            showingTheCheck(uploads) { uploads.refresh(ids, force) }
        }
    }

    private suspend fun showingTheCheck(uploads: ChannelLatestUploads, check: suspend () -> ChannelCheckSummary) {
        operations.tracking(CHECK_KEY, OperationKind.TASK, checkWords.subject) { progress ->
            coroutineScope {
                val counting = launch {
                    uploads.progress.filterNotNull().collect {
                        progress?.report(step = it.checked, steps = it.total)
                        progress?.detail(checkWords.done(it.checked, it.total))
                    }
                }
                val summary = check()
                if (summary == ChannelCheckSummary.AlreadyRunning) followTheRunningCheck(uploads)
                counting.cancel()
                OperationEnd.Done((summary as? ChannelCheckSummary.Done)?.due ?: 0)
            }
        }
    }

    private suspend fun followTheRunningCheck(uploads: ChannelLatestUploads) {
        Diag.log("subs", "a background channel check was already running: it is on the strip until it ends")
        try {
            uploads.awaitRunning()
        } catch (cancelled: CancellationException) {
            uploads.stopRunning("cancelled from the progress strip")
            throw cancelled
        }
    }

    private val cachedVideos: Flow<List<MediaItem>> = flow { emit(feedCache.items(SUBSCRIPTIONS_FEED.cacheKey())) }

    val sources: StateFlow<List<SourceActivity>?> = combine(
        subscribedSources(podcasts, channels),
        podcasts.observeEpisodes(),
        combine(cachedVideos, checkedUploads) { cached, checked -> cached + checked },
    ) { subscribed, episodes, videos ->
        latestUploadFirst(subscribed, episodes + videos).also { ranked ->
            val shows = subscribed.count { it is MediaSource.PodcastFeed }
            describe(ranked, shows, subscribed.size - shows, videos.size)
        }
    }
        .flowOn(computation)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    private var lastDescription: String? = null

    private fun describe(ranked: List<SourceActivity>, shows: Int, channels: Int, videos: Int) {
        val dated = ranked.count { it.latest != null }
        val top = ranked.take(TOP_LOGGED).joinToString { "\"${it.source.title}\"@${it.latest?.publishedAt ?: "none"}" }
        val liveByStoredKind = ranked.count {
            val kind = it.latest?.contentKind
            kind == MediaContentKind.LIVE || kind == MediaContentKind.WAS_LIVE
        }
        val line = "all subscriptions: shows=$shows channels=$channels videoUploadsKnown=$videos " +
            "withADatedUpload=$dated/${ranked.size} latestStoredAsLiveOrWasLive=$liveByStoredKind top=[$top]"
        if (checking.value == null && line != lastDescription) {
            lastDescription = line
            Diag.log("subs", line)
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val TOP_LOGGED = 3
        private const val FAILED_NAMED = 5
        private val SUBSCRIPTIONS_FEED = FeedChoice.Account(AccountFeed.SUBSCRIPTIONS)
        private const val CHANNELS_WAIT_MS = 10_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val resources = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]?.resources
                AllSubscriptionsViewModel(
                    podcasts = container.podcastRepository,
                    channels = container.accountSubscriptions.channels,
                    feedCache = container.feedCache,
                    channelUploads = container.channelLatestUploads,
                    checkScope = container.applicationScope,
                    unsubscribeChannel = { container.accountSubscriptions.setSubscribed(it, subscribed = false) },
                    operations = container.operations,
                    unsubscribing = { n -> resources?.getQuantityString(R.plurals.unsubscribing, n, n) ?: "$n" },
                    checkWords = ChannelCheckWords(
                        resources?.getString(R.string.all_subscriptions_checking).orEmpty(),
                    ) { done, all ->
                        resources?.getQuantityString(R.plurals.all_subscriptions_checked, all, done, all)
                            ?: "$done/$all"
                    },
                )
            }
        }
    }
}

private const val UNSUBSCRIBE_KEY = "bulk-unsubscribe"
private const val CHECK_KEY = "channel-check"
