package com.dewijones92.totum.playback.cast

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DeviceTries
import com.dewijones92.totum.playback.cast.control.FreshAddressOnce
import com.dewijones92.totum.playback.cast.control.PauseMirror
import com.dewijones92.totum.playback.cast.control.PauseVerdict
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal data class NearbyItemMeta(
    val mediaId: String,
    val title: String,
    val durationMs: Long?,
)

internal data class NearbyStream(
    val url: String,
    val direct: Boolean,
    val picture: Boolean,
    val whole: ((title: String, startAtMs: Long) -> CastLoad)? = null,
) {
    fun load(title: String, startAtMs: Long, format: CastFormat): CastLoad =
        whole?.invoke(title, startAtMs) ?: CastLoad(url, CastFormat.mimeOf(url, format), title, startAtMs, picture)
}

internal data class CastControlSnapshot<T>(
    val items: List<T>,
    val index: Int,
    val playbackState: Int,
    val playWhenReady: Boolean,
    val durationMs: Long?,
    val volumePercent: Int?,
    val supportsVolume: Boolean,
    val failed: Boolean,
)

/**
 * Pure-Kotlin driver behind [CastControlPlayer] so all state transitions, off-main-thread
 * command dispatch, polling, volume refusal, and ended/lost handling are JVM-testable without
 * an Android [Looper].
 */
