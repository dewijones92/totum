package com.dewijones92.totum.playback

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.FilteringMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.extractors.totumExtractors
import com.dewijones92.totum.playback.cast.CastHost
import com.dewijones92.totum.playback.cast.CastReceiverWatch
import com.dewijones92.totum.playback.cast.CastStandIn
import com.dewijones92.totum.playback.cast.CastStatus
import com.dewijones92.totum.playback.cast.CastStepDownWatch
import com.dewijones92.totum.playback.cast.CastStreams
import com.dewijones92.totum.playback.cast.CastTv
import com.dewijones92.totum.playback.cast.CodecRefusals
import com.dewijones92.totum.playback.cast.NearbyCastSession
import com.dewijones92.totum.playback.cast.NearbyRefusal
import com.dewijones92.totum.playback.cast.PcScreens
import com.dewijones92.totum.playback.cast.PlayServices
import com.dewijones92.totum.playback.cast.PrefsMemoryStore
import com.dewijones92.totum.playback.cast.PrefsPairedTvs
import com.dewijones92.totum.playback.cast.PrefsRefusalStore
import com.dewijones92.totum.playback.cast.ScreenPage
import com.dewijones92.totum.playback.cast.ScreenSession
import com.dewijones92.totum.playback.cast.SendingMemory
import com.dewijones92.totum.playback.cast.SendingWatch
import com.dewijones92.totum.playback.cast.TimeMappedCastPlayer
import com.dewijones92.totum.playback.cast.TotumCastConverter
import com.dewijones92.totum.playback.cast.TotumCastTrackSelector
import com.dewijones92.totum.playback.cast.WhyOnlySound
import com.dewijones92.totum.playback.cast.WifiLanNetwork
import com.dewijones92.totum.playback.cast.cachedHttpFactory
import com.dewijones92.totum.playback.cast.control.FreshAddressOnce
import com.dewijones92.totum.playback.cast.goesOnElsewhere
import com.dewijones92.totum.playback.cast.plays
import com.dewijones92.totum.playback.cast.publicCastRoute
import com.dewijones92.totum.playback.cast.standInScreen
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.framework.CastContext
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import kotlin.concurrent.thread

/**
 * Foreground media service so playback continues when the app is backgrounded.
 * Media3 renders and updates the media notification itself; the seek
 * increments below surface as skip buttons in the notification and on the
 * lock screen.
 */
