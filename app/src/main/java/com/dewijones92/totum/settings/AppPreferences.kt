package com.dewijones92.totum.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.BuildConfig
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.domain.decodeSourceSkips
import com.dewijones92.totum.domain.encodeSourceSkips
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.DEFAULT_CAPTION_LANGUAGE
import com.dewijones92.totum.playback.SilenceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * User settings, exposed as a [StateFlow] so the UI reacts to changes.
 *
 * The quality values are *caps* (a max height): playback picks the best stream
 * that doesn't exceed the cap for the current network, so mobile data is saved
 * without forcing a lower quality than needed on Wi-Fi. [UNCAPPED] means "best".
 */
/**
 * Whether videos play with the picture. Situational rather than per-item — wanting
 * audio is about what you're doing ("washing up"), not about a particular video — so
 * it's one global mode rather than a property remembered per video.
 */
enum class PlaybackMode {
    /** Video on Wi-Fi, audio on mobile data. The default, and why the data warning is rarely needed. */
    AUTO,

    /** Everything plays audio-only, preferring a downloaded copy. */
    AUDIO,

    /** Videos play with the picture. */
    VIDEO,
}

/**
 * Whether we are LISTENING right now — the one answer, for behaviour and for what a row says.
 *
 * It exists because the question was being asked three times and one answer was right. Playback asked
 * `AppContainer.audioPlaybackPreferred()`, which resolves [PlaybackMode.AUTO] against the network;
 * `MediaItemActions.audioMode` and `ShortsReelScreen` each hand-rolled `mode == AUDIO` instead. AUTO is
 * the shipped default, so on mobile data the app played audio while every row offered "Listen only" and
 * never offered the picture back — a label that says the opposite of what is happening, on defaults.
 *
 * Pure and named so it can be tested and so a fourth caller cannot get it wrong.
 */
public fun listeningIn(mode: PlaybackMode, onMeteredNetwork: Boolean): Boolean = when (mode) {
    PlaybackMode.AUDIO -> true
    PlaybackMode.VIDEO -> false
    PlaybackMode.AUTO -> onMeteredNetwork
}

// One method per preference, so the count tracks how many settings exist rather than any
// complexity. Splitting a settings interface to satisfy a counter would scatter one concept
// across several types for no reader's benefit.
@Suppress("TooManyFunctions")
interface AppPreferences {
    val settings: StateFlow<Settings>
    fun setWifiMaxHeight(height: Int)
    fun setCellularMaxHeight(height: Int)
    fun setAutoPlayNext(enabled: Boolean)

    /** Experimental: resolve and stream over SABR instead of extracting. Off by default. */
    fun setSabrPlayback(enabled: Boolean)

    /** Another address drops the token of the one before: no other server is to see it. */
    fun setHomeServer(base: String, prowlarrApiKey: String)

    /** Stores the token a sign-in returned. Never logged. */
    fun setHomeServerToken(token: String)
    fun setAutoDownloadQueue(enabled: Boolean)
    fun setAutoDownloadWifiOnly(enabled: Boolean)
    fun setDownloadChoice(choice: DownloadChoice?)
    fun setDownloadPlace(place: DownloadPlace?)
    fun setPlayPlacement(placement: PlayPlacement)
    fun setRadioVariety(variety: RadioVariety)
    fun setShuffleIncludeShorts(include: Boolean)
    fun setShuffleRandomStarts(randomStarts: Boolean)
    fun setCopyHomeOnWifi(enabled: Boolean)
    fun setAskWhoTalks(enabled: Boolean)
    fun setLabelsWhileCharging(enabled: Boolean)

    fun setSharePlaylists(enabled: Boolean)
    fun setPlaybackMode(mode: PlaybackMode)
    fun setMediaFilter(filter: MediaFilter)

    /** Which SponsorBlock categories are skipped, in playback and in downloads alike. */
    fun setSkipCategories(categories: Set<SkipCategory>)
    fun setSilenceMode(mode: SilenceMode)
    fun setFeedHiddenUntilAsked(hidden: Boolean)
    fun setGaplessQueue(enabled: Boolean)

    fun setExploreByDefault(enabled: Boolean)
    fun setExploreCap(cap: Int)
    fun setRewindOnResume(enabled: Boolean)
    fun setSilentTailEnds(enabled: Boolean)
    fun setCaptions(choice: CaptionChoice)
    fun setSecondCaptionLanguage(language: String?)
    fun setInboxAll(enabled: Boolean)
    fun setInboxSource(source: SourceId, enabled: Boolean)
    fun setGroupNotifications(group: String, enabled: Boolean)
    fun setSwitchOffWhenTimerEnds(targetId: String, enabled: Boolean)
    fun setYouTubeUploadAlerts(enabled: Boolean)
    fun setPodcastEpisodeAlerts(enabled: Boolean)
    fun setSourceSkips(source: SourceId, skips: SourceSkips)
    fun setRepeatMode(mode: RepeatMode)
    fun setTidyQueue(enabled: Boolean)
    fun setTidyAfterDays(days: Int)
    fun setDataLimitMb(megabytes: Int)
    fun setSendReportsToHome(enabled: Boolean)
    fun setReportGesture(enabled: Boolean)

