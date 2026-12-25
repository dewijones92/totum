package com.dewijones92.totum

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.SignInParts
import com.dewijones92.totum.data.phone.SharedFiles
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.CrashActivity
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.DownloadsRequests
import com.dewijones92.totum.kidlock.KidLockWindow
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.pins.PinPlayed
import com.dewijones92.totum.recorder.TapCircles
import com.dewijones92.totum.subscriptions.SubscriptionsExport
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.treat.TreatRequests
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.ask.AskRequests
import com.dewijones92.totum.ui.common.LocalNow
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.common.RequestNotificationPermissionOnce
import com.dewijones92.totum.ui.common.mayAskForNotifications
import com.dewijones92.totum.ui.common.rememberTickingNow
import com.dewijones92.totum.ui.report.QuickReportHost
import com.dewijones92.totum.ui.search.SearchRequests
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * A [FragmentActivity], not a bare `ComponentActivity`, purely so Cast works.
 *
 * `MediaRouteButton` shows its device picker as a **DialogFragment**, so tapping it
 * against a plain ComponentActivity throws `IllegalStateException: The activity must be a
 * subclass of FragmentActivity` and takes the app down. Two crash reports from real use
 * (0.1.143 and 0.1.149) are exactly this, and nothing in a Compose-only app otherwise
 * needs fragments — which is why the requirement is invisible until someone taps Cast.
 */
class MainActivity : FragmentActivity() {

    private val container by lazy { (application as TotumApplication).container }

    private val mayAsk = mutableStateOf(false)

