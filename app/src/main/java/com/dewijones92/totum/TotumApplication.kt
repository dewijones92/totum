package com.dewijones92.totum

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.dewijones92.totum.cast.startCastScreens
import com.dewijones92.totum.clock.ClockEvent
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.DefaultAppContainer
import com.dewijones92.totum.diagnostics.EventTail
import com.dewijones92.totum.diagnostics.MainThreadWatch
import com.dewijones92.totum.diagnostics.runningOnAnEmulator
import com.dewijones92.totum.diagnostics.runningUnderInstrumentation
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.downloads.EmbeddedSubtitleWarmer
import com.dewijones92.totum.exsurge.ExsurgeEvent
import com.dewijones92.totum.exsurge.FlatPhoneNudge
import com.dewijones92.totum.family.startFamilyControl
import com.dewijones92.totum.groups.GroupNewsWorker
import com.dewijones92.totum.groups.groupsOnOpening
import com.dewijones92.totum.jobs.BackupCheckWorker
import com.dewijones92.totum.jobs.MorningWorker
import com.dewijones92.totum.jobs.QueueTidyWorker
import com.dewijones92.totum.jobs.TripWorker
import com.dewijones92.totum.labels.LabelsWorker
import com.dewijones92.totum.longones.freshenChannels
import com.dewijones92.totum.notifications.NewContentWorker
import com.dewijones92.totum.pictures.SavedPicturesWorker
import com.dewijones92.totum.playback.cast.HomeLan
import com.dewijones92.totum.playback.startGapless
import com.dewijones92.totum.recorder.cleanUpAfterAKilledRecording
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.stats.ListenRecorder
import com.dewijones92.totum.stats.recordFinishedDownloads
import com.dewijones92.totum.targets.startRemoteSession
import com.dewijones92.totum.ui.common.homeServerAwareImageLoader
import com.dewijones92.totum.uploads.NewUploadsWorker
import com.dewijones92.totum.uploads.uploadsOnOpening
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class TotumApplication : Application(), SingletonImageLoader.Factory {
    private val screens = ScreensShown()
    val container: AppContainer by lazy { DefaultAppContainer(this, screens.shown) }

    private fun nameThisDevice() {
        DeviceWord.word = getString(R.string.device_word)
        Diag.log("app", "dewidebug this device is called a ${DeviceWord.word} [${resources.configuration}]")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (getString(R.string.device_word) != DeviceWord.word) nameThisDevice()
    }

    override fun onCreate() {
        super.onCreate()
        nameThisDevice()
        registerActivityLifecycleCallbacks(screens)
        OverAPin.watch(this)
        recordFirstUsesOnARealPhone()
        signHomeServerRequests(container.appPreferences)
        rememberTheHomeNetwork(this)
        ItemShields.use(container.aiFeatures.spoilerShield)
        // First thing, so a crash during the rest of startup is still captured.
        container.installCrashReporting()
        EventTail(java.io.File(filesDir, "event-tail.json")).also { tail ->
            tail.restore()
            tail.start(container.applicationScope)
        }
        MainThreadWatch(screens.shown).start()
        // Fetch the latest yt-dlp in the background so YouTube-breaking changes
        // self-heal; the download applies on the next start.
        container.refreshExtractorEngine()
        container.applicationScope.launch { container.appUpdate.keepChecking(UPDATE_CHECK_INTERVAL) }
        container.whatsNew?.let { whatsNew -> container.applicationScope.launch { whatsNew.load() } }
        // Mirror video watch-progress to YouTube as playback advances.
        container.startWatchHistorySync()
        container.sharedPlaylists.start()
        // Load the account's subscribed channels (read live, never copied locally).
        container.refreshSubscriptions()
        // Keep the queue listenable offline: fetch each queued item's audio.
        container.startQueueAutoDownload()
        container.pictures?.start()
        container.applicationScope.launch {
            combine(container.pinStore.pins, container.recentActions.recent) { pins, recent -> pins to recent }
                .collect { (pins, recent) -> container.homeScreenShortcuts?.publish(pins, recent) }
        }
        container.startDownloadNotifications()
        container.listeningSwitcher.start()
        startGapless(container) { container.networkHealth.now().metered }
        startCastScreens(container, this)
        startRemoteSession(container, this)
        startFamilyControl(container, screens.shown)
        scheduleBackgroundWorkers()
        container.applicationScope.launch { container.groupNews.warm() }
        val metered = { container.networkHealth.now().metered }
        container.applicationScope.launch {
            delay(UPLOADS_CHECK_DELAY_MS)
            if (!warmEngineAfterLaunch) {
                Diag.log("uploads", "not checking for new uploads on opening: running under instrumentation")
            } else if (metered()) {
                Diag.log("uploads", "app opened on a metered network: not checking for new uploads")
            } else {
                runCatching { container.newUploads.check("app opened") }
                    .onSuccess { container.lastRuns.uploadsOnOpening(it) }
                    .onFailure { Diag.warn("uploads", "check on opening failed", it) }
                runCatching { freshenChannels(container, "app opened") }
                    .onFailure { Diag.warn("longones", "channel freshen on opening failed", it) }
                runCatching { container.longOnes?.refresh("app opened") }
                    .onFailure { Diag.warn("longones", "refresh on opening failed", it) }
            }
            if (warmEngineAfterLaunch) {
                runCatching { container.groupNews.check(container.sourceGroupStore.observeGroups().first()) }
                    .onSuccess { container.lastRuns.groupsOnOpening(it) }
                    .onFailure { Diag.warn("group", "group news check on opening failed", it) }
            }
        }
        container.exsurge.dispatch(ExsurgeEvent.Tick, "startup")
        FlatPhoneNudge(this, container.exsurge, container.applicationScope, container.statsLog).start()
        startPlayRecorders()
        container.applicationScope.launch {
            recordFinishedDownloads(container.downloadManager, container.statsLog)
        }
        container.dailyAlarms.tickAll("startup")
        container.clock.tell(ClockEvent.Look, "startup")
        container.phoneUse.start()
        container.applicationScope.launch { container.phoneUse.sync("app started") }
        cleanUpAfterAKilledRecording(this, container.applicationScope)
        warmTheEngineSoon()
        collectThePiPlaysSoon()
        if (warmEngineAfterLaunch) warmTheSubtitlesSoon()
    }

    private fun scheduleBackgroundWorkers() {
        // Periodically check every subscription (both pillars) and notify on new content.
        NewContentWorker.schedule(this)
        NewUploadsWorker.schedule(this)
        GroupNewsWorker.schedule(this)
        QueueTidyWorker.schedule(this)
        BackupCheckWorker.schedule(this)
        TripWorker.schedule(this)
        SavedPicturesWorker.schedule(this)
        LabelsWorker.schedule(this)
        MorningWorker.schedule(this)
    }

    private fun warmTheSubtitlesSoon() {
        EmbeddedSubtitleWarmer(this, container.downloadManager, container.applicationScope)
            .start(SUBTITLE_WARM_DELAY_MS)
    }

    private fun syncWithTheHomeServerEvery() {
        syncPreSummariesEvery()
        pollThePhoneInboxEvery()
        tellOfThisDeviceAfterASignIn()
    }

    private fun tellOfThisDeviceAfterASignIn() {
        if (!warmEngineAfterLaunch) return Diag.log("devices", "not told after a sign-in: under instrumentation")
        container.applicationScope.launch {
            container.appPreferences.settings.map { it.homeServerToken }.distinctUntilChanged().drop(1)
                .collect { tellOfThisDevice("signed in", now = true) }
        }
    }

    private suspend fun tellOfThisDevice(why: String, now: Boolean = false) {
        runCatching { container.myDevices.teller.tell(why, now) }
            .onFailure { Diag.warn("devices", "dewidebug this device could not tell of itself: ${it.javaClass.name}") }
    }

    private fun syncPreSummariesEvery() {
        container.applicationScope.launch {
            delay(PRESUMMARY_FIRST_AFTER)
            while (true) {
                runCatching { container.aiFeatures.preSummaries?.sync() }
                    .onFailure { Diag.warn("digest", "the overnight summary sync failed: $it", it) }
                delay(PRESUMMARY_EVERY)
            }
        }
    }

    private fun pollThePhoneInboxEvery() {
        val hub = container.phoneInbox ?: return
        container.applicationScope.launch {
            delay(INBOX_FIRST_AFTER)
            while (true) {
                val why = "the ${INBOX_EVERY.inWholeMinutes}-minute check for things sent from other phones"
                runCatching { hub.sync.poll(why) }
                    .onFailure { Diag.warn("inbox", "dewidebug the periodic inbox check failed: $it", it) }
                tellOfThisDevice("with the inbox")
                delay(INBOX_EVERY)
            }
        }
    }

    private fun collectThePiPlaysSoon() {
        if (!warmEngineAfterLaunch) {
            Diag.log("history", "dewidebug history: not collecting Pi plays on opening: under instrumentation")
            return
        }
        syncWithTheHomeServerEvery()
        container.applicationScope.launch {
            delay(PI_PLAYS_DELAY_MS)
            runCatching { container.targets.collectPlays("app opened") }.onFailure { failure ->
                Diag.warn("history", "dewidebug history: collecting Pi plays on opening failed", failure)
            }
        }
    }

    private fun startPlayRecorders() {
        ListenRecorder(
            container.playbackController,
            container.playbackQueue,
            container.statsLog,
            container.applicationScope
        ).start()
        container.playStats.start()
    }

    private fun warmTheEngineSoon() {
        if (!warmEngineAfterLaunch) {
            Diag.log("engine", "not warming the engine after launch: running under instrumentation")
            return
        }
        container.applicationScope.launch {
            delay(ENGINE_WARM_DELAY_MS)
            Diag.log("engine", "warming the engine ${ENGINE_WARM_DELAY_MS}ms after launch, so the first video does not")
            runCatching { container.ytDlpEngine.warmUp() }
                .onFailure { Diag.warn("engine", "warm-up failed; the first video will start the engine itself", it) }
        }
    }

    companion object {
        @Volatile
        internal var warmEngineAfterLaunch: Boolean = true
        private const val ENGINE_WARM_DELAY_MS = 10_000L
        private const val SUBTITLE_WARM_DELAY_MS = 30_000L
        private const val UPLOADS_CHECK_DELAY_MS = 20_000L
        private const val PI_PLAYS_DELAY_MS = 3_000L
        private val UPDATE_CHECK_INTERVAL = 30.minutes
        private val PRESUMMARY_FIRST_AFTER = 3.minutes
        private val PRESUMMARY_EVERY = 3.hours
        private val INBOX_FIRST_AFTER = 45.seconds
        private val INBOX_EVERY = 5.minutes
    }

    /**
     * The one image loader the whole app shares (used by every [MediaThumbnail]).
     * Network fetching goes through OkHttp — the coil-network-okhttp artifact
     * registers it automatically — so thumbnails ride the same HTTP stack the
     * rest of the app uses. Crossfade so images fade in rather than pop.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        homeServerAwareImageLoader(context, container.pictures, container.karaoke)
}

private fun Application.recordFirstUsesOnARealPhone() {
    val notAPhone = when {
        runningUnderInstrumentation() -> "a test run is driving this process"
        runningOnAnEmulator() -> "an emulator (Build.HARDWARE=${Build.HARDWARE} Build.FINGERPRINT=${Build.FINGERPRINT})"
        else -> ""
    }
    FirstUses.configure(
        realPhone = notAPhone.isEmpty(),
        notAPhoneBecause = notAPhone,
        memory = FirstUses.FileMemory(java.io.File(filesDir, "first-uses.tsv")),
    )
}

private fun rememberTheHomeNetwork(context: android.content.Context) {
    val prefs = context.getSharedPreferences("totum_home_lan", android.content.Context.MODE_PRIVATE)
    HomeLan.use(
        load = { prefs.getString("address", null) },
        save = { address -> prefs.edit { putString("address", address) } },
    )
}

private fun signHomeServerRequests(prefs: AppPreferences) {
    HomeServerAuth.use(
        host = { prefs.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let(HomeServerHosts::app) },
        token = { prefs.settings.value.homeServerToken },
        sinkHost = { prefs.settings.value.homeServerBase.takeIf { it.isNotBlank() }?.let(HomeServerHosts::sink) },
    )
    val settings = prefs.settings.value
    Diag.log(
        "auth",
        "home server requests carry this device's token as a header " +
            "[server=${settings.homeServerBase.isNotBlank()} signedIn=${settings.homeServerToken.isNotBlank()}]",
    )
}