    data class Settings(
        val wifiMaxHeight: Int = DEFAULT_WIFI_MAX_HEIGHT,
        val cellularMaxHeight: Int = DEFAULT_CELLULAR_MAX_HEIGHT,
        /** Whether the queue advances when an item ends. On by default. */
        val autoPlayNext: Boolean = true,
        /**
         * Resolve and stream over YouTube's own SABR protocol instead of extracting with
         * yt-dlp. **Off by default and experimental.**
         *
         * The prize is real — a `/player` call answers in ~150ms where an extraction costs 2-4
         * seconds on a phone — but SABR is asked for a media TIME rather than a byte offset, so
         * this cannot seek yet. Off by default because a fast start that cannot scrub is a
         * worse app, and behind a switch because the only way to find the next problem is to
         * use it.
         */
        val sabrPlayback: Boolean = false,
        /**
         * The home server's domain, e.g. `333133333.xyz`, from which `prowlarr.` and
         * `torrserver.` are derived.
         *
         * Blank disables torrent search entirely rather than showing a broken feature: with no
         * server there is nothing to search, and an error message for something never set up is
         * worse than the thing simply not being there.
         */
        val homeServerBase: String = "",
        /** Prowlarr's API key. The gate protects the endpoint; this identifies the caller. */
        val prowlarrApiKey: String = "",
        /**
         * The token the home server issued after a Google sign-in, replayed on every request.
         *
         * Obtained by opening the server's sign-in page in a browser, which deep-links back into
         * the app carrying it — the app cannot hold an oauth2-proxy cookie, because Google
         * refuses sign-in in a WebView and a Custom Tab's cookies live in Chrome.
         */
        val homeServerToken: String = "",
        /** Whether queued items have their audio fetched for offline listening. */
        val autoDownloadQueue: Boolean = true,
        /**
         * Restricts automatic downloads to Wi-Fi. **Off by default** (Dewi, 2026-08-02).
         *
         * It defaulted ON, which quietly made "everything in the queue is available offline"
         * untrue exactly when it mattered — away from home, on mobile data, the downloader did
         * nothing and said nothing. A queue that is only ready when you did not need it is not
         * ready. The setting stays for whoever wants it, and the queue now states plainly when
         * it is what is holding things up.
         */
        val autoDownloadWifiOnly: Boolean = false,
        val playbackMode: PlaybackMode = PlaybackMode.AUTO,
        val downloadChoice: DownloadChoice? = null,
        val downloadPlace: DownloadPlace? = null,
        val playPlacement: PlayPlacement = PlayPlacement.DEFAULT,
        val radioVariety: RadioVariety = RadioVariety.DEFAULT,
        val shuffleIncludeShorts: Boolean = false,
        val shuffleRandomStarts: Boolean = false,
        val copyHomeOnWifi: Boolean = false,
        /** The AI at home may read short pieces of transcripts, to tell whether several people talk (ADR 343). */
        val askWhoTalks: Boolean = true,
        /** Descriptions and more transcripts are read while it charges and nobody uses it (ADR 343). */
        val labelsWhileCharging: Boolean = true,
        val sharePlaylists: Boolean = true,
        /**
         * Which items feeds show, by progress. Global rather than per-feed: "hide what I have
         * finished" is a preference about how you read, not about one subscription, and a
         * per-feed version would need a setting per feed for a choice nobody varies.
         */
        val mediaFilter: MediaFilter = MediaFilter.ALL,
        /** SponsorBlock categories to skip; see SponsorBlockSegmentSource.DEFAULT_CATEGORIES. */
        val skipCategories: Set<SkipCategory> = SponsorBlockSegmentSource.DEFAULT_CATEGORIES,
        val silenceMode: SilenceMode = SilenceMode.DEFAULT,
        val feedHiddenUntilAsked: Boolean = true,
        val gaplessQueue: Boolean = true,
        val exploreByDefault: Boolean = false,
        val exploreCap: Int = 0,
        val rewindOnResume: Boolean = true,
        val silentTailEnds: Boolean = true,
        val captions: CaptionChoice = CaptionChoice(),
        val secondCaptionLanguage: String? = null,
        val inboxAll: Boolean = false,
        val inboxSources: Set<String> = emptySet(),
        val quietGroups: Set<String> = emptySet(),
        val switchOffTargets: Set<String> = emptySet(),
        val youTubeUploadAlerts: Boolean = true,
        val podcastEpisodeAlerts: Boolean = true,
        val sourceSkips: Map<SourceId, SourceSkips> = emptyMap(),
        val repeatMode: RepeatMode = RepeatMode.OFF,
        val tidyQueue: Boolean = true,
        val tidyAfterDays: Int = DEFAULT_TIDY_AFTER_DAYS,
        val dataLimitMb: Int = 0,
        val sendReportsToHome: Boolean = true,
        val reportGesture: Boolean = true,
    ) {
        /**
         * The token for a part that was built with [base] and lives as long as the app does. Once another address is
         * set it gets none, because the token of the new server is not for the old one.
         */
        fun tokenAt(base: String): String = if (isAt(base)) homeServerToken else ""

        fun isAt(base: String): Boolean = base.trim().equals(homeServerBase, ignoreCase = true)

        /** [homeServerToken] belongs to the server that gave it, so another address starts without one. */
        fun withHomeServer(base: String, prowlarrApiKey: String): Settings = copy(
            homeServerBase = base.trim(),
            prowlarrApiKey = prowlarrApiKey.trim(),
            homeServerToken = tokenAt(base),
        )
    }