    private val openPlayerRequest = mutableIntStateOf(0)
    private val openMusicPage = mutableStateOf<MusicPage?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        // Never over a video: the dialog is another activity, so it pauses ours and releases the
        // video surface. Opening a YouTube link is the headline entry point and the first thing
        // anyone does on a fresh install, which is exactly when nothing has been granted yet.
        //
        // The predicate lives in mayAskForNotifications, with a test, because it has been wrong
        // twice. It covers same-process recreation (a density or locale change, "don't keep
        // activities"), where the share is a replay and would otherwise read as "nothing to play".
        // It does NOT cover a cold start: `state` is written from the MediaController listener
        // registered in an async connect callback, so onCreate reads null whatever is about to
        // happen.
        val restored = savedInstanceState != null
        mayAsk.value = mayAskForNotifications(
            hasSharedLink = intent.isFreshShare(restored),
            state = container.playbackController.state.value,
        )
        setContent {
            TotumTheme {
                CompositionLocalProvider(LocalNow provides rememberTickingNow()) {
                    TapCircles {
                        QuickReportHost(container) {
                            AppShell(
                                container,
                                openPlayerRequest = openPlayerRequest.intValue,
                                openMusicPage = openMusicPage.value,
                                askForNotifications = if (mayAsk.value) {
                                    { RequestNotificationPermissionOnce() }
                                } else {
                                    {}
                                },
                            )
                        }
                    }
                }
            }
        }
        KidLockWindow(this, container.kidLock).start()
        if (!restored) CrashActivity.showIfPending(this)
        if (!restored) handleOpenPlayer(intent, via = "onCreate")
        if (!restored) DownloadsRequests.handle(intent, via = "onCreate")
        if (!restored) AskRequests.handle(intent, via = "onCreate")
        if (!restored) SearchRequests.handle(intent, via = "onCreate", arrival = { intent.arrival(restored) })
        if (!restored) TreatRequests.handle(intent, this, container.treat, via = "onCreate")
        handleShareIntent(intent, via = "onCreate", restored = restored)
    }

    /** A YouTube link shared to us (share sheet or opened directly) plays here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A share queued while the process was dead lands here after onCreate(saved state) had
        // already allowed the ask, and before the first composition makes it.
        if (intent.isFreshShare(restored = false)) mayAsk.value = false
        handleOpenPlayer(intent, via = "onNewIntent")
        DownloadsRequests.handle(intent, via = "onNewIntent")
        AskRequests.handle(intent, via = "onNewIntent")
        SearchRequests.handle(intent, via = "onNewIntent", arrival = { intent.arrival(restored = false) })
        TreatRequests.handle(intent, this, container.treat, via = "onNewIntent")
        handleShareIntent(intent, via = "onNewIntent", restored = false)
    }

    private fun handleOpenPlayer(intent: Intent, via: String) {
        if (!intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) return
        intent.removeExtra(EXTRA_OPEN_PLAYER)
        openPlayerRequest.intValue++
        Diag.log("nav", "dewidebug open the player requested via $via (request ${openPlayerRequest.intValue})")
    }

    /**
     * Hands on the link the home server's sign-in page sent back; `HomeSignIn` decides whether it counts.
     *
     * Returns true when the intent was that and nothing else should look at it. Checked before
     * the share handler because a `totum://auth` URL is a VIEW intent too, and the share path
     * would otherwise try to resolve it as a video.
     */
    private fun handleAuthIntent(intent: Intent, restored: Boolean): Boolean {
        val data = intent.data?.takeIf { it.scheme == "totum" && it.host == "auth" } ?: return false
        // Consumed, so a rotation or process restart cannot re-apply it.
        setIntent(Intent())
        val arrival = intent.arrival(restored)
        if (arrival != ShareArrival.FRESH) {
            Diag.log("auth", "ignored a replayed home server sign-in link [${arrival.why}]")
            return true
        }
        val part = { name: String -> data.getQueryParameter(name).orEmpty() }
        val link = SignInParts(state = part("state"), code = part("code"), token = part("token"), key = part("key"))
        container.homeServerSignIn.arrived(link) { why ->
            runOnUiThread { Toast.makeText(applicationContext, why, Toast.LENGTH_LONG).show() }
        }
        return true
    }

    private fun handlePinIntent(intent: Intent, via: String, restored: Boolean): Boolean {
        val key = HomeScreenShortcuts.keyFrom(intent.data) ?: return false
        val arrival = intent.arrival(restored)
        if (arrival != ShareArrival.FRESH) {
            Diag.log("pin", "ignored a replayed shortcut $key [${arrival.why}; via=$via]")
            return true
        }
        val pin = container.pinStore.find(key) ?: container.recentActions.find(key)
        if (pin == null) {
            Diag.warn("pin", "home-screen shortcut $key is no longer pinned; nothing played [via=$via]")
            Toast.makeText(this, getString(R.string.pin_gone), Toast.LENGTH_LONG).show()
            return true
        }
        val lockOnOpen = HomeScreenShortcuts.locksOnOpen(intent.data)
        container.applicationScope.launch {
            val played = container.pinPlayer.play(pin, from = "home-screen shortcut via $via", local = lockOnOpen)
            if (lockOnOpen) {
                if (played is PinPlayed.Started) {
                    container.kidLock.lock("home-screen shortcut $key (picture=${played.showsPicture})")
                } else {
                    Diag.warn("kidlock", "locked shortcut $key did not start ($played); not locking")
                }
            }
            if (played is PinPlayed.Started && played.showsPicture) {
                openPlayerRequest.intValue++
                Diag.log("pin", "$key is a video; opening the player (request ${openPlayerRequest.intValue})")
            }
        }
        setIntent(Intent())
        return true
    }

    private fun handledAsNotALink(intent: Intent, via: String, restored: Boolean): Boolean =
        handleAuthIntent(intent, restored) ||
            SearchRequests.handleDeepLink(intent, via, arrival = { intent.arrival(restored) }) {
                setIntent(Intent())
            } ||
            SubscriptionsExport.handle(
                intent,
                via,
                arrival = { intent.arrival(restored) },
                offer = {
                    // Kid mode confines the handset to video; an external request must not
                    // put the share chooser over that, so the lock is checked before the
                    // work starts and again before the chooser is offered — it can engage
                    // during the (bounded) channel wait in between.
                    if (container.kidLock.modeOn.value) {
                        Diag.log("subs", "subscriptions export refused: kid mode is on")
                    } else {
                        container.applicationScope.launch {
                            val json = SubscriptionsExport.buildJson(container)
                            if (container.kidLock.modeOn.value) {
                                Diag.log(
                                    "subs",
                                    "kid mode came on while the subscriptions export was being " +
                                        "prepared — the share sheet was not offered",
                                )
                            } else {
                                SubscriptionsExport.share(this@MainActivity, json)
                            }
                        }
                    }
                },
            ) { setIntent(Intent()) } ||
            handlePinIntent(intent, via, restored) || handleSharedFiles(intent, via, restored)

    private fun handleShareIntent(intent: Intent, via: String, restored: Boolean) {
        if (handledAsNotALink(intent, via, restored)) return
        val link = sharedLinkIn(intent.sharedText())
        val arrival = intent.arrival(restored)
        if (link == null) {
            if (arrival == ShareArrival.FRESH) noteUnplayableShare(intent, via)
            return
        }
        val way = intent.openedFrom()
        val facts = "${arrival.why}; via=$via flags=0x${Integer.toHexString(intent.flags)} restored=$restored"
        if (arrival != ShareArrival.FRESH) {
            Diag.log("share", "ignored a replayed share, nothing queued [$facts] -> ${link.label}")
            return
        }
        link.albumPlaylistId?.let { album ->
            Diag.log("share", "shared link names album playlist $album; opening its album page [$facts]")
            openMusicPage.value = MusicPage.Album(null, album, getString(R.string.music_kind_album))
        }
        when (link) {
            is SharedLink.Video -> container.playSharedVideo(link.url, way, SHARED_SOURCE, facts)
            is SharedLink.Album -> Unit
            is SharedLink.Channel -> {
                Diag.log("share", "shared link names a channel; opening its page [$facts] -> ${link.label}")
                container.sharedPages.open(link, unnamed = getString(R.string.share_channel_unnamed))
            }
            is SharedLink.Playlist -> {
                Diag.log("share", "shared link names a playlist; opening its page [$facts] -> ${link.label}")
                container.sharedPages.open(link)
            }
        }
    }

    private fun handleSharedFiles(intent: Intent, via: String, restored: Boolean): Boolean {
        val streams = intent.streamAddresses()
        val offers = SharedFiles.offers(intent.action, intent.type, intent.dataString, streams)
        if (offers.isEmpty()) return false
        val arrival = intent.arrival(restored)
        val facts = SharedFiles.describe(intent.action, intent.type, intent.dataString, streams, offers.size)
        if (arrival != ShareArrival.FRESH) {
            Diag.log("share", "ignored replayed files, nothing added [$facts; ${arrival.why}; via=$via]")
            return true
        }
        Diag.log("share", "files handed to Totum, adding them [$facts; via=$via]")
        container.phoneMedia.added.add(
            offers,
            via = if (intent.action == Intent.ACTION_VIEW) "open-with" else "share",
            subject = resources.getQuantityString(R.plurals.phone_adding_files, offers.size, offers.size),
        )
        setIntent(Intent())
        return true
    }

    private fun noteUnplayableShare(intent: Intent, via: String) {
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) return
        val text = intent.sharedText()
        val share = describeShare(action, intent.type, intent.hasExtra(Intent.EXTRA_STREAM), text)
        logUnplayableShare(share, text, via)
        val notice = unplayableShareNotice(action, text)?.let { getString(it) } ?: return
        Toast.makeText(this, notice, Toast.LENGTH_LONG).show()
        Diag.log("share", "told the user: $notice [$share]")
    }

    private fun Intent.openedFrom(): ChosenWay =
        if (getBooleanExtra(EXTRA_FROM_NOTIFICATION, false)) ChosenWay.NOTIFICATION else ChosenWay.LINK

    /** The YouTube watch URL from a VIEW (link) or SEND (share text) intent, if any. */
    private fun Intent.sharedWatchUrl(): HttpUrl? = sharedWatchUrl(sharedText())

    private fun Intent.sharedText(): String? = when (action) {
        Intent.ACTION_VIEW -> dataString
        Intent.ACTION_SEND -> getStringExtra(Intent.EXTRA_TEXT)
        else -> null
    }

    private fun Intent.arrival(restored: Boolean): ShareArrival = shareArrival(
        launchedFromHistory = (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0,
        restored = restored,
    )

    private fun Intent.isFreshShare(restored: Boolean): Boolean =
        arrival(restored) == ShareArrival.FRESH &&
            (sharedWatchUrl() != null || HomeScreenShortcuts.keyFrom(data) != null)

    companion object {
        private val SHARED_SOURCE = SourceId("shared")
        internal const val SHARE_DONE = "shared link done ->"
        private const val EXTRA_OPEN_PLAYER = "totum.openPlayer"
        const val EXTRA_FROM_NOTIFICATION = "totum.fromNotification"

        fun intent(context: Context, openPlayer: Boolean): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN_PLAYER, openPlayer)
    }
}

