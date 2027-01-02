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
    private val leaveItsPieces: (mediaId: String, tvMs: Long) -> Long = { _, tvMs -> tvMs },
    private val startsAfresh: (mediaId: String) -> Unit = {},
    private val sendings: (mediaId: String) -> SendingRecorder? = { null },
    private val releaseItem: (mediaId: String) -> Unit = {},
    private val clearBuffers: (mediaId: String?) -> Unit = {},
    onPhotoFailed: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val io: Executor = defaultIoExecutor(),
    private val scheduler: ScheduledExecutorService? = defaultPollScheduler(),
    pollIntervalMs: Long = POLL_INTERVAL_MS,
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
    private var hadPlayedBefore: Boolean = false
    private var goneFile: String? = null
    private val poll = DevicePoll(scheduler, pollIntervalMs, ::pollOnce)
    private val unheard = UnheardFetches(now)
    private val pauses = PauseMirror(now)
    private val place = NearbyPlace(now)
    private val tries = DeviceTries()
    private val freshAddress = FreshAddressOnce(now)
    private val photo = PhotoInstead(io, onPhotoFailed)

    fun attach(control: CastControl) {
        val previous: CastControl?
        val initialVolume: Int?
        synchronized(lock) {
            previous = activeControl.takeIf { it !== control }
            previous?.isNotListenedTo()
            if (loadedOn !== control) loadedOn = null
            activeControl = control
            photo.forget()
            keepThePlaceLocked()
            tries.newConnection()
            ended = false
            failed = false
            initialVolume = control.volumeNow()
            volumePercent = initialVolume
            unheard.heard(now())
            followLocked()
        }
        if (previous != null) io.execute { previous.letGo() }
        control.onEnded = { didFail -> handleEnded(control, didFail) }
        control.onLost = { reason -> handleLost(control, reason) }
        control.onStartMissed = { wantedMs -> handleStartMissed(control, wantedMs) }
        tellAttached(control, initialVolume)
        onVolumeChanged(initialVolume)
        onStateChanged()
    }

    fun detach(stopAndRelease: Boolean = true) {
        val old: CastControl?
        synchronized(lock) {
            old = activeControl
            activeControl = null
            photo.forget()
            keepThePlaceLocked()
            ended = false
            volumePercent = null
            nothingIsThereLocked()
        }
        if (old != null) {
            old.isNotListenedTo()
            if (stopAndRelease) io.execute { old.letGo() }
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
        val previousId: String?
        val nextId: String?
        synchronized(lock) {
            previousId = items.getOrNull(index)?.let(itemMeta)?.mediaId
            items = newItems.toList()
            index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            nextId = items.getOrNull(index)?.let(itemMeta)?.mediaId
            place.askFor(startPositionMs)
            startsAfreshLocked()
            reading = null
            ended = false
            failed = false
            waiting = anotherFollows
            loadedOn = null
            shouldLoad = prepared && !anotherFollows
            followLocked()
        }
        if (previousId != null && previousId != nextId) releaseItem(previousId)
        if (shouldLoad) loadCurrent() else onStateChanged()
    }

    fun prepare() {
        val shouldLoad = synchronized(lock) {
            prepared = true
            ended = false
            failed = false
            if (anotherFollows) waiting = true
            followLocked()
            !waiting && (loadedOn == null || loadedOn !== activeControl)
        }
        Diag.log(TAG, "dewidebug nearby prepare: ${if (shouldLoad) "loads" else "loaded already, or waiting"}")
        if (shouldLoad) loadCurrent() else onStateChanged()
    }

    /** A photo takes the place of the item, which waits here until it is played again. */
    fun showInstead(name: String, make: (CastControl) -> CastLoad?) {
        val control = synchronized(lock) {
            val here = activeControl ?: return
            keepThePlaceLocked()
            if (prepared) waitHereLocked(place.askedMs)
            loadGeneration++
            photo.takesThePlaceOn(here)
            followLocked()
            here
        }
        onStateChanged()
        photo.show(name, control, make)
    }

    fun clearWhatIsShownInstead() = photo.takeAway()

    /** From its place in the source, for the new pieces are cut from there. It plays as before without [plays]. */
    fun sendAgain(plays: Boolean? = null) {
        synchronized(lock) {
            if (!prepared || activeControl == null) return
            hadPlayedBefore = hadPlayedBefore || place.hasBegun
            keepThePlaceLocked()
            val id = items.getOrNull(index)?.let(itemMeta)?.mediaId
            if (id != null) place.askFor(leaveItsPieces(id, place.askedMs))
            plays?.let { wantsToPlay = it }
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
            val isThere = prepared && !waiting && !ended && arrivedGeneration == loadGeneration
            controlToTell = activeControl.takeIf { isThere }
        }
        if (shouldLoad) {
            loadCurrent()
            return
        }
        controlToTell?.isToldLater("pause(${!playWhenReady})") { pause(!playWhenReady) }
        onStateChanged()
    }

    /**
     * A device whose item is over does nothing with a jump in it, or plays it again and tells nobody. So the item is
     * sent anew from there, now or once play is pressed.
     */
    fun seek(mediaItemIndex: Int, positionMs: Long) {
        val targetPos = positionMs.coerceAtLeast(0L)
        val sendsAnew: Boolean
        val controlToSeek: CastControl?
        val wasMissed: Boolean
        val previousId: String?
        val nextId: String?
        synchronized(lock) {
            pauses.asked()
            wasMissed = startWasMissed
            startWasMissed = false
            val isNotThere = isNotThereLocked
            place.seekTo(targetPos)
            reading = null
            ended = false
            failed = false
            val switchesItem = mediaItemIndex != index && mediaItemIndex in items.indices
            previousId = items.getOrNull(index)?.let(itemMeta)?.mediaId.takeIf { switchesItem }
            if (switchesItem) {
                index = mediaItemIndex
                startsAfreshLocked()
            }
            nextId = items.getOrNull(index)?.let(itemMeta)?.mediaId.takeIf { switchesItem }
            if (isNotThere && !switchesItem && !wantsToPlay) waitHereLocked(targetPos)
            sendsAnew = switchesItem || isNotThere && wantsToPlay
            controlToSeek = activeControl.takeUnless { waiting || sendsAnew }
            followLocked()
        }
        if (previousId != null && previousId != nextId) releaseItem(previousId)
        if (wasMissed) onStoppedThere(false)
        if (sendsAnew) {
            Diag.log(TAG, "dewidebug nearby: a jump to ${targetPos}ms sends the item anew")
            loadCurrent()
        } else {
            controlToSeek?.isToldLater("seek(${targetPos}ms)") { seek(targetPos) }
            onStateChanged()
        }
    }

    fun setRate(wanted: Float) {
        val control = synchronized(lock) {
            rate = wanted
            activeControl
        }
        control?.isToldLater("speed(${wanted}x)") { rate(wanted) }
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
        control.isToldLater("volume($clamped%)") { volume(clamped) }
    }

    private fun CastControl.isToldLater(what: String, order: CastControl.() -> Unit) = io.execute {
        Diag.log(TAG, "dewidebug nearby $what")
        tell(what, order)
    }

    fun stop() {
        val controlToStop: CastControl?
        synchronized(lock) {
            keepThePlaceLocked()
            ended = false
            controlToStop = activeControl
            nothingIsThereLocked()
        }
        clearBuffers(null)
        controlToStop?.isToldLater("stop()") { stop() }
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
        val vol = control.volumeNow()
        var volumeUpdated = false
        synchronized(lock) {
            if (activeControl !== control || !prepared || waiting) return
            heard?.let { unheard.heard(it.atMs) }
            val latest = heard?.takeIf { arrivedGeneration == loadGeneration }?.let(place::believed)
            reading = latest
            if (latest != null && place.movedOnAt(latest)) {
                tries.played()
                hadPlayedBefore = false
            }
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
            refusal = refusedLocked(mediaId, FILE_IS_GONE, place.askedMs)
        }
        io.execute { control.tell("stop() after a file was gone") { stop() } }
        tellOf(refusal)
        onStateChanged()
    }

    /** It is to be on a device that has nothing of it, as after its end. */
    private val isNotThereLocked: Boolean
        get() = prepared && !waiting && activeControl != null && loadedOn == null

    private val isGivenUpLocked: Boolean get() = waiting && goneFile != null

    private fun followTheDeviceLocked(latest: CastReading?) {
        val verdict = pauses.judge(latest?.playsNow, wantsToPlay) as? PauseVerdict.Follow ?: return
        tellFollowed(verdict.playing, latest?.positionMs, wantsToPlay)
        wantsToPlay = verdict.playing
    }

    private val stillLoads: Boolean
        get() = reading.let { it == null || (it.buffering && wantsToPlay) }

    fun snapshot(): CastControlSnapshot<T> = synchronized(lock) {
        val current = items.getOrNull(index)
        val state = when {
            current == null -> Player.STATE_IDLE
            ended -> Player.STATE_ENDED
            !prepared -> Player.STATE_IDLE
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
            photo.forget()
            place.startsNow()
            reading = null
            ended = false
            failed = false
            generation = ++loadGeneration
            loadedOn = control
            pauses.loaded()
            unheard.heard(now())
            followLocked()
        }
        val meta = itemMeta(item)
        onStoppedThere(false)
        onStateChanged()
        io.execute {
            if (replaced(control, generation, meta)) return@execute
            val stream = urlFor(item, control)
            if (stream == null) {
                tellNoAddress(meta, control)
                markFailed(control, generation, meta.mediaId, "no reachable stream address") {
                    cannotBeSent(meta.mediaId, Why(Reason.THIS_WAY_CANNOT_CARRY_IT))
                }
                return@execute
            }
            if (replaced(control, generation, meta)) return@execute
            val load = stream.load(meta.title, startAtMs, control.format)
            tellLoad(meta, control, stream, load, plays = !shouldPause)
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
        control.tell("pause right after the load") { pause(!playNow) }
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
            refusedLocked(mediaId, reason, place.askedMs)
        }
        sendings(mediaId)?.tell()
        tellOf(refusal)
        onStateChanged()
    }

    private fun refusedLocked(mediaId: String, reason: String, atMs: Long, ranOut: Boolean = false): NearbyRefusal {
        val wantsANewAddress = ranOut && wantsToPlay && freshAddress.isDue(mediaId)
        val mayMoveOn = !wantsANewAddress && tries.failedAndMayMoveOn(wasToPlay = wantsToPlay && !hadPlayedBefore)
        waitHereLocked(atMs)
        failed = true
        return NearbyRefusal(mediaId, reason, atMs, mayMoveOn, fileIsGone = goneFile != null, wantsANewAddress)
    }

    private fun tellOf(refusal: NearbyRefusal) {
        tellRefused(refusal)
        onRefused(refusal)
    }

    private fun handleEnded(control: CastControl, didFail: Boolean) {
        val current: NearbyItemMeta?
        val stoppedAtMs: Long?
        val refusal: NearbyRefusal?
        val byOurClock: Boolean
        val finishedItem: Boolean
        if (photo.isWhatEnded(control, didFail)) return
        val whyFailed = control.whyFailed
        synchronized(lock) {
            if (!endsWhatIsHereLocked(control, didFail)) return
            byOurClock = place.hasPlayedByOurClock
            current = items.getOrNull(index)?.let(itemMeta)
            val short = current?.takeUnless { didFail }?.let(::shortOfItsEndLocked)
            refusal = current?.takeIf { didFail || short != null && goneFile != null }?.let {
                refusedLocked(it.mediaId, whyItEndedLocked(whyFailed), place.reachedMs(), ranOutLocked(whyFailed))
            }
            stoppedAtMs = short.takeIf { refusal == null }
            stoppedAtMs?.let(::waitHereLocked)
            ended = refusal == null && stoppedAtMs == null
            finishedItem = ended
            if (ended && byOurClock) tries.played()
            loadedOn = null
            unheard.heard(now())
            followLocked()
        }
        if (finishedItem) current?.mediaId?.let(clearBuffers)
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

    private fun handleStartMissed(control: CastControl, wantedMs: Long) {
        val meta = synchronized(lock) {
            if (activeControl !== control || arrivedGeneration != loadGeneration) return
            startWasMissed = true
            items.getOrNull(index)?.let(itemMeta)
        } ?: return
        onStartMissed(meta.mediaId, wantedMs)
    }

    private fun startsAfreshLocked() {
        hadPlayedBefore = false
        items.getOrNull(index)?.let { startsAfresh(itemMeta(it).mediaId) }
    }

    private fun nothingIsThereLocked() {
        prepared = false
        failed = false
        waiting = false
        loadedOn = null
        loadGeneration++
        followLocked()
    }

    private fun waitHereLocked(atMs: Long) {
        place.askFor(atMs)
        reading = null
        wantsToPlay = false
        waiting = true
        loadedOn = null
        followLocked()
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

    /** An item that was over stays over: whoever hears of the loss must not take it for one that was cut off. */
    private fun handleLost(control: CastControl, reason: String) {
        synchronized(lock) {
            if (activeControl !== control) return
            activeControl = null
            keepThePlaceLocked(addedAtMost = 0L)
            volumePercent = null
            nothingIsThereLocked()
        }
        control.isNotListenedTo()
        Diag.warn(TAG, "dewidebug nearby onLost: $reason")
        onVolumeChanged(null)
        onStateChanged()
        onLost(reason)
    }

    /** The one rule, after every change: an item on a device that neither waits here nor is over is followed there. */
    private fun followLocked() =
        poll.follow(prepared && !waiting && !ended && activeControl != null && index in items.indices)

    /** [bytes] of [mediaId] were fetched so far, which can be the only sign that a device plays unfollowed. */
    fun fetched(mediaId: String, bytes: Long) {
        val line = synchronized(lock) {
            if (activeControl == null || items.getOrNull(index)?.let(itemMeta)?.mediaId != mediaId) return
            unheard.fetched(bytes)?.let { "$it [item=$mediaId prepared=$prepared waiting=$waiting over=$ended]" }
        }
        line?.let { Diag.warn(TAG, it) }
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

private fun tellAttached(control: CastControl, volume: Int?) = Diag.log(
    CastControlBridge.TAG,
    "dewidebug CastControlBridge attached format=${control.format} model=${control.model ?: "?"} " +
        "volume=$volume volumeRefusal=${control.volumeRefusal() ?: "none"}",
)

private fun tellFollowed(plays: Boolean, atMs: Long?, wanted: Boolean) = Diag.log(
    CastControlBridge.TAG,
    "dewidebug nearby ${if (plays) "resumed" else "paused"} on the device itself at ${atMs}ms, so the phone follows " +
        "[wantsToPlay was $wanted]",
)

private fun tellNoAddress(meta: NearbyItemMeta, control: CastControl) = Diag.warn(
    CastControlBridge.TAG,
    "dewidebug nearby load aborted for ${meta.mediaId}: no routable stream URL " +
        "(format=${control.format}, not on Wi-Fi or unsupported)",
)

private fun tellLoad(meta: NearbyItemMeta, control: CastControl, sent: NearbyStream, load: CastLoad, plays: Boolean) =
    Diag.log(
        CastControlBridge.TAG,
        "dewidebug nearby load \"${meta.title}\" (${meta.mediaId}) format=${control.format} " +
            "mime=${load.contentType} picture=${sent.picture} direct=${sent.direct} original=${load.file} " +
            "startAtMs=${load.startAtMs} wantsToPlay=$plays",
    )

private fun tellRefused(refusal: NearbyRefusal) = Diag.log(
    CastControlBridge.TAG,
    "dewidebug nearby ${refusal.mediaId} would not play at ${refusal.atMs}ms (${refusal.reason}); ${refusal.whatNow}",
)

/** Null where it cannot be set from here. */
internal fun CastControl.volumeNow(): Int? = if (volumeRefusal() == null) volumePercent() else null

/** An order that may fail without anything else changing. */
internal fun CastControl.tell(what: String, order: CastControl.() -> Unit) {
    runCatching { order() }
        .onFailure { Diag.warn(CastControlBridge.TAG, "dewidebug nearby $what failed: ${it.message}") }
}

private fun CastControl.isNotListenedTo() {
    onEnded = {}
    onLost = {}
    onStartMissed = {}
}

private val NearbyRefusal.whatNow: String
    get() = when {
        wantsANewAddress -> "a new address is asked for"
        mayMoveOn -> "the queue may go on"
        else -> "it waits here"
    }

private fun NearbyRefusal.onTheCard(whyFailed: WhyItFailed?): Why =
    if (fileIsGone) Why(Reason.FILE_IS_GONE) else whyFailed?.onTheCard ?: Why(Reason.STOPPED_WITH_AN_ERROR)

private fun CastControl.letGo() {
    runCatching { stop() }
    runCatching { release() }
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
    leaveItsPieces: (mediaId: String, tvMs: Long) -> Long = { _, tvMs -> tvMs },
    startsAfresh: (mediaId: String) -> Unit = {},
    sendings: (mediaId: String) -> SendingRecorder? = { null },
    releaseItem: (mediaId: String) -> Unit = {},
    clearBuffers: (mediaId: String?) -> Unit = {},
    /** The language that a person chose. While only the sound plays none are shown, and that is not a choice. */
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
        leaveItsPieces = leaveItsPieces,
        startsAfresh = startsAfresh,
        sendings = sendings,
        releaseItem = releaseItem,
        clearBuffers = clearBuffers,
        onPhotoFailed = onPhotoFailed,
        now = now,
    )

    fun whileAnotherFollows(handOver: () -> Unit) = bridge.whileAnotherFollows(handOver)

    fun attach(control: CastControl) = bridge.attach(control)

    fun detach(stopAndRelease: Boolean = true) = bridge.detach(stopAndRelease)

    fun setVolume(percent: Int) = bridge.setVolume(percent)

    fun fileGone(mediaId: String) = bridge.fileGone(mediaId)

    fun fetched(mediaId: String, bytes: Long) = bridge.fetched(mediaId, bytes)

    fun sendAgain(plays: Boolean? = null) = bridge.sendAgain(plays)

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
        onSubtitleLanguageChanged(trackSelectionParameters.preferredTextLanguages.firstOrNull())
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