@Suppress("TooManyFunctions")
public class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    @UnstableApi
    private var remoteSession: RemoteSessionController? = null

    @UnstableApi
    private val controllers = ControllerAccess()

    private val queueSkip by lazy { QueueSkipButtons(this) }
    private val itemActions by lazy { ItemActionButtons(this) }
    private val switchButton by lazy { ListeningSwitchButton(this, queueSkip::buttons, itemActions::buttons) }

    @UnstableApi
    private var notificationProvider: ContextualNotificationProvider? = null

    /** The user's skip-silences intent. Applies to both pillars now. */
    @Volatile
    private var skipSilenceEnabled = false

    @UnstableApi
    private val silenceCutter = SilenceCuttingAudioProcessor()

    /**
     * The volume boost, in the chain rather than on the audio session.
     *
     * Replaces the platform `LoudnessEnhancer`, which was capped, could not compress, and had to be
     * rebuilt on every audio-session change — see [BoostingAudioProcessor].
     */
    @UnstableApi
    private val booster = BoostingAudioProcessor { BundledSpeechModel.get() }

    private var player: ExoPlayer? = null

    @UnstableApi
    private val silentTail = SilentTailWatch(
        { player },
        { booster.silentForMs },
        TailSpeechScans(
            { BundledSpeechModel.get() },
            unmetered = { !activeNetworkIsMetered() },
        ),
        stopsEarly = Player::soundOnlyStopsEarly,
    )

    // Cast: present only when Google Play Services + a receiver are available.
    // The session swaps between the local player and this one as a Cast session
    // comes and goes; null (or no devices) means everything plays locally as before.
    @UnstableApi
    private var castPlayer: TimeMappedCastPlayer? = null

    @UnstableApi
    private var castRemote: RemoteCastPlayer? = null
    private var castStreams: CastStreams? = null

    @UnstableApi
    private var screens: PcScreens? = null

    @UnstableApi
    private var nearby: NearbyCastSession? = null

    @UnstableApi
    private val castStatus = CastStatus { controllers.tellTheApp(mediaSession, it) }
    private val castMain = Handler(Looper.getMainLooper())
    private var onCastRefusal: (why: String) -> Unit = {}
    private var onCastFault: (why: String) -> Unit = {}
    private val receiverWatch = CastReceiverWatch(
        onRefused = { why -> onCastRefusal(why) },
        onBroke = { why -> onCastFault(why) },
    )
    private val freshAddress = FreshAddressOnce()
    private var currentPlayer: Player? = null

    @UnstableApi
    private val videoPresence = SilenceVideoPresence()

    // Last item/position handed across a local↔cast switch, so a cast disconnect
    // (which nulls the CastPlayer's queue) can still resume locally.
    private val handoff = CastHandoff<MediaItem> { it.mediaId }
    private val handoffTick = Handler(Looper.getMainLooper())
    private var settingItems = false

    @UnstableApi
    private val outsideJumps = OutsideJumps({ mediaSession }, controllers)

    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    override fun onCreate() {
        super.onCreate()
        val contextual = ContextualNotificationProvider(
            this,
            ::triggerNotificationUpdate,
        ) { mediaSession?.player?.currentMediaItem?.mediaId }
        notificationProvider = contextual
        setMediaNotificationProvider(RemoteTintedNotificationProvider(this, contextual))
        setListener(ForegroundRefusals(::foregroundFacts))
        // A custom audio sink whose processor chain carries the silence skipper
        // (Sonic stays for speed/pitch); skipping is off until the user turns it on.
        silenceCutter.speechWeights = { BundledSpeechModel.get() }
        BundledSpeechModel.get()
        val renderersFactory = silenceAwareRenderers(this, silenceCutter, booster, videoPresence) { skipSilenceEnabled }
        // Held so stalls can be reported with the throughput at the time. Without it a
        // stall is just "it stopped": a stream delivering 60 kbps and a 1080p stream that
        // needs more than the connection has look identical, and the fixes are opposite.
        val bandwidth = DefaultBandwidthMeter.Builder(this).build()
        PlaybackVitals.bitrateEstimate = bandwidth::getBitrateEstimate
        val (player, preloads) = buildPlayerWithPreloads(this, sourceFactory(), renderersFactory, bandwidth)
        this.player = player
        // Where the detail behind a stall comes from: chosen format, per-chunk
        // throughput, load failures, dropped frames. Media3 exposes it only here.
        player.addAnalyticsListener(PlaybackAnalytics { player.videoDecoderCounters })
        player.addAnalyticsListener(videoPresence)
        player.addAnalyticsListener(SubtitleTrail())
        player.addAnalyticsListener(SeekLoadTrail())
        player.addListener(UnaskedRewindGuard { player })
        player.addListener(outsideJumps)
        silentTail.start()
        currentPlayer = player
        player.addListener(
            object : Player.Listener {
                // The service's own view of what started playing. Worth a line: the app logs the
                // transition it ASKED for, which is not evidence the player made it.
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val audioOnly = mediaItem?.requestMetadata?.extras?.getBoolean(EXTRA_AUDIO_ONLY) == true
                    hiddenPicture.itemChanged()
                    val pin = PicturePinning.decode(mediaItem?.requestMetadata?.extras?.getString(EXTRA_PICTURE_PIN))
                    player.trackSelectionParameters = PicturePinning
                        .applyTo(player.trackSelectionParameters.buildUpon(), pin.takeUnless { audioOnly })
                        .build()
                    VideoTrackSwitch.set(player, audioOnly)
                    Diag.log(
                        "playback",
                        "${mediaItem?.mediaId}: video track ${if (audioOnly) "disabled" else "enabled"}"
                    )
                    Diag.log(
                        "playback",
                        "dewidebug ${mediaItem?.mediaId}: picture selection [asked pin=${pin?.text ?: "none"} " +
                            "audioOnly=$audioOnly] ${PicturePinning.describe(pin.takeUnless { audioOnly })}",
                    )
                    Diag.log("playback", "service now on ${mediaItem?.mediaId ?: "nothing"} (reason $reason)")
                    cachedPreloader?.releaseIfPlaying(mediaItem)
                }

                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                    Diag.log(
                        "playback",
                        "dewidebug service tracks on ${player.currentMediaItem?.mediaId}: " +
                            "${tracks.groups.size} group(s) [${tracks.groups.joinToString { it.type.toString() }}], " +
                            "isPlaying=${player.isPlaying} state=${player.playbackState} " +
                            "positionMs=${player.currentPosition} " +
                            "getTracksAvailable=${player.isCommandAvailable(Player.COMMAND_GET_TRACKS)}",
                    )
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    holdForeground(isPlaying)
                    Diag.log(
                        "playback",
                        "service ${if (isPlaying) "playing" else "not playing"}; in the foreground=$inForeground",
                    )
                    reassessCards("the phone ${if (isPlaying) "started" else "stopped"} playing")
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    reassessCards("the phone's playback state is $playbackState")
                }
            },
        )
        val preloader = NextItemPreloader(preloads)
        cachedPreloader = preloader
        sourceFactory().heldSourceFor = preloader::takeFor
        setUpCast(player)
        player.clearVideoSurface()
        Diag.log(
            "playback",
            "dewidebug the service's player starts with no video surface, so the picture judge reads " +
                "\"none\" until the app attaches one (${PictureSurface.of(player).text})",
        )
        pictureWatch.start()
        hiddenPicture.start()
        mediaSession = MediaSession.Builder(this, currentPlayer ?: player)
            .setBitmapLoader(bitmapLoader())
            .setCallback(SkipSilenceCallback())
            .setMediaButtonPreferences(switchButton.preferences(null))
            .apply { openAppIntent()?.let { setSessionActivity(it) } }
            .build()
        remoteSession = RemoteSessionController(
            service = this,
            bitmapLoader = ::bitmapLoader,
            openApp = ::openAppIntent,
            playingChanged = ::holdForeground,
            changed = ::reassessCards,
        ).also { it.start() }
    }

    @UnstableApi
    private fun bitmapLoader() = DataSourceBitmapLoader.Builder(this)
        .setDataSourceFactory(savedPictureFirst(homeServerAware(DefaultDataSource.Factory(this))))
        .build()

    /**
     * The one factory, shared by the player and the preloader.
     *
     * They MUST be the same: a source preloaded by one factory and played through another is a
     * different object with different settings, and the preloaded bytes would simply be discarded.
     */
    @UnstableApi
    private var cachedSourceFactory: MergingAudioVideoFactory? = null

    // A function rather than `by lazy`: Android lint does not follow an opt-in into a lazy lambda,
    // and the annotation has to sit somewhere it understands.
    @UnstableApi
    private fun sourceFactory(): MergingAudioVideoFactory = cachedSourceFactory ?: run {
        MergingAudioVideoFactory(playbackSources(this)).also { cachedSourceFactory = it }
    }

    /** Holds the first seconds of what is coming next; see [NextItemPreloader]. */
    @UnstableApi
    private var cachedPreloader: NextItemPreloader? = null

    // Constructed in onCreate rather than lazily: Android lint does not follow an opt-in into a
    // lazy lambda (see [sourceFactory]), and it is cheap — it builds no preload manager until it
    // is first asked to hold something.

    /** Answers the app's commands and the buttons outside it; [ControllerAccess] says who may ask for what. */
    @UnstableApi
    private inner class SkipSilenceCallback : MediaSession.Callback {
        private fun <T> itemsRefused(): ListenableFuture<T> =
            Futures.immediateFailedFuture(UnsupportedOperationException("the app's own screens choose the items"))

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = controllers.connect(session, controller)

        override fun onPlayerCommandRequest(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            playerCommand: Int,
        ): Int {
            val who = when {
                session.isMediaNotificationController(controller) -> "the notification or lock screen"
                controller.packageName == packageName -> "the app"
                else -> controller.packageName
            }
            SessionSeeks.named(playerCommand)?.let { what ->
                Diag.log("seek", "$what asked by $who at ${session.player.currentPosition}ms")
            }
            SessionSeeks.playPause(playerCommand)?.let { what ->
                Diag.log(
                    "playback",
                    "$what asked by $who at ${session.player.currentPosition}ms " +
                        "(playWhenReady before it: ${session.player.playWhenReady})",
                )
            }
            return SessionResult.RESULT_SUCCESS
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (controllers.refusesItems(mediaSession, controller)) return itemsRefused()
            settingItems = true
            val result = try {
                super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            } finally {
                settingItems = false
            }
            if (currentPlayer === castPlayer || currentPlayer === nearby?.player) {
                mediaItems.getOrNull(startIndex.coerceAtLeast(0))?.let {
                    handoff.started(it, startPositionMs.coerceAtLeast(0), "the app set it on the TV")
                }
            }
            return result
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (controllers.refusesItems(mediaSession, controller)) return itemsRefused()
            if (!settingItems && currentPlayer === castPlayer) mediaItems.firstOrNull()?.let(handoff::armed)
            return super.onAddMediaItems(mediaSession, controller, mediaItems)
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean = queueSkip.onMediaButton(session, controllerInfo, intent)

        @Suppress("CyclomaticComplexMethod")
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (controllers.refuses(session, controller, customCommand.customAction)) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            if (queueSkip.handles(customCommand.customAction)) {
                queueSkip.onCommand(session, controller, customCommand.customAction)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (itemActions.handles(customCommand.customAction)) {
                itemActions.onCommand(session, controller, customCommand.customAction)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (switchButton.handles(customCommand.customAction)) {
                switchButton.onCommand(session, controller, customCommand.customAction, args)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_SHARE_FILE) {
                val url = shareFile(args.getString(EXTRA_FILE_PATH))
                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS, bundleOf(EXTRA_SHARED_URL to url)),
                )
            }
            if (appStateCommand(customCommand.customAction, args)) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_PRELOAD_NEXT) {
                holdNomination(args)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_VOLUME_BOOST) {
                // By NAME, not by a gain figure: the level is what the boost means and the
                // decibels are its current implementation, so sending the number would have to be
                // kept in step with the enum by hand.
                applyVolumeBoost(
                    args.getString(EXTRA_VOLUME_BOOST_LEVEL)
                        ?.let { name -> runCatching { VolumeBoost.valueOf(name) }.getOrNull() }
                        ?: VolumeBoost.OFF,
                )
                val gate = SpeechGate.fromStoredName(args.getString(EXTRA_SPEECH_GATE))
                if (gate != booster.speechGate) {
                    booster.speechGate = gate
                    screens?.freshSound("the speech gate is ${gate.name} now")
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_USER_SPEED) {
                applyUserSpeed(args.getFloat(EXTRA_USER_SPEED, NORMAL_SPEED))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_SILENCE_MODE) {
                silenceCutter.mode = SilenceMode.fromStoredName(args.getString(EXTRA_SILENCE_MODE))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_REWIND_TO) {
                player?.rewindToKeyframeBefore(args.getLong(EXTRA_REWIND_TO_MS))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_SILENT_TAIL) {
                silentTail.enabled = args.getBoolean(EXTRA_SKIP_SILENCE_ENABLED)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_SKIP_SILENCE) {
                val enabled = args.getBoolean(EXTRA_SKIP_SILENCE_ENABLED)
                skipSilenceEnabled = enabled
                player?.skipSilenceEnabled = enabled
                Diag.log("playback", "skip-silence -> $enabled (player now ${player?.skipSilenceEnabled})")
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        private fun holdNomination(args: Bundle) {
            val uri = args.getString(EXTRA_PRELOAD_URI)
            val itemId = args.getString(EXTRA_PRELOAD_ITEM_ID)
            if (uri == null || itemId == null) {
                Diag.warn("preload", "nomination with no ${if (uri == null) "uri" else "item id"} — ignored")
                return
            }
            val captions = androidx.core.os.BundleCompat
                .getParcelableArrayList(args, EXTRA_PRELOAD_SUBTITLES, Bundle::class.java)
                .orEmpty()
                .mapNotNull { it.toSubtitleConfiguration() }
            cachedPreloader?.hold(itemId, uri, args.getString(EXTRA_PRELOAD_AUDIO_URI), captions)
        }
    }

    @UnstableApi
    private fun applyVolumeBoost(boost: VolumeBoost) {
        val changed = booster.level != boost
        booster.level = boost
        if (changed) screens?.freshSound("the boost is ${boost.name} now")
    }

    /**
     * The rate the user chose, told to us rather than guessed from the player.
     *
     * Sent on every play as well as on every change, so the rate survives moving to the next item
     * in the queue — Dewi, 2026-08-09: *"I want everything to be maintained going to the next
     * video"*.
     */
    // A lambda property rather than a method: the class sits on detekt's function limit and this
    // reads identically at its one call site.
    private val applyUserSpeed: (Float) -> Unit = { speed ->
        Diag.log("playback", "user speed -> $speed (skip-silence=$skipSilenceEnabled)")
        player?.setPlaybackSpeed(speed)
    }

    /** Wires local stream serving (PC screens, nearby DLNA/AirPlay) and Chromecast when Play Services is available. */
    @UnstableApi
    private fun setUpCast(localPlayer: Player) {
        val host = CastHost(this)
        val streams = CastStreams(
            context = this,
            boost = { booster.level },
            skipSilence = { skipSilenceEnabled },
            newCutter = {
                SilenceCuttingAudioProcessor().apply {
                    mode = silenceCutter.mode
                    speechWeights = silenceCutter.speechWeights
                }
            },
            newBooster = { BoostingAudioProcessor { BundledSpeechModel.get() } },
            gate = { booster.speechGate },
            host = host,
            tvs = castStatus,
            refusals = CodecRefusals(PrefsRefusalStore(this)),
            memory = SendingMemory(PrefsMemoryStore(this)),
            publicRoute = publicCastRoute(),
        )
        castStreams = streams
        WhyOnlySound.listen(castStatus::onlySound)
        val sessionHooks = ScreenSession(
            phone = localPlayer,
            switchTo = ::switchTo,
            current = { currentPlayer },
            hasItem = { (currentPlayer?.currentMediaItem ?: handoff.item) != null },
            wantsAnItem = { askTheAppForAnItem() },
            skip = { direction, source ->
                mediaSession?.let { queueSkip.skip(it, direction, source) }
                    ?: Diag.warn("screen", "queue $direction from $source: no media session to tell the app through")
            },
            jumped = outsideJumps::jumpedOnAPage,
        )
        screens = screensFor(streams, localPlayer, sessionHooks)
        screens?.player?.let { screen ->
            val watch = CastStepDownWatch(
                screen,
                streams::stepDown,
                anotherWay = anotherWayFrom(streams),
                lookAtTheSource = newAddressAfter(streams),
            )
            screen.addListener(watch)
            screens?.onRefused = watch::refused
            screens?.onBroke = watch::broke
            screen.addListener(SendingWatch(castStatus::sendings))
            screen.addListener(outsideJumps)
        }
        val nearbySession = NearbyCastSession(
            streams = streams,
            status = castStatus,
            session = sessionHooks,
            totumTv = { screens?.totumTv(it) },
            upnpHttp = { timeoutMs -> WifiLanNetwork.upnpHttp(this, timeoutMs) },
        )
        nearbySession.player.addListener(watchTheTv(nearbySession.player))
        nearbySession.player.addListener(SendingWatch(castStatus::sendings))
        nearbySession.player.addListener(outsideJumps)
        screens?.observe(nearbySession.player)
        nearby = nearbySession
        setUpChromecast(streams, localPlayer)
    }

    /** The question may wait for the source, so it is never asked on the main thread. */
    @UnstableApi
    private fun anotherWayFrom(streams: CastStreams): (String, (String?) -> Unit) -> Unit = { id, then ->
        thread(name = "cast-refused", isDaemon = true) {
            val sent = streams.refusedThere(id)
            castMain.post { then(sent) }
        }
    }

    /** An address that ran out is asked for anew, by the app, that knows where the item came from. */
    @UnstableApi
    private fun newAddressAfter(streams: CastStreams): (String, Long) -> Unit = { id, atMs ->
        thread(name = "cast-source", isDaemon = true) {
            val trouble = streams.sourceTrouble(id)
            val asks = trouble?.reason == Reason.ADDRESS_RAN_OUT && freshAddress.isDue(id)
            Diag.log("cast", "dewidebug $id: the source ${trouble?.why ?: "answers"}; a new address is asked for=$asks")
            trouble?.let { castStatus.sendings(id)?.failed(StepKind.PLAYING, it.onTheCard, id) }
            if (asks && trouble != null) {
                castStatus.nearbyRefused(
                    NearbyRefusal(id, trouble.why, atMs, mayMoveOn = false, wantsANewAddress = true),
                )
            }
        }
    }

    @UnstableApi
    private fun setUpChromecast(streams: CastStreams, localPlayer: Player) {
        val castContext = runCatching { CastContext.getSharedInstance(this) }.getOrElse { failure ->
            Diag.warn(
                "cast",
                "dewidebug Chromecast framework is not available in the playback service " +
                    "(nearby DLNA/AirPlay and PC screens stay active) [${PlayServices.describe(this)}]",
                failure,
            )
            return
        }
        Diag.log(
            "cast",
            "dewidebug the Cast framework started in the playback service [${PlayServices.describe(this)}]"
        )
        val remote = RemoteCastPlayer.Builder(this)
            .setMediaItemConverter(TotumCastConverter(streams))
            .setTrackSelector(TotumCastTrackSelector())
            .setSeekBackIncrementMs(SeekSteps.BACK_MS)
            .setSeekForwardIncrementMs(SeekSteps.FORWARD_MS)
            .build()
        val cast = TimeMappedCastPlayer(remote, streams::timelineFor)
        cast.addListener(watchTheTv(cast))
        val castWatch = CastStepDownWatch(
            cast,
            streams::stepDown,
            sentItem = { handoff.item },
            anotherWay = anotherWayFrom(streams),
            lookAtTheSource = newAddressAfter(streams),
        )
        onCastRefusal = castWatch::refused
        onCastFault = castWatch::broke
        cast.addListener(castWatch)
        cast.addListener(outsideJumps)
        cast.addListener(SendingWatch(castStatus::sendings, sentItem = { handoff.item }))
        streams.onTvNotStarting = { id, step -> castMain.post { castWatch.tvDidNotStart(id, step) } }
        screens?.observe(cast)
        remote.setSessionAvailabilityListener(
            object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    val device = castContext.sessionManager.currentCastSession?.castDevice
                    receiverWatch.attach(castContext.sessionManager.currentCastSession?.remoteMediaClient)
                    val name = device?.friendlyName ?: "the TV"
                    val screen = CastScreen.of(device?.modelName)
                    val showsPictures = device?.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT) ?: true
                    castStatus.connected(
                        CastTv(name, screen, showsPictures),
                        Receiver(name, SendWay.CHROMECAST, device?.modelName, plays = screen.plays()),
                    )
                    switchTo(cast)
                }

                override fun onCastSessionUnavailable() {
                    if (currentPlayer === screens?.player || currentPlayer === nearby?.player) {
                        Diag.log(
                            "cast",
                            "the Cast session ended while another remote player is active; keeping it",
                        )
                        return
                    }
                    receiverWatch.detach()
                    castStatus.connected(null)
                    switchTo(localPlayer)
                    streams.stopAll()
                }
            },
        )
        castPlayer = cast
        castRemote = remote
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            CastStandIn.serveCurrent = serve@{ model, url ->
                if (model == "none") {
                    castStatus.connected(null)
                    streams.stopAll()
                    return@serve null
                }
                if (model != null) castStatus.connected(CastTv("stand-in $model", standInScreen(model)))
                val item = url?.let { MediaItem.Builder().setMediaId("standin-${it.hashCode()}").setUri(it).build() }
                    ?: mediaSession?.player?.currentMediaItem
                item?.let(streams::urlFor).also {
                    Diag.log("cast", "dewidebug stand-in serving ${item?.mediaId} as $model: $it")
                }
            }
        }
    }

    @UnstableApi
    private fun screensFor(streams: CastStreams, localPlayer: Player, session: ScreenSession): PcScreens = PcScreens(
        streams,
        castStatus,
        PcScreens.keyIn(getSharedPreferences(SCREEN_PREFS, MODE_PRIVATE)),
        page = ScreenPage::bundled,
        session = session,
        paired = PrefsPairedTvs(this),
    ).also { pc ->
        pc.observe(localPlayer)
        pc.observe(pc.player)
    }

    @UnstableApi
    private fun appStateCommand(action: String, args: Bundle): Boolean {
        if (screenCommand(action, args)) return true
        if (action == ACTION_PICTURE_HANDLED) {
            pictureWatch.handled(args.getBoolean(EXTRA_PICTURE_STEPPED))
            return true
        }
        if (nearby?.handleCommand(action, args) == true) return true
        val provider = notificationProvider?.takeIf { it.handles(action) } ?: return false
        provider.onCommand(args)
        return true
    }

    private fun shareFile(path: String?): String? {
        val streams = castStreams
        if (path.isNullOrBlank() || streams == null) {
            Diag.warn(
                "cast",
                "dewidebug share a file: ${if (streams == null) "the cast server is not set up" else "no path given"}",
            )
            return null
        }
        return streams.shareMedia(File(path))
    }

    @UnstableApi
    private fun screenCommand(action: String, args: Bundle): Boolean {
        val pc = screens
        when (action) {
            ACTION_SCREEN_REFRESH -> pc?.refreshPage()
            ACTION_PLAY_ON_SCREEN -> {
                nearby?.abandonConnect("a PC screen, or the phone itself, was chosen")
                pc?.play(args.getString(EXTRA_SCREEN_ID))
            }
            ACTION_CLEAR_SCREEN -> pc?.clear(args.getString(EXTRA_SCREEN_ID))
            ACTION_SHOW_PICTURE_ON_SCREEN -> pc?.showPicture(
                args.getString(EXTRA_SCREEN_ID),
                args.getString(EXTRA_PICTURE_PATH),
                args.getString(EXTRA_PICTURE_TITLE).orEmpty(),
            )
            else -> return false
        }
        if (pc == null) Diag.warn("screen", "asked $action, but screens are not set up")
        return true
    }

    @UnstableApi
    private fun askTheAppForAnItem() {
        val session = mediaSession ?: return
        val apps = session.connectedControllers.filter {
            it.packageName == packageName && !session.isMediaNotificationController(it)
        }
        Diag.log("screen", "asking ${apps.size} app controller(s) for the queue's current item")
        apps.forEach {
            session.sendCustomCommand(
                it,
                SessionCommand(ACTION_SCREEN_WANTS_AN_ITEM, Bundle.EMPTY),
                Bundle.EMPTY
            )
        }
    }

    /** Hands the current item + position to [target] and points the session at it (local ↔ cast). */
    @UnstableApi
    private fun switchTo(target: Player) {
        val previous = currentPlayer ?: return
        if (previous === target) return
        hiddenPicture.handOver(targetKind(target))
        // On disconnect the CastPlayer has already torn its queue down, so its
        // currentMediaItem is null — fall back to the item/position kept current while casting,
        // so ending a cast resumes locally where the TV was instead of dying.
        val item = handoff.itemFor(previous.currentMediaItem)
        val position = previous.currentMediaItem?.let { previous.currentPosition } ?: handoff.positionMs
        val goesOn = if (previous === nearby?.player) previous.goesOnElsewhere else previous.playWhenReady
        item?.let {
            target.playWhenReady = goesOn
            target.trackSelectionParameters = previous.trackSelectionParameters
            target.setMediaItem(it, position)
            target.playbackParameters = previous.playbackParameters // carry playback speed across the handoff
            target.prepare()
            handoff.started(it, position, "handed over")
        }
        val source = handoff.sourceOf(previous.currentMediaItem)
        Diag.log(
            "cast",
            "handed ${item?.mediaId} over at ${position}ms, $source, with playWhenReady=$goesOn, " +
                "captions=${previous.trackSelectionParameters.preferredTextLanguages.ifEmpty { listOf("off") }} " +
                "(set before the load, so the receiver starts as the phone was)",
        )
        previous.stop()
        if (previous === nearby?.player && target !== nearby?.player) {
            nearby?.onSwitchedAway()
        }
        if (isRemoteTarget(target)) {
            previous.clearVideoSurface()
            Diag.log("cast", "the phone's player let go of its video surface while the TV plays")
        }
        currentPlayer = target
        mediaSession?.player = target
        screens?.nowPlaying(target)
        handoffTick.removeCallbacksAndMessages(null)
        if (target === castPlayer || target === nearby?.player) {
            handoffTick.postDelayed(followTheTvTick, HANDOFF_TICK_MS)
        }
        Diag.log("cast", "player -> ${targetKind(target)}")
        if (target === player) pictureWatch.afterCast()
    }

    @UnstableApi
    private fun isRemoteTarget(target: Player): Boolean =
        target === castPlayer || target === screens?.player || target === nearby?.player

    @UnstableApi
    private fun targetKind(target: Player): String = when {
        target === castPlayer -> "cast"
        target === screens?.player -> "screen"
        target === nearby?.player -> "nearby"
        else -> "local"
    }

    @UnstableApi
    private val followTheTvTick = object : Runnable {
        override fun run() {
            val remote = currentPlayer?.takeIf { it === castPlayer || it === nearby?.player } ?: return
            followTheTv(remote)
            handoffTick.postDelayed(this, HANDOFF_TICK_MS)
        }
    }

    @UnstableApi
    private fun followTheTv(cast: Player) {
        val live = cast.playbackState == Player.STATE_READY || cast.playbackState == Player.STATE_BUFFERING
        if (cast.currentMediaItem != null && live) handoff.progressed(cast.currentPosition)
    }

    @UnstableApi
    private fun watchTheTv(cast: Player): Player.Listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (currentPlayer !== cast || mediaItem == null) return
            when {
                mediaItem.mediaId.isNotBlank() ->
                    handoff.started(mediaItem, cast.currentPosition, "the TV moved to it (reason $reason)")
                reason in TV_MOVED_ON -> handoff.crossed("reason $reason")
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (currentPlayer === cast) followTheTv(cast)
        }
    }

    /** Tapping the media notification reopens the app (its launcher activity). */
    private fun openAppIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @UnstableApi
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        if (controllers.isOurs(controllerInfo) &&
            controllerInfo.connectionHints.getBoolean(RemoteSessionHost.HINT_REMOTE_SESSION)
        ) {
            remoteSession?.session
        } else {
            mediaSession
        }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val line = "memory trim level $level; ${foregroundFacts()}"
        if (level >= TRIM_MEMORY_BACKGROUND && wantsToPlay) {
            Vitals.add("playback.trimWhilePlaying")
            Diag.warn("playback", "$line — Android treats the app as background while it plays, so it can be frozen")
        } else {
            Diag.log("playback", line)
        }
    }

    private val inForeground: Boolean get() = foregroundServiceType != 0

    private val wantsToPlay: Boolean get() = player?.playWhenReady == true

    private fun foregroundFacts() = "wants to play=$wantsToPlay, in the foreground=$inForeground"

    private val foregroundHold = ForegroundHold(FOREGROUND_AFTER_STOP_MS) { SystemClock.elapsedRealtime() }
    private val releaseCheck = Handler(Looper.getMainLooper())

    @UnstableApi
    private fun holdForeground(isPlaying: Boolean) {
        foregroundHold.playing(isPlaying)
        releaseCheck.removeCallbacksAndMessages(null)
        if (!isPlaying) {
            releaseCheck.postDelayed(
                { triggerNotificationUpdate() },
                foregroundHold.msUntilRelease() + RELEASE_CHECK_SLACK_MS,
            )
        }
    }

    @UnstableApi
    private val pictureWatch = PictureWatch({ player }, { currentPlayer }, onStall = ::askTheAppToStepThePictureDown)

    @UnstableApi
    private val hiddenPicture = HiddenPicture(
        local = { player },
        current = { currentPlayer },
        tellTheApp = { castStatus.pictureParked(it) },
        onSwitched = { pictureWatch.videoSwitched(it) },
    )

    @UnstableApi
    private fun askTheAppToStepThePictureDown(mediaId: String, idleMs: Long, why: String, decoderSpeed: Float?) {
        val session = mediaSession ?: return
        val apps = session.connectedControllers.filter {
            it.packageName == packageName && !session.isMediaNotificationController(it)
        }
        Diag.warn(
            "playback",
            "$mediaId: no picture for ${idleMs}ms while the sound plays; asking ${apps.size} app controller(s) " +
                "to send a lower picture ($why)",
        )
        if (apps.isEmpty()) pictureWatch.handled(stepped = false)
        val extras = bundleOf(
            EXTRA_PICTURE_MEDIA_ID to mediaId,
            EXTRA_PICTURE_IDLE_MS to idleMs,
            EXTRA_PICTURE_WHY to why
        )
        decoderSpeed?.let { extras.putFloat(EXTRA_PICTURE_DECODER_SPEED, it) }
        apps.forEach {
            session.sendCustomCommand(it, SessionCommand(ACTION_PICTURE_STALLED, Bundle.EMPTY), extras)
        }
    }

    private var shownCard = Card.PHONE
    private val cardCleanup = Handler(Looper.getMainLooper())
    private val cancelling = Any()
    private var cancelledACard = false

    @UnstableApi
    private fun cardInputs(): CardInputs {
        val phone = mediaSession?.player
        val phoneLive = phone != null && phone.currentMediaItem != null && phone.playbackState != Player.STATE_IDLE
        return CardInputs(
            deviceShown = remoteSession?.session != null,
            devicePlaying = remoteSession?.playing == true,
            phoneHasItem = phoneLive,
            phonePlaying = phoneLive && phone?.playWhenReady == true && phone.playbackState != Player.STATE_ENDED,
        )
    }

    @UnstableApi
    private fun reassessCards(reason: String) {
        val inputs = cardInputs()
        val choice = NotificationCards.choose(inputs)
        if (choice.card == shownCard) return
        Diag.log(
            "playback",
            "dewidebug the notification card moves from the $shownCard to the ${choice.card} because ${choice.why} " +
                "[$reason; $inputs]",
        )
        shownCard = choice.card
        triggerNotificationUpdate()
    }

    @UnstableApi
    private fun withdrawCard(card: Card, why: String) {
        cardCleanup.removeCallbacksAndMessages(cancelling)
        CARD_CLEANUP_DELAYS_MS.forEach { delay ->
            cardCleanup.postDelayed({ cancelIfItLost(card, why) }, cancelling, delay)
        }
    }

    @UnstableApi
    private fun cancelIfItLost(card: Card, why: String) {
        val id = NotificationCards.notificationIdOf(card)
        if (NotificationCards.choose(cardInputs()).shows(card) || id !in cardsUp()) return
        if (!cancelledACard) {
            cancelledACard = true
            Diag.log("playback", "dewidebug asking Android to remove the $card card ($id): $why")
            cardCleanup.postDelayed({ sayWhichCardIsUp(card) }, CARD_READ_BACK_MS)
        }
        getSystemService(NotificationManager::class.java).cancel(id)
    }

    @UnstableApi
    private fun sayWhichCardIsUp(lost: Card) {
        cancelledACard = false
        val seen = NotificationCards.readBack(lost, NotificationCards.choose(cardInputs()), cardsUp())
        if (seen.wrong) {
            Vitals.add("playback.wrongCardUp")
            Diag.warn("playback", "dewidebug ${seen.line}")
        } else {
            Diag.log("playback", "dewidebug ${seen.line}")
        }
    }

    @UnstableApi
    private fun cardsUp(): Set<Int> {
        val cards = Card.entries.map(NotificationCards::notificationIdOf)
        return getSystemService(NotificationManager::class.java).activeNotifications
            .mapNotNullTo(HashSet()) { up -> up.id.takeIf { it in cards } }
    }

    @UnstableApi
    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> {
        val mine = NotificationCards.cardOf(session.id)
        val choice = NotificationCards.choose(cardInputs())
        if (!choice.shows(mine)) {
            withdrawCard(mine, choice.why)
            return Futures.immediateVoidFuture()
        }
        val player = session.player
        val posted = super.onUpdateNotificationAsync(
            session,
            foregroundHold.startInForeground(
                mediaWants = startInForegroundRequired,
                hasItem = player.currentMediaItem != null,
                stopped = player.playbackState == Player.STATE_IDLE,
            ),
        )
        posted.addListener(::sayIfTheForegroundChanged, ContextCompat.getMainExecutor(this))
        if (cardInputs().deviceShown) withdrawCard(if (mine == Card.DEVICE) Card.PHONE else Card.DEVICE, choice.why)
        return posted
    }

    private fun sayIfTheForegroundChanged() {
        val seen = foregroundHold.report(inForeground) ?: return
        if (seen.wrong) {
            Vitals.add("playback.notInForeground")
            Diag.warn("playback", "dewidebug ${seen.line}")
        } else {
            Diag.log("playback", "dewidebug ${seen.line}")
        }
    }

    @UnstableApi
    override fun onDestroy() {
        releaseCheck.removeCallbacksAndMessages(null)
        handoffTick.removeCallbacksAndMessages(null)
        silentTail.stop()
        cardCleanup.removeCallbacksAndMessages(null)
        remoteSession?.stop()
        remoteSession = null
        mediaSession?.release()
        hiddenPicture.stop()
        player?.release()
        pictureWatch.stop()
        nearby?.release()
        nearby = null
        castStreams?.stopAll()
        CastStandIn.serveCurrent = null
        WhyOnlySound.listen(null)
        castPlayer?.stopWatching()
        castRemote?.setSessionAvailabilityListener(null)
        castPlayer?.release()
        mediaSession = null
        player = null
        castPlayer = null
        currentPlayer = null
        super.onDestroy()
    }

    private companion object {
        const val FOREGROUND_AFTER_STOP_MS = 2 * 60 * 60 * 1_000L
        const val RELEASE_CHECK_SLACK_MS = 1_000L
        val CARD_CLEANUP_DELAYS_MS = longArrayOf(0L, 1_500L, 5_000L)
        const val CARD_READ_BACK_MS = 5_500L
        const val HANDOFF_TICK_MS = 5_000L
        val TV_MOVED_ON = setOf(
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK,
        )

        /** Enough to ride out a hiccup without a long wait before playback begins. */

        /**
         * How much of the NEXT item to hold. Dewi's figure, 2026-08-02: *"just 30 seconds of future
         * to be loaded right??"*. Flat in time, but eight times apart in bytes across the pillars —
         * ~0.5MB for a podcast, ~8MB for 1080p video — which is why the app only ever nominates
         * something on Wi-Fi.
         */
        const val URL_CHARS = 80

        const val NORMAL_SPEED = 1f
    }
}