    companion object {
        /** A cap meaning "no limit — pick the best". */
        const val UNCAPPED: Int = Int.MAX_VALUE
        const val DEFAULT_WIFI_MAX_HEIGHT: Int = 1080
        const val DEFAULT_CELLULAR_MAX_HEIGHT: Int = 480
        const val DEFAULT_TIDY_AFTER_DAYS: Int = 14
    }
}

/** SharedPreferences-backed [AppPreferences]; settings are tiny, so reads are synchronous. */
// One setter per preference, so the count tracks the number of settings rather than any
// complexity — and the home-server pair is deliberately ONE method because an address without a
// key cannot search and a key without an address has nothing to search.
@Suppress("TooManyFunctions")
class SharedPrefsAppPreferences(context: Context, prefsName: String = "totum_settings") : AppPreferences {

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        AppPreferences.Settings(
            wifiMaxHeight = prefs.getInt(KEY_WIFI, AppPreferences.DEFAULT_WIFI_MAX_HEIGHT),
            cellularMaxHeight = prefs.getInt(KEY_CELLULAR, AppPreferences.DEFAULT_CELLULAR_MAX_HEIGHT),
            autoPlayNext = prefs.getBoolean(KEY_AUTOPLAY, true),
            sabrPlayback = prefs.getBoolean(KEY_SABR, false),
            // Falls back to the host baked in at build time, so torrents need no setup at all:
            // install, sign in with Google, done. A value typed in Settings still wins, which is
            // what makes a different server testable without a rebuild.
            homeServerBase = prefs.getString(KEY_HOME_SERVER, "")
                .orEmpty().ifBlank { BuildConfig.HOME_SERVER },
            prowlarrApiKey = prefs.getString(KEY_PROWLARR_KEY, "").orEmpty(),
            homeServerToken = prefs.getString(KEY_HOME_TOKEN, "").orEmpty(),
            autoDownloadQueue = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true),
            autoDownloadWifiOnly = prefs.getBoolean(KEY_AUTO_DOWNLOAD_WIFI, false),
            downloadChoice = DownloadChoice.parse(prefs.getString(KEY_DOWNLOAD_CHOICE, null)),
            downloadPlace = DownloadPlace.parse(prefs.getString(KEY_DOWNLOAD_PLACE, null)),
            playPlacement = PlayPlacement.fromStored(prefs.getString(KEY_PLAY_PLACEMENT, null)),
            radioVariety = RadioVariety.fromStored(prefs.getString(KEY_RADIO_VARIETY, null)),
            shuffleIncludeShorts = prefs.getBoolean(KEY_SHUFFLE_INCLUDE_SHORTS, false),
            shuffleRandomStarts = prefs.getBoolean(KEY_SHUFFLE_RANDOM_STARTS, false),
            copyHomeOnWifi = prefs.getBoolean(KEY_COPY_HOME_ON_WIFI, false),
            askWhoTalks = prefs.getBoolean(KEY_ASK_WHO_TALKS, true),
            labelsWhileCharging = prefs.getBoolean(KEY_LABELS_WHILE_CHARGING, true),
            sharePlaylists = prefs.getBoolean(KEY_SHARE_PLAYLISTS, true),
            playbackMode = prefs.getString(KEY_PLAYBACK_MODE, null)
                ?.let { name -> runCatching { PlaybackMode.valueOf(name) }.getOrNull() }
                ?: PlaybackMode.AUTO,
            mediaFilter = prefs.getString(KEY_MEDIA_FILTER, null)
                ?.let { name -> runCatching { MediaFilter.valueOf(name) }.getOrNull() }
                ?: MediaFilter.ALL,
            // An unknown id (a preference written by a newer build) is dropped rather
            // than crashing; absent entirely means "never chosen", so use the defaults.
            skipCategories = prefs.getStringSet(KEY_SKIP_CATEGORIES, null)
                ?.mapNotNullTo(mutableSetOf()) { SkipCategory.fromId(it) }
                ?: SponsorBlockSegmentSource.DEFAULT_CATEGORIES,
            silenceMode = SilenceMode.fromStoredName(prefs.getString(KEY_SILENCE_MODE, null)),
            feedHiddenUntilAsked = prefs.getBoolean(KEY_FEED_HIDDEN, true),
            gaplessQueue = prefs.getBoolean(KEY_GAPLESS, true),
            exploreByDefault = prefs.getBoolean(KEY_EXPLORE, false),
            exploreCap = prefs.getInt(KEY_EXPLORE_CAP, 0),
            rewindOnResume = prefs.getBoolean(KEY_REWIND, true),
            silentTailEnds = prefs.getBoolean(KEY_SILENT_TAIL, true),
            captions = CaptionChoice(
                on = prefs.getBoolean(KEY_CAPTIONS_ON, true),
                language = prefs.getString(KEY_CAPTION_LANGUAGE, null) ?: DEFAULT_CAPTION_LANGUAGE,
            ),
            secondCaptionLanguage = prefs.getString(KEY_SECOND_CAPTION_LANGUAGE, null)?.takeIf { it.isNotBlank() },
            inboxAll = prefs.getBoolean(KEY_INBOX_ALL, false),
            inboxSources = prefs.getStringSet(KEY_INBOX_SOURCES, null).orEmpty().toSet(),
            quietGroups = prefs.getStringSet(KEY_QUIET_GROUPS, null).orEmpty().toSet(),
            switchOffTargets = prefs.getStringSet(KEY_SWITCH_OFF_TARGETS, null).orEmpty().toSet(),
            youTubeUploadAlerts = prefs.getBoolean(KEY_YOUTUBE_ALERTS, true),
            podcastEpisodeAlerts = prefs.getBoolean(KEY_PODCAST_ALERTS, true),
            sourceSkips = decodeSourceSkips(prefs.getString(KEY_SOURCE_SKIPS, null)),
            repeatMode = prefs.getString(KEY_REPEAT, null)
                ?.let { saved -> RepeatMode.entries.firstOrNull { it.name == saved } } ?: RepeatMode.OFF,
            tidyQueue = prefs.getBoolean(KEY_TIDY_QUEUE, true),
            tidyAfterDays = prefs.getInt(KEY_TIDY_AFTER_DAYS, AppPreferences.DEFAULT_TIDY_AFTER_DAYS),
            dataLimitMb = prefs.getInt(KEY_DATA_LIMIT_MB, 0),
            sendReportsToHome = prefs.getBoolean(KEY_SEND_REPORTS_HOME, true),
            reportGesture = prefs.getBoolean(KEY_REPORT_GESTURE, true),
        ),
    )
    init {
        val stored = _settings.value.skipCategories
        withEndcardsOnce(stored, prefs.getBoolean(KEY_ENDCARDS_DEFAULT, false))?.let { added ->
            Diag.log(
                "settings",
                "skipCategories: endcards/credits switched on once (now on by default); " +
                    "was ${stored.map { it.id }.sorted()}"
            )
            prefs.edit { putStringSet(KEY_SKIP_CATEGORIES, added.mapTo(mutableSetOf()) { it.id }) }
            _settings.update { it.copy(skipCategories = added) }
        }
        prefs.edit { putBoolean(KEY_ENDCARDS_DEFAULT, true) }
    }

    override val settings: StateFlow<AppPreferences.Settings> = _settings.asStateFlow()

    override fun setWifiMaxHeight(height: Int): Unit =
        change("wifiMaxHeight", height, { putInt(KEY_WIFI, height) }) { it.copy(wifiMaxHeight = height) }

    override fun setCellularMaxHeight(height: Int): Unit =
        change("cellularMaxHeight", height, { putInt(KEY_CELLULAR, height) }) {
            it.copy(cellularMaxHeight = height)
        }

    override fun setAutoPlayNext(enabled: Boolean): Unit =
        change("autoPlayNext", enabled, { putBoolean(KEY_AUTOPLAY, enabled) }) { it.copy(autoPlayNext = enabled) }

    override fun setSabrPlayback(enabled: Boolean): Unit =
        change("sabrPlayback", enabled, { putBoolean(KEY_SABR, enabled) }) { it.copy(sabrPlayback = enabled) }

    /**
     * Set together, because half of it is useless: an address without a key cannot search, and a
     * key without an address has nothing to search. The key is NOT logged.
     */
    override fun setHomeServer(base: String, prowlarrApiKey: String) {
        val next = settings.value.withHomeServer(base, prowlarrApiKey)
        if (next.homeServerToken != settings.value.homeServerToken) {
            Diag.log("settings", "dewidebug another home server: this device's sign-in to the one before is dropped")
        }
        change(
            "homeServer",
            base.ifBlank { "(none)" },
            {
                putString(KEY_HOME_SERVER, next.homeServerBase)
                putString(KEY_PROWLARR_KEY, next.prowlarrApiKey)
                putString(KEY_HOME_TOKEN, next.homeServerToken)
            },
        ) { it.withHomeServer(base, prowlarrApiKey) }
    }

    override fun setHomeServerToken(token: String): Unit = change(
        // The VALUE is never logged; whether one exists is, because "signed in?" is the first
        // question when nothing works.
        "homeServerToken",
        if (token.isBlank()) "(cleared)" else "(set)",
        { putString(KEY_HOME_TOKEN, token.trim()) },
    ) { it.copy(homeServerToken = token.trim()) }

    override fun setAutoDownloadQueue(enabled: Boolean): Unit =
        change("autoDownloadQueue", enabled, { putBoolean(KEY_AUTO_DOWNLOAD, enabled) }) {
            it.copy(autoDownloadQueue = enabled)
        }

    override fun setAutoDownloadWifiOnly(enabled: Boolean): Unit =
        change("autoDownloadWifiOnly", enabled, { putBoolean(KEY_AUTO_DOWNLOAD_WIFI, enabled) }) {
            it.copy(autoDownloadWifiOnly = enabled)
        }

    override fun setDownloadChoice(choice: DownloadChoice?): Unit =
        change("downloadChoice", choice?.stored ?: "ask", {
            if (choice == null) remove(KEY_DOWNLOAD_CHOICE) else putString(KEY_DOWNLOAD_CHOICE, choice.stored)
        }) { it.copy(downloadChoice = choice) }

    override fun setDownloadPlace(place: DownloadPlace?): Unit =
        change("downloadPlace", place?.stored ?: "ask", {
            if (place == null) remove(KEY_DOWNLOAD_PLACE) else putString(KEY_DOWNLOAD_PLACE, place.stored)
        }) { it.copy(downloadPlace = place) }

    override fun setPlayPlacement(placement: PlayPlacement): Unit =
        change("playPlacement", placement.name, { putString(KEY_PLAY_PLACEMENT, placement.name) }) {
            it.copy(playPlacement = placement)
        }

    override fun setRadioVariety(variety: RadioVariety): Unit =
        change("radioVariety", variety.name, { putString(KEY_RADIO_VARIETY, variety.name) }) {
            it.copy(radioVariety = variety)
        }

    override fun setShuffleIncludeShorts(include: Boolean): Unit =
        change("shuffleIncludeShorts", include, { putBoolean(KEY_SHUFFLE_INCLUDE_SHORTS, include) }) {
            it.copy(shuffleIncludeShorts = include)
        }

    override fun setShuffleRandomStarts(randomStarts: Boolean): Unit =
        change("shuffleRandomStarts", randomStarts, { putBoolean(KEY_SHUFFLE_RANDOM_STARTS, randomStarts) }) {
            it.copy(shuffleRandomStarts = randomStarts)
        }

    override fun setAskWhoTalks(enabled: Boolean): Unit =
        change("askWhoTalks", enabled, { putBoolean(KEY_ASK_WHO_TALKS, enabled) }) { it.copy(askWhoTalks = enabled) }

    override fun setLabelsWhileCharging(enabled: Boolean): Unit =
        change("labelsWhileCharging", enabled, { putBoolean(KEY_LABELS_WHILE_CHARGING, enabled) }) {
            it.copy(labelsWhileCharging = enabled)
        }

    override fun setCopyHomeOnWifi(enabled: Boolean): Unit =
        change("copyHomeOnWifi", enabled, { putBoolean(KEY_COPY_HOME_ON_WIFI, enabled) }) {
            it.copy(copyHomeOnWifi = enabled)
        }

    override fun setSharePlaylists(enabled: Boolean): Unit =
        change("sharePlaylists", enabled, { putBoolean(KEY_SHARE_PLAYLISTS, enabled) }) {
            it.copy(sharePlaylists = enabled)
        }

    override fun setSkipCategories(categories: Set<SkipCategory>): Unit =
        change("skipCategories", categories.map { it.id }.sorted(), {
            putStringSet(KEY_SKIP_CATEGORIES, categories.mapTo(mutableSetOf()) { it.id })
        }) { it.copy(skipCategories = categories) }

    override fun setPlaybackMode(mode: PlaybackMode): Unit =
        change("playbackMode", mode, { putString(KEY_PLAYBACK_MODE, mode.name) }) {
            it.copy(playbackMode = mode)
        }

    override fun setMediaFilter(filter: MediaFilter): Unit =
        change("mediaFilter", filter, { putString(KEY_MEDIA_FILTER, filter.name) }) {
            it.copy(mediaFilter = filter)
        }

    override fun setSilenceMode(mode: SilenceMode): Unit =
        change("silenceMode", mode, { putString(KEY_SILENCE_MODE, mode.name) }) { it.copy(silenceMode = mode) }

    override fun setFeedHiddenUntilAsked(hidden: Boolean): Unit =
        change("feedHiddenUntilAsked", hidden, { putBoolean(KEY_FEED_HIDDEN, hidden) }) {
            it.copy(feedHiddenUntilAsked = hidden)
        }

    override fun setGaplessQueue(enabled: Boolean): Unit =
        change("gaplessQueue", enabled, { putBoolean(KEY_GAPLESS, enabled) }) { it.copy(gaplessQueue = enabled) }

    override fun setExploreByDefault(enabled: Boolean): Unit =
        change(
            "exploreByDefault",
            enabled,
            { putBoolean(KEY_EXPLORE, enabled) }
        ) { it.copy(exploreByDefault = enabled) }

    override fun setExploreCap(cap: Int): Unit =
        change("exploreCap", cap, { putInt(KEY_EXPLORE_CAP, cap) }) { it.copy(exploreCap = cap) }

    override fun setRewindOnResume(enabled: Boolean): Unit =
        change("rewindOnResume", enabled, { putBoolean(KEY_REWIND, enabled) }) { it.copy(rewindOnResume = enabled) }

    override fun setSilentTailEnds(enabled: Boolean): Unit =
        change(
            "silentTailEnds",
            enabled,
            { putBoolean(KEY_SILENT_TAIL, enabled) }
        ) { it.copy(silentTailEnds = enabled) }

    override fun setCaptions(choice: CaptionChoice): Unit =
        change("captions", "${if (choice.on) "on" else "off"} in ${choice.language}", {
            putBoolean(KEY_CAPTIONS_ON, choice.on)
            putString(KEY_CAPTION_LANGUAGE, choice.language)
        }) { it.copy(captions = choice) }

    override fun setSecondCaptionLanguage(language: String?): Unit =
        change("secondCaptionLanguage", language ?: "off", {
            putString(KEY_SECOND_CAPTION_LANGUAGE, language)
        }) { it.copy(secondCaptionLanguage = language) }

    override fun setTidyQueue(enabled: Boolean): Unit =
        change("tidyQueue", enabled, { putBoolean(KEY_TIDY_QUEUE, enabled) }) { it.copy(tidyQueue = enabled) }

    override fun setTidyAfterDays(days: Int): Unit =
        change("tidyAfterDays", days, { putInt(KEY_TIDY_AFTER_DAYS, days) }) { it.copy(tidyAfterDays = days) }

    override fun setDataLimitMb(megabytes: Int): Unit =
        change("dataLimitMb", megabytes, { putInt(KEY_DATA_LIMIT_MB, megabytes) }) {
            it.copy(dataLimitMb = megabytes)
        }

    override fun setSendReportsToHome(enabled: Boolean): Unit =
        change("sendReportsToHome", enabled, { putBoolean(KEY_SEND_REPORTS_HOME, enabled) }) {
            it.copy(sendReportsToHome = enabled)
        }

    override fun setReportGesture(enabled: Boolean): Unit =
        change("reportGesture", enabled, { putBoolean(KEY_REPORT_GESTURE, enabled) }) {
            it.copy(reportGesture = enabled)
        }

    override fun setInboxAll(enabled: Boolean): Unit =
        change("inboxAll", enabled, { putBoolean(KEY_INBOX_ALL, enabled) }) { it.copy(inboxAll = enabled) }

    override fun setInboxSource(source: SourceId, enabled: Boolean) {
        val now = _settings.value.inboxSources.let { if (enabled) it + source.value else it - source.value }
        change("inboxSources", "${source.value} -> $enabled (${now.size} source(s))", {
            putStringSet(KEY_INBOX_SOURCES, now)
        }) { it.copy(inboxSources = now) }
    }

    override fun setGroupNotifications(group: String, enabled: Boolean) {
        val now = _settings.value.quietGroups.let { if (enabled) it - group else it + group }
        change("quietGroups", "$group notifications -> $enabled (${now.size} quiet)", {
            putStringSet(KEY_QUIET_GROUPS, now)
        }) { it.copy(quietGroups = now) }
    }

    override fun setSwitchOffWhenTimerEnds(targetId: String, enabled: Boolean) {
        val now = _settings.value.switchOffTargets.let { if (enabled) it + targetId else it - targetId }
        change("switchOffTargets", "$targetId switch off when the timer ends -> $enabled (${now.size} target(s))", {
            putStringSet(KEY_SWITCH_OFF_TARGETS, now)
        }) { it.copy(switchOffTargets = now) }
    }

    override fun setYouTubeUploadAlerts(enabled: Boolean): Unit =
        change("youTubeUploadAlerts", enabled, { putBoolean(KEY_YOUTUBE_ALERTS, enabled) }) {
            it.copy(youTubeUploadAlerts = enabled)
        }

    override fun setPodcastEpisodeAlerts(enabled: Boolean): Unit =
        change("podcastEpisodeAlerts", enabled, { putBoolean(KEY_PODCAST_ALERTS, enabled) }) {
            it.copy(podcastEpisodeAlerts = enabled)
        }

    override fun setSourceSkips(source: SourceId, skips: SourceSkips) {
        val all = (_settings.value.sourceSkips + (source to skips)).filterValues { !it.isEmpty }
        change(
            "sourceSkips",
            "${source.value} intro=${skips.introEndMs?.let { "${it}ms" } ?: "not set"} " +
                "outro=${skips.outroLengthMs?.let { "${it}ms" } ?: "not set"} (${all.size} source(s) set)",
            { putString(KEY_SOURCE_SKIPS, encodeSourceSkips(all)) },
        ) { it.copy(sourceSkips = all) }
    }

    override fun setRepeatMode(mode: RepeatMode): Unit =
        change("repeatMode", mode, { putString(KEY_REPEAT, mode.name) }) { it.copy(repeatMode = mode) }

    /**
     * One path for every setting: persist, publish, and record it. A settings change is
     * often the answer to "it started behaving differently" — a report that lists the
     * current values cannot say *when* one of them changed, or that it changed at all.
     */
    private inline fun change(
        name: String,
        value: Any,
        write: SharedPreferences.Editor.() -> Unit,
        update: (AppPreferences.Settings) -> AppPreferences.Settings,
    ) {
        prefs.edit { write() }
        _settings.update(update)
        Diag.log("settings", "$name -> $value")
    }

    private companion object {
        const val KEY_WIFI = "wifi_max_height"
        const val KEY_CELLULAR = "cellular_max_height"
        const val KEY_AUTOPLAY = "auto_play_next"
        const val KEY_SABR = "sabr_playback"
        const val KEY_HOME_SERVER = "home_server_base"
        const val KEY_PROWLARR_KEY = "prowlarr_api_key"
        const val KEY_HOME_TOKEN = "home_server_token"
        const val KEY_AUTO_DOWNLOAD = "auto_download_queue"
        const val KEY_AUTO_DOWNLOAD_WIFI = "auto_download_wifi_only"
        const val KEY_PLAYBACK_MODE = "playback_mode"
        const val KEY_DOWNLOAD_CHOICE = "download_choice"
        const val KEY_DOWNLOAD_PLACE = "download_place"
        const val KEY_PLAY_PLACEMENT = "play_placement"
        const val KEY_RADIO_VARIETY = "radio_variety"
        const val KEY_SHUFFLE_INCLUDE_SHORTS = "shuffle_include_shorts"
        const val KEY_SHUFFLE_RANDOM_STARTS = "shuffle_random_starts"
        const val KEY_COPY_HOME_ON_WIFI = "copy_home_on_wifi"
        const val KEY_ASK_WHO_TALKS = "ask_who_talks"
        const val KEY_LABELS_WHILE_CHARGING = "labels_while_charging"
        const val KEY_SHARE_PLAYLISTS = "share_playlists"
        const val KEY_MEDIA_FILTER = "media_filter"
        const val KEY_SKIP_CATEGORIES = "skip_categories"
        const val KEY_ENDCARDS_DEFAULT = "endcards_default_applied"
        const val KEY_SILENCE_MODE = "silence_mode"
        const val KEY_FEED_HIDDEN = "feed_hidden_until_asked"
        const val KEY_GAPLESS = "gapless_queue"
        const val KEY_EXPLORE = "explore_by_default"
        const val KEY_EXPLORE_CAP = "explore_cap"
        const val KEY_REWIND = "rewind_on_resume"
        const val KEY_SILENT_TAIL = "silent_tail_ends"
        const val KEY_CAPTIONS_ON = "captions_on"
        const val KEY_CAPTION_LANGUAGE = "caption_language"
        const val KEY_SECOND_CAPTION_LANGUAGE = "second_caption_language"
        const val KEY_INBOX_ALL = "inbox_all"
        const val KEY_TIDY_QUEUE = "tidy_queue"
        const val KEY_TIDY_AFTER_DAYS = "tidy_after_days"
        const val KEY_DATA_LIMIT_MB = "data_limit_mb"
        const val KEY_SEND_REPORTS_HOME = "send_reports_to_home"
        const val KEY_REPORT_GESTURE = "report_gesture"
        const val KEY_INBOX_SOURCES = "inbox_sources"
        const val KEY_QUIET_GROUPS = "quiet_groups"
        const val KEY_SWITCH_OFF_TARGETS = "switch_off_targets"
        const val KEY_YOUTUBE_ALERTS = "youtube_upload_alerts"
        const val KEY_PODCAST_ALERTS = "podcast_episode_alerts"
        const val KEY_SOURCE_SKIPS = "source_skips"
        const val KEY_REPEAT = "repeat_mode"
    }
}