@Suppress("TooManyFunctions", "LongParameterList")
internal class CastControlBridge<T>(
    private val itemMeta: (T) -> NearbyItemMeta,
    private val urlFor: (T, CastControl) -> NearbyStream?,
    private val onStateChanged: () -> Unit,
    private val onLost: (reason: String) -> Unit,
    private val onVolumeChanged: (Int?) -> Unit,
    private val onStoppedThere: (stopped: Boolean) -> Unit = {},
    private val onRefused: (NearbyRefusal) -> Unit = {},
    private val onStartMissed: (mediaId: String, wantedMs: Long) -> Unit = { _, _ -> },
    private val endsAtMs: (mediaId: String) -> Long? = { null },
    private val sendings: (mediaId: String) -> SendingRecorder? = { null },
    private val onPhotoFailed: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val io: Executor = defaultIoExecutor(),
    private val scheduler: ScheduledExecutorService? = defaultPollScheduler(),
    private val pollIntervalMs: Long = POLL_INTERVAL_MS,
) {
    private val lock = Any()

    private var activeControl: CastControl? = null
    private var items: List<T> = emptyList()
    private var index: Int = 0
    private var prepared: Boolean = false
    private var wantsToPlay: Boolean = false
    private var reading: CastReading? = null
    private var ended: Boolean = false
    private var failed: Boolean = false
    private var volumePercent: Int? = null
    private var rate: Float = 1f
    private var loadGeneration: Long = 0L
    private var loadedOn: CastControl? = null
    private var arrivedGeneration: Long = 0L
    private var anotherFollows: Boolean = false
    private var waiting: Boolean = false
    private var startWasMissed: Boolean = false
    private var goneFile: String? = null
    private var photoIsUp: Boolean = false
    private var pollTask: ScheduledFuture<*>? = null
    private val pauses = PauseMirror(now)
    private val place = NearbyPlace(now)
    private val tries = DeviceTries()
    private val freshAddress = FreshAddressOnce(now)

    fun attach(control: CastControl) {
        val previous: CastControl?
        val initialVolume: Int?
        synchronized(lock) {
            cancelPollLocked()
            previous = activeControl.takeIf { it !== control }
            previous?.let { clearCallbacks(it) }
            if (loadedOn !== control) loadedOn = null
            activeControl = control
            photoIsUp = false
            keepThePlaceLocked()
            tries.newConnection()
            ended = false
            failed = false
            initialVolume = if (control.volumeRefusal() == null) control.volumePercent() else null
            volumePercent = initialVolume
        }
        if (previous != null) {
            io.execute {
                runCatching { previous.stop() }
                runCatching { previous.release() }
            }
        }
        control.onEnded = { didFail -> handleEnded(control, didFail) }
        control.onLost = { reason -> handleLost(control, reason) }
        control.onStartMissed = { wantedMs -> handleStartMissed(control, wantedMs) }
        Diag.log(
            TAG,
            "dewidebug CastControlBridge attached format=${control.format} model=${control.model ?: "?"} " +
                "volume=$initialVolume volumeRefusal=${control.volumeRefusal() ?: "none"}",
        )
        onVolumeChanged(initialVolume)
        onStateChanged()
    }

    fun detach(stopAndRelease: Boolean = true) {
        val old: CastControl?
        synchronized(lock) {
            cancelPollLocked()
            old = activeControl
            activeControl = null
            photoIsUp = false
            keepThePlaceLocked()
            ended = false
            failed = false
            prepared = false
            volumePercent = null
            loadedOn = null
            waiting = false
            loadGeneration++
        }
        if (old != null) {
            clearCallbacks(old)
            if (stopAndRelease) {
                io.execute {
                    runCatching { old.stop() }
                    runCatching { old.release() }
                }
            }
        }
        onVolumeChanged(null)
        onStateChanged()
    }

    fun whileAnotherFollows(handOver: () -> Unit) {
        synchronized(lock) { anotherFollows = true }
        try {
            handOver()
        } finally {
            synchronized(lock) {
                anotherFollows = false
                if (waiting) wantsToPlay = false
            }
        }
    }

    fun setMediaItems(newItems: List<T>, startIndex: Int, startPositionMs: Long) {
        val shouldLoad: Boolean
        synchronized(lock) {
            items = newItems.toList()
            index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            place.askFor(startPositionMs)
            reading = null
            ended = false
            failed = false
            waiting = anotherFollows
            if (anotherFollows) loadedOn = null
            shouldLoad = prepared && !anotherFollows
        }
        if (shouldLoad) loadCurrent() else onStateChanged()
    }

    fun prepare() {
        val shouldLoad = synchronized(lock) {
            prepared = true
            ended = false
            failed = false
            if (anotherFollows) waiting = true
            !waiting && (loadedOn == null || loadedOn !== activeControl)
        }
        Diag.log(TAG, "dewidebug nearby prepare: ${if (shouldLoad) "loads" else "loaded already, or waiting"}")
        if (shouldLoad) loadCurrent() else onStateChanged()
    }

    /** A photo takes the place of the item, which waits here until it is played again. */
    fun showInstead(name: String, make: (CastControl) -> CastLoad?) {
        val control = synchronized(lock) {
            val here = activeControl ?: return
            cancelPollLocked()
            keepThePlaceLocked()
            if (prepared) waitHereLocked(place.askedMs)
            loadGeneration++
            photoIsUp = true
            here
        }
        onStateChanged()
        io.execute {
            val load = runCatching { make(control) }
                .onFailure { Diag.warn(TAG, "dewidebug nearby photo $name could not be made ready", it) }
                .getOrNull()
            val isWanted = synchronized(lock) { activeControl === control && photoIsUp }
            Diag.log(TAG, "dewidebug nearby photo $name as ${load?.contentType} [wanted=$isWanted]")
            if (!isWanted) return@execute
            if (load == null) return@execute onPhotoFailed()
            runCatching {
                control.startsPaused = false
                control.load(load)
            }.onFailure {
                Diag.warn(TAG, "dewidebug nearby photo $name failed", it)
                onPhotoFailed()
            }
        }
    }

    fun clearWhatIsShownInstead() {
        val control = synchronized(lock) {
            if (!photoIsUp) return
            photoIsUp = false
            activeControl ?: return
        }
        io.execute {
            runCatching { control.stop() }
                .onFailure { Diag.warn(TAG, "dewidebug nearby stop() of a photo failed: ${it.message}") }
        }
    }

    private fun isAboutThePhoto(control: CastControl, didFail: Boolean): Boolean {
        val isUp = synchronized(lock) { photoIsUp && activeControl === control }
        if (isUp && didFail) onPhotoFailed()
        return isUp
    }

    fun sendAgain() {
        synchronized(lock) {
            if (!prepared || activeControl == null) return
            keepThePlaceLocked()
            ended = false
            failed = false
        }
        Diag.log(TAG, "dewidebug nearby: the item is sent again from its place")
        loadCurrent()
    }

    fun setPlayWhenReady(playWhenReady: Boolean) {
        val controlToTell: CastControl?
        val shouldLoad: Boolean
        synchronized(lock) {
            wantsToPlay = playWhenReady
            pauses.asked()
            shouldLoad = playWhenReady && prepared && waiting && !anotherFollows
            controlToTell = activeControl.takeIf { prepared && !waiting && arrivedGeneration == loadGeneration }
        }
        if (shouldLoad) {
            loadCurrent()
            return
        }
        if (controlToTell != null) {
            io.execute {
                Diag.log(TAG, "dewidebug nearby pause(${!playWhenReady})")
                runCatching { controlToTell.pause(!playWhenReady) }
                    .onFailure { Diag.warn(TAG, "dewidebug nearby pause(${!playWhenReady}) failed: ${it.message}") }
            }
        }
        onStateChanged()
    }

    fun seek(mediaItemIndex: Int, positionMs: Long) {
        val targetPos = positionMs.coerceAtLeast(0L)
        val switchedItem: Boolean
        val controlToSeek: CastControl?
        val wasMissed: Boolean
        synchronized(lock) {
            pauses.asked()
            wasMissed = startWasMissed
            startWasMissed = false
            place.seekTo(targetPos)
            reading = null
            ended = false
            failed = false
            if (mediaItemIndex != index && mediaItemIndex in items.indices) {
                index = mediaItemIndex
                switchedItem = true
                controlToSeek = null
            } else {
                switchedItem = false
                controlToSeek = activeControl.takeUnless { waiting }
            }
        }
        if (wasMissed) onStoppedThere(false)
        if (switchedItem) {
            loadCurrent()
        } else if (controlToSeek != null) {
            io.execute {
                Diag.log(TAG, "dewidebug nearby seek(${targetPos}ms)")
                runCatching { controlToSeek.seek(targetPos) }
                    .onFailure { Diag.warn(TAG, "dewidebug nearby seek(${targetPos}ms) failed: ${it.message}") }
            }
            onStateChanged()
        } else {
            onStateChanged()
        }
    }

    fun setRate(wanted: Float) {
        val control = synchronized(lock) {
            rate = wanted
            activeControl
        } ?: return
        io.execute {
            Diag.log(TAG, "dewidebug nearby speed(${wanted}x)")
            runCatching { control.rate(wanted) }
                .onFailure { Diag.warn(TAG, "dewidebug nearby speed(${wanted}x) failed: ${it.message}") }
        }
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, MAX_VOLUME)
        val control = synchronized(lock) { activeControl } ?: return
        val refusal = control.volumeRefusal()
        if (refusal != null) {
            Diag.log(TAG, "dewidebug nearby volume $clamped% ignored: $refusal")
            return
        }
        synchronized(lock) { volumePercent = clamped }
        onVolumeChanged(clamped)
        onStateChanged()
        io.execute {
            Diag.log(TAG, "dewidebug nearby volume($clamped%)")
            runCatching { control.volume(clamped) }
                .onFailure { Diag.warn(TAG, "dewidebug nearby volume($clamped%) failed: ${it.message}") }
        }
    }

    fun stop() {
        val controlToStop: CastControl?
        synchronized(lock) {
            cancelPollLocked()
            prepared = false
            waiting = false
            keepThePlaceLocked()
            ended = false
            failed = false
            loadedOn = null
            loadGeneration++
            controlToStop = activeControl
        }
        if (controlToStop != null) {
            io.execute {
                Diag.log(TAG, "dewidebug nearby stop()")
                runCatching { controlToStop.stop() }
                    .onFailure { Diag.warn(TAG, "dewidebug nearby stop() failed: ${it.message}") }
            }
        }
        onStateChanged()
    }

    fun release() {
        detach(stopAndRelease = true)
    }

    fun shutdown() {
        detach(stopAndRelease = true)
        scheduler?.shutdownNow()
        (io as? ExecutorService)?.shutdownNow()
    }

    fun pollOnce() {
        val control = synchronized(lock) {
            if (!prepared) return
            activeControl
        } ?: return
        val heard = control.reading()
        val vol = if (control.volumeRefusal() == null) control.volumePercent() else null
        var volumeUpdated = false
        synchronized(lock) {
            if (activeControl !== control || !prepared || waiting) return
            val latest = heard?.takeIf { arrivedGeneration == loadGeneration }?.let(place::believed)
            reading = latest
            if (latest != null && place.movedOnAt(latest)) tries.played()
            followTheDeviceLocked(latest)
            if (vol != null && vol != volumePercent) {
                volumePercent = vol
                volumeUpdated = true
            }
        }
        if (volumeUpdated) onVolumeChanged(vol)
        onStateChanged()
    }

    /**
     * The file of [mediaId] was deleted from the phone. A device can ask for it for 20 s, or call it a normal end, so
     * an item that has not begun is given up here, now. One that plays goes on with what the device has of it.
     */
    fun fileGone(mediaId: String) {
        val control: CastControl
        val refusal: NearbyRefusal
        synchronized(lock) {
            control = activeControl ?: return
            val isCurrent = items.getOrNull(index)?.let(itemMeta)?.mediaId == mediaId
            val isWanted = prepared && !waiting && !ended
            if (!isCurrent || !isWanted) return
            val isNews = goneFile == null
            goneFile = mediaId
            if (place.hasBegun) {
                if (isNews) Diag.log(TAG, "dewidebug nearby: the file of $mediaId is gone while it plays")
                return
            }
            cancelPollLocked()
            refusal = refusedLocked(mediaId, FILE_IS_GONE, place.askedMs)
        }
        io.execute {
            runCatching { control.stop() }
                .onFailure { Diag.warn(TAG, "dewidebug nearby stop() after a file was gone failed: ${it.message}") }
        }
        tellOf(refusal)
        onStateChanged()
    }

    private val isGivenUpLocked: Boolean get() = waiting && goneFile != null

    private fun followTheDeviceLocked(latest: CastReading?) {
        val verdict = pauses.judge(latest?.playsNow, wantsToPlay) as? PauseVerdict.Follow ?: return
        Diag.log(
            TAG,
            "dewidebug nearby ${if (verdict.playing) "resumed" else "paused"} on the device itself at " +
                "${latest?.positionMs}ms, so the phone follows [wantsToPlay was $wantsToPlay]",
        )
        wantsToPlay = verdict.playing
    }

    private val stillLoads: Boolean
        get() = reading.let { it == null || (it.buffering && wantsToPlay) }

    fun snapshot(): CastControlSnapshot<T> = synchronized(lock) {
        val current = items.getOrNull(index)
        val state = when {
            !prepared || current == null -> Player.STATE_IDLE
            ended -> Player.STATE_ENDED
            waiting -> Player.STATE_READY
            stillLoads -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
        val duration = reading?.durationMs?.takeIf { it > 0 }
            ?: current?.let { itemMeta(it).durationMs }?.takeIf { it > 0 }
        val control = activeControl
        val supportsVol = control != null && control.volumeRefusal() == null && volumePercent != null
        CastControlSnapshot(
            items = items,
            index = index,
            playbackState = state,
            playWhenReady = wantsToPlay,
            durationMs = duration,
            volumePercent = volumePercent,
            supportsVolume = supportsVol,
            failed = failed,
        )
    }

    fun positionNow(): Long = synchronized(lock) {
        val latest = reading?.takeUnless { place.isHeld } ?: return place.reachedMs(addedAtMost = 0L)
        latest.positionAt(now()).coerceAtLeast(0L)
    }

    private fun loadCurrent() {
        val item: T
        val control: CastControl
        val startAtMs: Long
        val shouldPause: Boolean
        val generation: Long
        val rateNow: Float
        synchronized(lock) {
            rateNow = rate
            item = items.getOrNull(index) ?: return
            control = activeControl ?: return
            startAtMs = place.askedMs
            shouldPause = !wantsToPlay
            waiting = false
            startWasMissed = false
            goneFile = null
            photoIsUp = false
            place.startsNow()
            reading = null
            ended = false
            failed = false
            generation = ++loadGeneration
            loadedOn = control
            pauses.loaded()
            startPollLocked()
        }
        val meta = itemMeta(item)
        onStoppedThere(false)
        onStateChanged()
        io.execute {
            if (replaced(control, generation, meta)) return@execute
            val stream = urlFor(item, control)
            if (stream == null) {
                Diag.warn(
                    TAG,
                    "dewidebug nearby load aborted for ${meta.mediaId}: no routable stream URL " +
                        "(format=${control.format}, not on Wi-Fi or unsupported)",
                )
                markFailed(control, generation, meta.mediaId, "no reachable stream address") {
                    cannotBeSent(meta.mediaId, Why(Reason.THIS_WAY_CANNOT_CARRY_IT))
                }
                return@execute
            }
            if (replaced(control, generation, meta)) return@execute
            val load = stream.load(meta.title, startAtMs, control.format)
            Diag.log(
                TAG,
                "dewidebug nearby load \"${meta.title}\" (${meta.mediaId}) format=${control.format} " +
                    "mime=${load.contentType} picture=${stream.picture} direct=${stream.direct} " +
                    "original=${load.file} " +
                    "startAtMs=$startAtMs wantsToPlay=${!shouldPause}",
            )
            sendings(meta.mediaId)?.going(StepKind.ASKED_TO_PLAY, meta.mediaId)
            val result = runCatching {
                control.rate(rateNow)
                control.startsPaused = synchronized(lock) { !wantsToPlay }
                control.load(load)
            }
            if (result.isFailure) {
                val err = result.exceptionOrNull()?.message ?: "load failed"
                Diag.warn(TAG, "dewidebug nearby load failed for ${meta.mediaId}: $err", result.exceptionOrNull())
                markFailed(control, generation, meta.mediaId, err) {
                    failed(StepKind.ASKED_TO_PLAY, Why(Reason.REFUSED, err), meta.mediaId)
                }
                return@execute
            }
            taken(control, generation, meta.mediaId)
        }
    }

    private fun taken(control: CastControl, generation: Long, mediaId: String) {
        val playNow = synchronized(lock) {
            val newest = activeControl === control && loadGeneration == generation
            if (newest) {
                tellTaken(mediaId, begins = !failed && (wantsToPlay || waiting))
                arrivedGeneration = generation
                place.arrived()
            }
            wantsToPlay.takeIf { newest && !waiting && it == control.startsPaused }
        }
        if (playNow == null) return
        Diag.log(TAG, "dewidebug nearby pause(${!playNow}) immediately after its load")
        runCatching { control.pause(!playNow) }
            .onFailure { Diag.warn(TAG, "dewidebug nearby pause right after the load failed: ${it.message}") }
    }

    private fun replaced(control: CastControl, generation: Long, meta: NearbyItemMeta): Boolean {
        val stillWanted = synchronized(lock) { activeControl === control && loadGeneration == generation }
        if (!stillWanted) {
            Diag.log(TAG, "dewidebug nearby load of ${meta.mediaId} not sent: something newer was asked for since")
        }
        return !stillWanted
    }

    private fun tellTaken(mediaId: String, begins: Boolean) {
        val sending = sendings(mediaId) ?: return
        sending.done(StepKind.ASKED_TO_PLAY, mediaId)
        if (begins) sending.going(StepKind.PLAYING, mediaId)
    }

    private fun markFailed(
        control: CastControl,
        generation: Long,
        mediaId: String,
        reason: String,
        tell: SendingRecorder.() -> Unit,
    ) {
        val refusal = synchronized(lock) {
            if (activeControl !== control || loadGeneration != generation || isGivenUpLocked) return
            cancelPollLocked()
            refusedLocked(mediaId, reason, place.askedMs)
        }
        sendings(mediaId)?.tell()
        tellOf(refusal)
        onStateChanged()
    }

    private fun refusedLocked(mediaId: String, reason: String, atMs: Long, ranOut: Boolean = false): NearbyRefusal {
        val wantsANewAddress = ranOut && wantsToPlay && freshAddress.isDue(mediaId)
        val mayMoveOn = !wantsANewAddress && tries.failedAndMayMoveOn(wasToPlay = wantsToPlay)
        waitHereLocked(atMs)
        failed = true
        return NearbyRefusal(mediaId, reason, atMs, mayMoveOn, fileIsGone = goneFile != null, wantsANewAddress)
    }

    private fun tellOf(refusal: NearbyRefusal) {
        Diag.log(
            TAG,
            "dewidebug nearby ${refusal.mediaId} would not play at ${refusal.atMs}ms (${refusal.reason}); " +
                when {
                    refusal.wantsANewAddress -> "a new address is asked for"
                    refusal.mayMoveOn -> "the queue may go on"
                    else -> "it waits here"
                },
        )
        onRefused(refusal)
    }

    private fun handleEnded(control: CastControl, didFail: Boolean) {
        val current: NearbyItemMeta?
        val stoppedAtMs: Long?
        val refusal: NearbyRefusal?
        val byOurClock: Boolean
        if (isAboutThePhoto(control, didFail)) return
        val whyFailed = control.whyFailed
        synchronized(lock) {
            if (!endsWhatIsHereLocked(control, didFail)) return
            cancelPollLocked()
            byOurClock = place.hasPlayedByOurClock
            current = items.getOrNull(index)?.let(itemMeta)
            val short = current?.takeUnless { didFail }?.let(::shortOfItsEndLocked)
            refusal = current?.takeIf { didFail || short != null && goneFile != null }?.let {
                refusedLocked(it.mediaId, whyItEndedLocked(whyFailed), place.reachedMs(), ranOutLocked(whyFailed))
            }
            stoppedAtMs = short.takeIf { refusal == null }
            stoppedAtMs?.let(::waitHereLocked)
            ended = refusal == null && stoppedAtMs == null
            if (ended && byOurClock) tries.played()
            loadedOn = null
        }
        val how = "item=${current?.mediaId ?: "?"} failed=$didFail placeByOurClock=$byOurClock"
        tellHowItEnded(how, refusal, whyFailed, stoppedAtMs)
        if (stoppedAtMs != null) onStoppedThere(true)
        onStateChanged()
    }

    private fun endsWhatIsHereLocked(control: CastControl, didFail: Boolean): Boolean {
        if (activeControl !== control || isGivenUpLocked) return false
        val isTheLastItems = !didFail && arrivedGeneration != loadGeneration
        if (isTheLastItems) {
            Diag.log(TAG, "dewidebug nearby: an end heard before the newest load arrived is the last item's")
        }
        return !isTheLastItems
    }

    private fun tellHowItEnded(how: String, refusal: NearbyRefusal?, whyFailed: WhyItFailed?, stoppedAtMs: Long?) {
        val waits = stoppedAtMs?.let { "; it was at ${it}ms, short of its end, so it waits here" }.orEmpty()
        Diag.log(TAG, "dewidebug nearby onEnded $how$waits")
        if (refusal == null) return
        sendings(refusal.mediaId)?.failed(StepKind.PLAYING, refusal.onTheCard(whyFailed), refusal.mediaId)
        tellOf(refusal)
    }

    private fun ranOutLocked(whyFailed: WhyItFailed?): Boolean =
        goneFile == null && whyFailed?.reason == Reason.ADDRESS_RAN_OUT

    private fun whyItEndedLocked(whyFailed: WhyItFailed?): String =
        if (goneFile != null) FILE_IS_GONE else whyFailed?.why ?: STOPPED_WITH_AN_ERROR

    private fun NearbyRefusal.onTheCard(whyFailed: WhyItFailed?): Why =
        if (fileIsGone) Why(Reason.FILE_IS_GONE) else whyFailed?.onTheCard ?: Why(Reason.STOPPED_WITH_AN_ERROR)

    private fun handleStartMissed(control: CastControl, wantedMs: Long) {
        val meta = synchronized(lock) {
            if (activeControl !== control || arrivedGeneration != loadGeneration) return
            startWasMissed = true
            items.getOrNull(index)?.let(itemMeta)
        } ?: return
        onStartMissed(meta.mediaId, wantedMs)
    }

    private fun waitHereLocked(atMs: Long) {
        place.askFor(atMs)
        reading = null
        wantsToPlay = false
        waiting = true
        loadedOn = null
    }

    private fun keepThePlaceLocked(addedAtMost: Long = NEAR_THE_END_MS / 2) {
        val reached = place.reachedMs(addedAtMost)
        place.askFor(if (ended) maxOf(reached, place.lengthMs ?: 0L) else reached)
        if (ended) wantsToPlay = false
        reading = null
    }

    private fun shortOfItsEndLocked(meta: NearbyItemMeta): Long? {
        val at = place.reachedMs()
        val known = endsAtMs(meta.mediaId) ?: place.lengthMs
        val end = known ?: meta.durationMs?.div(2) ?: return null
        return at.takeIf { it < end - NEAR_THE_END_MS }
    }

    private fun handleLost(control: CastControl, reason: String) {
        synchronized(lock) {
            if (activeControl !== control) return
            cancelPollLocked()
            activeControl = null
            keepThePlaceLocked(addedAtMost = 0L)
            prepared = false
            ended = false
            failed = false
            waiting = false
            volumePercent = null
            loadedOn = null
            loadGeneration++
        }
        clearCallbacks(control)
        Diag.warn(TAG, "dewidebug nearby onLost: $reason")
        onVolumeChanged(null)
        onStateChanged()
        onLost(reason)
    }

    private fun startPollLocked() {
        cancelPollLocked()
        val exec = scheduler ?: return
        pollTask = exec.scheduleWithFixedDelay(
            { runCatching { pollOnce() } },
            pollIntervalMs,
            pollIntervalMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun cancelPollLocked() {
        pollTask?.cancel(false)
        pollTask = null
    }

    private fun clearCallbacks(control: CastControl) {
        control.onEnded = {}
        control.onLost = {}
        control.onStartMissed = {}
    }

    companion object {
        const val TAG: String = "nearby-cast"
        const val POLL_INTERVAL_MS: Long = 1_000L
        const val MAX_VOLUME: Int = 100
        const val NEAR_THE_END_MS: Long = 10_000L
        private const val STOPPED_WITH_AN_ERROR = "the receiver stopped with an error"
        private const val FILE_IS_GONE = SourceGone.WORDS

        private fun defaultIoExecutor(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "nearby-cast-io").apply { isDaemon = true }
        }

        private fun defaultPollScheduler(): ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "nearby-cast-poll").apply { isDaemon = true }
            }
    }
}