/** Custom session command to toggle silence-skipping; the bool rides in [EXTRA_SKIP_SILENCE_ENABLED]. */
internal const val ACTION_SKIP_SILENCE: String = "com.dewijones92.totum.SKIP_SILENCE"
internal const val ACTION_SILENT_TAIL: String = "com.dewijones92.totum.SILENT_TAIL"

/**
 * Nominates the item to preload next, with its URL.
 *
 * A command rather than a shared object because only the SERVICE owns `MediaSource`s — a
 * `MediaController` cannot be handed one — so the app can name what is coming but never build it.
 */
internal const val ACTION_PRELOAD_NEXT: String = "com.dewijones92.totum.PRELOAD_NEXT"
internal const val EXTRA_PRELOAD_URI: String = "uri"

/** The item a nomination is FOR; what the preloader releases on. See [NextItemPreloader]. */
internal const val EXTRA_PRELOAD_ITEM_ID: String = "item_id"
internal const val EXTRA_PRELOAD_AUDIO_URI: String = "audio_uri"
internal const val EXTRA_PRELOAD_SUBTITLES: String = "subtitles"
internal const val ACTION_PLAY_ON_SCREEN: String = "com.dewijones92.totum.PLAY_ON_SCREEN"
internal const val EXTRA_SCREEN_ID: String = "screen_id"
internal const val ACTION_SHOW_PICTURE_ON_SCREEN: String = "com.dewijones92.totum.SHOW_PICTURE_ON_SCREEN"
internal const val ACTION_CLEAR_SCREEN: String = "com.dewijones92.totum.CLEAR_SCREEN"
internal const val EXTRA_PICTURE_PATH: String = "picture_path"
internal const val ACTION_SHARE_FILE: String = "com.dewijones92.totum.SHARE_FILE"
internal const val EXTRA_FILE_PATH: String = "file_path"
internal const val EXTRA_SHARED_URL: String = "shared_url"
internal const val EXTRA_PICTURE_TITLE: String = "picture_title"
internal const val ACTION_SCREEN_REFRESH: String = "com.dewijones92.totum.SCREEN_REFRESH"
internal const val ACTION_SCREEN_WANTS_AN_ITEM: String = "com.dewijones92.totum.SCREEN_WANTS_AN_ITEM"
internal const val ACTION_PICTURE_STALLED: String = "com.dewijones92.totum.PICTURE_STALLED"
internal const val ACTION_PICTURE_HANDLED: String = "com.dewijones92.totum.PICTURE_HANDLED"
internal const val EXTRA_PICTURE_MEDIA_ID: String = "picture_media_id"
internal const val EXTRA_PICTURE_IDLE_MS: String = "picture_idle_ms"
internal const val EXTRA_PICTURE_WHY: String = "picture_why"
internal const val EXTRA_PICTURE_DECODER_SPEED: String = "picture_decoder_speed"
internal const val EXTRA_PICTURE_STEPPED: String = "picture_stepped"
private const val SCREEN_PREFS = "totum_screen"
internal const val ACTION_SILENCE_MODE: String = "com.dewijones92.totum.SILENCE_MODE"
internal const val EXTRA_SILENCE_MODE: String = "silence_mode"
internal const val ACTION_VOLUME_BOOST: String = "com.dewijones92.totum.VOLUME_BOOST"
internal const val EXTRA_VOLUME_BOOST_LEVEL: String = "boost_level"
internal const val EXTRA_SPEECH_GATE: String = "speech_gate"