/** In-memory [AppPreferences] for previews and tests. */
@Suppress("TooManyFunctions")
class InMemoryAppPreferences : AppPreferences {
    private val _settings = MutableStateFlow(AppPreferences.Settings())
    override val settings: StateFlow<AppPreferences.Settings> = _settings.asStateFlow()
    override fun setWifiMaxHeight(height: Int) = _settings.update { it.copy(wifiMaxHeight = height) }
    override fun setCellularMaxHeight(height: Int) = _settings.update { it.copy(cellularMaxHeight = height) }
    override fun setAutoPlayNext(enabled: Boolean) = _settings.update { it.copy(autoPlayNext = enabled) }

    override fun setSabrPlayback(enabled: Boolean) = _settings.update { it.copy(sabrPlayback = enabled) }
    override fun setHomeServer(base: String, prowlarrApiKey: String) =
        _settings.update { it.withHomeServer(base, prowlarrApiKey) }
    override fun setHomeServerToken(token: String) = _settings.update { it.copy(homeServerToken = token) }
    override fun setAutoDownloadQueue(enabled: Boolean) = _settings.update { it.copy(autoDownloadQueue = enabled) }
    override fun setAutoDownloadWifiOnly(enabled: Boolean) =
        _settings.update { it.copy(autoDownloadWifiOnly = enabled) }
    override fun setPlaybackMode(mode: PlaybackMode) = _settings.update { it.copy(playbackMode = mode) }
    override fun setDownloadChoice(choice: DownloadChoice?) = _settings.update { it.copy(downloadChoice = choice) }
    override fun setDownloadPlace(place: DownloadPlace?) = _settings.update { it.copy(downloadPlace = place) }
    override fun setPlayPlacement(placement: PlayPlacement) = _settings.update { it.copy(playPlacement = placement) }
    override fun setRadioVariety(variety: RadioVariety) = _settings.update { it.copy(radioVariety = variety) }
    override fun setShuffleIncludeShorts(include: Boolean) =
        _settings.update { it.copy(shuffleIncludeShorts = include) }
    override fun setShuffleRandomStarts(randomStarts: Boolean) =
        _settings.update { it.copy(shuffleRandomStarts = randomStarts) }
    override fun setCopyHomeOnWifi(enabled: Boolean) = _settings.update { it.copy(copyHomeOnWifi = enabled) }