private fun AppContainer.playSharedVideo(url: HttpUrl, way: ChosenWay, source: SourceId, facts: String) {
    Diag.log("share", "shared link -> $url [$facts] way=${way.diagName}")
    val placeholder = placeholderFor(url, source) ?: run {
        Diag.warn("share", "shared link has no video id, so nothing was queued -> $url")
        return
    }
    // App-scoped: a resolve can take a minute offline, and one tied to this activity was cancelled
    // by a rebuild, which now reads the share as a replay, so the link would be lost.
    SharesInFlight.launch(applicationScope) { playShared(url, placeholder, way, source) }
}

private suspend fun AppContainer.playShared(url: HttpUrl, placeholder: MediaItem, way: ChosenWay, source: SourceId) {
    val startedAt = System.currentTimeMillis()
    var outcome = "stopped before it reached the queue"
    try {
        val item = videoPlaybackLauncher.describe(url, source)
            // Report 0.1.477: shared offline, 53s of retries, then nothing. Queued by its id instead,
            // and resolved when it plays; a bad connection is the common cause, not a bad link.
            ?: placeholder.also {
                Diag.warn(
                    "share",
                    "shared link could not be resolved now; queued by its id so it is not lost -> $url",
                )
            }
        outcome = "handed to the queue, still starting"
        val played = playbackQueue.playNow(
            PlayableItem(item, PlayHandle.Video(url)),
            reason = PlayReason.Chosen(way),
        )
        outcome = "handed to the queue, played=$played"
    } catch (cancelled: CancellationException) {
        outcome = "cancelled (${cancelled.message}), $outcome"
        throw cancelled
    } finally {
        Diag.log("share", "${MainActivity.SHARE_DONE} $url: $outcome after ${System.currentTimeMillis() - startedAt}ms")
    }
}