/**
 * The rate the user chose. Told to the service rather than read off the player.
 */
internal const val ACTION_USER_SPEED: String = "com.dewijones92.totum.USER_SPEED"
internal const val EXTRA_USER_SPEED: String = "user_speed"
internal const val EXTRA_SKIP_SILENCE_ENABLED: String = "enabled"

/**
 * Wraps the default source factory: when a [MediaItem] carries a separate audio
 * URL (higher-than-muxed video qualities stream video-only + audio-only), the
 * two are merged into one [MergingMediaSource] so they play in sync. Everything
 * else — podcasts, muxed streams, local files — passes straight through.
 */
@UnstableApi
internal class MergingAudioVideoFactory(
    private val default: DefaultMediaSourceFactory,
) : MediaSource.Factory {

    override fun getSupportedTypes(): IntArray = default.supportedTypes

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { default.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { default.setLoadErrorHandlingPolicy(policy) }

    var heldSourceFor: (MediaItem) -> MediaSource? = { null }

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val startMs = mediaItem.requestMetadata.extras?.getLong(EXTRA_START_MS) ?: 0L
        val source = sourceFor(mediaItem)
        return if (startMs > 0) StartsAtSource(source, startMs * MICROS_PER_MILLI) else source
    }

    private fun sourceFor(mediaItem: MediaItem): MediaSource {
        val audioUrl = mediaItem.requestMetadata.extras?.getString(EXTRA_AUDIO_URL)
        PlaybackTee.handed(mediaItem.mediaId, mediaItem.localConfiguration?.uri?.toString(), audioUrl)
        SongTracks.soundFor(mediaItem.mediaId)?.let { return withSound(mediaItem, it) }
        heldSourceFor(mediaItem)?.let { return it }
        val video = default.createMediaSource(mediaItem)
        if (audioUrl.isNullOrEmpty()) return video
        val audio = default.createMediaSource(MediaItem.fromUri(audioUrl))
        return MergingMediaSource(video, audio)
    }

    /** The picture and the words of [item] with [sound]; the item stays what it was, also when it has no picture. */
    private fun withSound(item: MediaItem, sound: File): MediaSource {
        val silent = FilteringMediaSource(default.createMediaSource(item), setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_TEXT))
        return MergingMediaSource(silent, default.createMediaSource(MediaItem.fromUri(sound.toUri())))
    }
}