internal val Player.goesOnElsewhere: Boolean get() = playWhenReady && playbackState != Player.STATE_ENDED

/**
 * Media3 [SimpleBasePlayer] driving ANY `:core:cast` [CastControl] (`DlnaControl`, `AirPlayControl`).
 * Wrapped in [TimeMappedCastPlayer] by [NearbyCastSession] just like [ScreenPlayer].
 */
@Suppress("TooManyFunctions")
@UnstableApi
internal class CastControlPlayer(
    urlFor: (MediaItem, CastControl) -> NearbyStream?,
    onLost: (reason: String) -> Unit,
    onVolumeChanged: (Int?) -> Unit,
    onStoppedThere: (stopped: Boolean) -> Unit = {},
    onRefused: (NearbyRefusal) -> Unit = {},
    onStartMissed: (mediaId: String, wantedMs: Long) -> Unit = { _, _ -> },
    endsAtMs: (mediaId: String) -> Long? = { null },
    sendings: (mediaId: String) -> SendingRecorder? = { null },
    private val onSubtitleLanguageChanged: (String?) -> Unit = {},
    onPhotoFailed: () -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val main = Handler(Looper.getMainLooper())
    private var parameters = PlaybackParameters.DEFAULT
    private var tracks = TrackSelectionParameters.DEFAULT

    private val bridge = CastControlBridge(
        itemMeta = { item ->
            NearbyItemMeta(
                mediaId = item.mediaId.ifBlank { "nearby" },
                title = item.mediaMetadata.title?.toString().orEmpty(),
                durationMs = item.mediaMetadata.durationMs,
            )
        },
        urlFor = urlFor,
        onStateChanged = { main.post { invalidateState() } },
        onLost = { reason -> main.post { onLost(reason) } },
        onVolumeChanged = onVolumeChanged,
        onStoppedThere = onStoppedThere,
        onRefused = onRefused,
        onStartMissed = onStartMissed,
        endsAtMs = endsAtMs,
        sendings = sendings,
        onPhotoFailed = onPhotoFailed,
        now = now,
    )

    fun whileAnotherFollows(handOver: () -> Unit) = bridge.whileAnotherFollows(handOver)

    fun attach(control: CastControl) = bridge.attach(control)

    fun detach(stopAndRelease: Boolean = true) = bridge.detach(stopAndRelease)

    fun setVolume(percent: Int) = bridge.setVolume(percent)

    fun fileGone(mediaId: String) = bridge.fileGone(mediaId)

    fun sendAgain() = bridge.sendAgain()

    fun showInstead(name: String, make: (CastControl) -> CastLoad?) = bridge.showInstead(name, make)

    fun clearWhatIsShownInstead() = bridge.clearWhatIsShownInstead()

    fun shutdown() = bridge.shutdown()

    override fun getState(): State {
        val snap = bridge.snapshot()
        val current = snap.items.getOrNull(snap.index)
        val commands = nearbyCommands(snap.supportsVolume)
        val deviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
            .setMaxVolume(if (snap.supportsVolume) CastControlBridge.MAX_VOLUME else 0)
            .build()
        val builder = State.Builder()
            .setAvailableCommands(commands)
            .setDeviceInfo(deviceInfo)
            .setDeviceVolume(snap.volumePercent ?: 0)
            .setSeekBackIncrementMs(SeekSteps.BACK_MS)
            .setSeekForwardIncrementMs(SeekSteps.FORWARD_MS)
            .setPlayWhenReady(snap.playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(parameters)
            .setTrackSelectionParameters(tracks)
            .setPlaybackState(snap.playbackState)
        if (current != null) {
            builder.setPlaylist(
                snap.items.mapIndexed { i, item ->
                    val durMs = if (i == snap.index) snap.durationMs else item.mediaMetadata.durationMs
                    MediaItemData.Builder(item.mediaId.ifBlank { "nearby-$i" })
                        .setMediaItem(item)
                        .setDurationUs(durMs?.times(MICROS_PER_MS) ?: C.TIME_UNSET)
                        .build()
                },
            )
                .setCurrentMediaItemIndex(snap.index)
                .setContentPositionMs(PositionSupplier { bridge.positionNow() })
        }
        return builder.build()
    }

    override fun handleSetMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        val pos = startPositionMs.takeIf { it != C.TIME_UNSET } ?: 0L
        bridge.setMediaItems(mediaItems, startIndex, pos)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        bridge.prepare()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        bridge.setPlayWhenReady(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val pos = positionMs.takeIf { it != C.TIME_UNSET } ?: 0L
        bridge.seek(mediaItemIndex, pos)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        parameters = playbackParameters
        bridge.setRate(playbackParameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetTrackSelectionParameters(
        trackSelectionParameters: TrackSelectionParameters,
    ): ListenableFuture<*> {
        tracks = trackSelectionParameters
        onSubtitleLanguageChanged(captionsWanted(trackSelectionParameters))
        return Futures.immediateVoidFuture()
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
        bridge.setVolume(deviceVolume)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        bridge.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        bridge.release()
        return Futures.immediateVoidFuture()
    }

    private companion object {
        const val MICROS_PER_MS = 1_000L
    }
}

@UnstableApi
private fun nearbyCommands(supportsVolume: Boolean): Player.Commands = Player.Commands.Builder().apply {
    SCREEN_COMMAND_IDS.forEach(::add)
    if (supportsVolume) {
        add(Player.COMMAND_GET_DEVICE_VOLUME)
        add(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
    }
}.build()