    override fun setAskWhoTalks(enabled: Boolean) = _settings.update { it.copy(askWhoTalks = enabled) }
    override fun setLabelsWhileCharging(enabled: Boolean) = _settings.update { it.copy(labelsWhileCharging = enabled) }

    override fun setSharePlaylists(enabled: Boolean) = _settings.update { it.copy(sharePlaylists = enabled) }
    override fun setSkipCategories(categories: Set<SkipCategory>) =
        _settings.update { it.copy(skipCategories = categories) }

    override fun setMediaFilter(filter: MediaFilter) = _settings.update { it.copy(mediaFilter = filter) }

    override fun setSilenceMode(mode: SilenceMode) = _settings.update { it.copy(silenceMode = mode) }

    override fun setFeedHiddenUntilAsked(hidden: Boolean) =
        _settings.update { it.copy(feedHiddenUntilAsked = hidden) }

    override fun setGaplessQueue(enabled: Boolean) = _settings.update { it.copy(gaplessQueue = enabled) }

    override fun setExploreByDefault(enabled: Boolean) = _settings.update { it.copy(exploreByDefault = enabled) }
    override fun setExploreCap(cap: Int) = _settings.update { it.copy(exploreCap = cap) }
    override fun setRewindOnResume(enabled: Boolean) = _settings.update { it.copy(rewindOnResume = enabled) }
    override fun setSilentTailEnds(enabled: Boolean) = _settings.update { it.copy(silentTailEnds = enabled) }
    override fun setCaptions(choice: CaptionChoice) = _settings.update { it.copy(captions = choice) }
    override fun setSecondCaptionLanguage(language: String?) =
        _settings.update { it.copy(secondCaptionLanguage = language) }
    override fun setInboxAll(enabled: Boolean) = _settings.update { it.copy(inboxAll = enabled) }
    override fun setInboxSource(source: SourceId, enabled: Boolean) = _settings.update {
        it.copy(inboxSources = if (enabled) it.inboxSources + source.value else it.inboxSources - source.value)
    }
    override fun setGroupNotifications(group: String, enabled: Boolean) = _settings.update {
        it.copy(quietGroups = if (enabled) it.quietGroups - group else it.quietGroups + group)
    }
    override fun setSwitchOffWhenTimerEnds(targetId: String, enabled: Boolean) = _settings.update {
        it.copy(switchOffTargets = if (enabled) it.switchOffTargets + targetId else it.switchOffTargets - targetId)
    }
    override fun setYouTubeUploadAlerts(enabled: Boolean) = _settings.update { it.copy(youTubeUploadAlerts = enabled) }
    override fun setPodcastEpisodeAlerts(enabled: Boolean) = _settings.update {
        it.copy(
            podcastEpisodeAlerts = enabled
        )
    }
    override fun setSourceSkips(source: SourceId, skips: SourceSkips) = _settings.update {
        it.copy(sourceSkips = (it.sourceSkips + (source to skips)).filterValues { s -> !s.isEmpty })
    }
    override fun setRepeatMode(mode: RepeatMode) = _settings.update { it.copy(repeatMode = mode) }
    override fun setTidyQueue(enabled: Boolean) = _settings.update { it.copy(tidyQueue = enabled) }
    override fun setTidyAfterDays(days: Int) = _settings.update { it.copy(tidyAfterDays = days) }
    override fun setDataLimitMb(megabytes: Int) = _settings.update { it.copy(dataLimitMb = megabytes) }
    override fun setSendReportsToHome(enabled: Boolean) = _settings.update { it.copy(sendReportsToHome = enabled) }
    override fun setReportGesture(enabled: Boolean) = _settings.update { it.copy(reportGesture = enabled) }
}

fun <T> AppPreferences.setting(scope: CoroutineScope, pick: (AppPreferences.Settings) -> T): StateFlow<T> =
    settings.map(pick).stateIn(scope, SharingStarted.Eagerly, pick(settings.value))