/** Extras key on a [MediaItem]'s request metadata carrying the separate audio-track URL. */
internal const val EXTRA_AUDIO_URL: String = "com.dewijones92.totum.AUDIO_URL"
internal const val EXTRA_VIDEO_LADDER: String = "com.dewijones92.totum.VIDEO_LADDER"

internal const val EXTRA_SKIP_SILENCE: String = "com.dewijones92.totum.SKIP_SILENCE"

internal const val EXTRA_START_MS: String = "com.dewijones92.totum.START_MS"
internal const val EXTRA_AUDIO_ONLY: String = "com.dewijones92.totum.AUDIO_ONLY"
internal const val EXTRA_PICTURE_PIN: String = "com.dewijones92.totum.PICTURE_PIN"

private const val MICROS_PER_MILLI = 1_000L

// sabr:// URLs are served from a registered session; everything else goes through
// the ranged fetcher exactly as before, so the path that already works is untouched.
@UnstableApi
internal fun playbackSources(context: Context): DefaultMediaSourceFactory =
    DefaultMediaSourceFactory(context, totumExtractors())
        .setLoadErrorHandlingPolicy(DoNotRetryWhatSabrHasGivenUpOn())
        .setDataSourceFactory(
            RefusedSubtitlesLoadEmpty(
                SabrDataSourceFactory(cachedHttpFactory(context)),
            ),
        )
