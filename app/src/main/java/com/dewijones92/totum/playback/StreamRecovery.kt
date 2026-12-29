package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.network.LinkTrouble
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gets playback going again after a stream stops for a reason the app can still act on, and
 * carries on from where it stopped.
 *
 * **Expired** — a streaming URL is a lease. YouTube signs one for a few hours, and after that every
 * request is a 403 — so pausing overnight and pressing play in the morning cannot work, no
 * matter how many times the player retries. It retried seventeen times in a real report
 * (0.1.170: paused 23:50 at 35 minutes in, resumed 06:07) and would have retried forever,
 * because nothing in the app knew the difference between "the network hiccuped" and "this
 * address is dead". The queue holds the stable watch URL, so a fresh one is always one
 * re-resolve away.
 *
 * **Unreachable** — the connection failed, and here the right move is the opposite: not a
 * fresh URL but *no request at all* until there is a network to make it on. The player lands
 * in IDLE and stays there forever on its own. Measured 2026-07-31 by black-holing HTTPS
 * mid-playback and then restoring it: the player sat at exactly 517805ms for over three
 * minutes with full connectivity, and would never have resumed. Stopping when the network
 * dies is right; staying stopped when it returns is not, and that is the tunnel case with the
 * screen off — the same "the queue just stopped" complaint that produced [StallWatchdog],
 * arriving by a different route.
 *
 * Both share the retry budget, because both need the same guard against an item that is
 * simply broken.
 *
 * Pillar-agnostic: it reacts to the failure signal and asks the queue to replay whatever is
 * current, which routes by pillar exactly as an ordinary play does.
 *
 * **The budget belongs to a stuck point, and a play nobody asked recovery for ends it.** Report
 * 0.1.383 is the whole argument: a video's signed URL 403'd from the first byte, the budget was
 * spent, and the item was skipped — correctly. Then Dewi tapped it again, twice, and each time it
 * jumped straight to the next item having made *no* attempt at all, because `attempts` was still
 * 3 and the position was still the one it died at. Two taps, two ERROR lines, zero
 * "re-resolving" lines between them. Choosing something by hand has to mean starting over.
 *
 * @param replay plays the current item from a position, returning whether it started.
 * @param nothingIsLeft told when every way to play the item was tried. The queue tells the person and goes on, by the
 *   one rule for an item that will not play here (ADR 327): auto-play, the sleep timer and a pause are asked there.
 * @param playWithoutTheStream plays the current item from a copy on the disk, tried BEFORE moving
 *   on. An audio-only download does not stand in while you are watching a working stream — Dewi's
 *   call — but once the stream has failed every retry there is no working stream to prefer, and
 *   report 0.1.383 skipped past a video whose audio was already downloaded. Returns false when
 *   there is nothing on the disk, which is when moving on is the right answer.
 * @param freshStarts every play the queue began that recovery did not ask for — a tap, an
 *   auto-advance, a peek. Each one is a new stuck point: the budget resets and any retry still
 *   waiting out its backoff is abandoned.
 * @param isPlaying whether the player is *now* playing the given item. Checked after the backoff,
 *   because by then an earlier attempt may already have succeeded — in 0.1.383 attempt 3 armed a
 *   4s wait 370ms before attempt 2's replay started playing, then fired anyway, tore down a
 *   healthy stream and re-resolved into a 403. A retry has to look before it leaps.
 * @param forgetResolved drops the cached resolution of a failed item, so the NEXT play of it —
 *   including one the user asks for minutes later — cannot be handed the address that just died.
 *   Recovery's own replay already did this for itself; nothing did it for anyone else.
 * @param prefetchNext resolves whatever plays next, started on the FIRST failure so it is ready
 *   if the retries do not save this item. Measured on report 0.1.277: a video failed, three
 *   recoveries took 22 seconds, and only THEN did the next item begin a 25-second extraction —
 *   58 seconds of silence from first failure to sound, 28 of them after the app had already
 *   given up. Resolving in parallel costs nothing when recovery succeeds and removes almost all
 *   of that when it does not.
 * @param awaitNetwork suspends until there is a usable connection. Only consulted for an
 *   [StreamFailure.Reason.Unreachable], so an expiry is never delayed by it.
 */
internal class StreamRecovery(
    private val failures: Flow<StreamFailure>,
    private val replay: suspend (Long) -> Boolean,
    private val nothingIsLeft: (MediaItemId) -> Unit,
    private val playWithoutTheStream: suspend (Long) -> Boolean = { false },
    private val dropUnreadableCopy: suspend (MediaItemId, String) -> Unit = { _, _ -> },
    /**
     * Plays the current item's SOUND without its picture, from a position — the last rung before the
     * item is abandoned.
     *
     * Measured 2026-08-18 on a 97-minute video, across every client yt-dlp can reach: 19 video formats
     * with a URL, **none** carrying a solved `n`, against 77 audio formats of which 73 do. YouTube
     * serves video only over SABR to the clients that would attest, so watching a long video past its
     * first megabyte cannot be fixed by choosing better — there is nothing better to choose. Seeking an
     * hour in failed about seven times in ten while the audio-only URL served the same offset 5 of 5.
     *
     * Losing the picture is a poor outcome; silence is a broken app, and this is a listening app. The
     * streaming twin of the download rule Dewi settled on 2026-08-14: once the stream has failed every
     * retry the choice is "audio or nothing", and skipping is the worse answer.
     */
    private val playWithoutThePicture: suspend (Long) -> Boolean = { false },
    /**
     * Plays the current item over SABR — YouTube's own streaming protocol — keeping the picture when
     * the ordinary stream URLs have been refused.
     *
     * The app has carried a complete SABR client since July and it was switched OFF, behind an
     * experimental setting defaulting to false, while the failure it solves happened for real: a 403
     * from `ANDROID_VR` on a URL with 21577s of lease left, one retry, then the picture given up. A
     * working route behind a gate the real failure never opens, for the fourth time in one day.
     *
     * It stays off as the PRIMARY route, deliberately: SABR caps at 1080p30 and cannot seek, which is
     * a poor default for every video. As a rescue it costs nothing when the ordinary route works, and
     * a capped picture beats no picture — the only comparison that matters this far down the ladder.
     *
     * Returns false when SABR cannot serve this item — a format it refuses, no endpoint, no config.
     * Whether it is even OFFERED is decided here, by position: see [SABR_START_WINDOW_MS].
     */
    private val playOverSabr: suspend (Long) -> Boolean = { false },
    /** Goes on from the film itself when its sound-only stream is what failed; false when that is not what plays. */
    private val playTheWholeFile: suspend (Long) -> Boolean = { false },
    /**
     * Plays the current item from a copy at home that was passed over: it is taller than this device decodes well.
     *
     * Asked twice, and it answers one of the two: before the stream's own sound when this device should be able to show
     * it, and after that sound when it probably cannot. It is tried with its picture either way. False when there is no
     * such copy or it was tried, so it cannot loop.
     */
    private val playTallerCopy: suspend (positionMs: Long, beforeTheSound: Boolean) -> Boolean = { _, _ -> false },
    /** Goes on from the item's own stream, picture and all, when a copy at home was the first choice. Answers once. */
    private val playItsStream: suspend (Long) -> Boolean = { false },
    /** Whether a copy at home is what plays now. Its server gets one more chance: the stream may be left. */
    private val playsFromHome: () -> Boolean = { false },
    private val linkQuality: () -> LinkQuality = { LinkQuality.GOOD },
    private val playOneHeightLower: suspend (Long) -> Boolean = { false },
    private val noteTrouble: (LinkTrouble) -> Unit = {},
    private val isOnline: () -> Boolean = { true },
    private val holdThePlace: suspend (Long, suspend () -> Unit) -> Boolean = { _, wait ->
        wait()
        true
    },
    /** Around all that is done for one failure: its place is taken when it fails, and the waits come after that. */
    private val keepingJumps: suspend (MediaItemId, suspend () -> Unit) -> Unit = { _, recovering -> recovering() },
    /** Where an item that failed at a place will start: there, or where a person has jumped to since. */
    private val startsAt: (MediaItemId, Long) -> Long = { _, failedAt -> failedAt },
    private val freshStarts: Flow<MediaItemId> = emptyFlow(),
    private val isPlaying: (MediaItemId) -> Boolean = { false },
    /** Whether the player is on this item, playing or not: after a crossover it is there before the queue is. */
    private val playerIsOn: (MediaItemId) -> Boolean = { false },
    private val forgetResolved: (MediaItemId) -> Unit = {},
    /**
     * Drops the SABR conversations this item left behind, so a REPLAY opens a cold one.
     *
     * Separate from [forgetResolved], which drops the resolved URLs: a held SABR stream survives
     * that, because the cache is keyed `videoId:itag` and knows only about ExoPlayer reopening a
     * source mid-playback — which it must keep continuing, or a single play becomes sixteen cold
     * opens. A second PLAYING of the same video is a different thing, and it was being handed a
     * conversation built for the previous one: `SabrStream` carries `playbackCookie`, `headers`,
     * `writeAt`, `chunks`, `served`, `furthestHeld` and a **cumulative `handshakeEmpties` budget
     * that nothing resets**, so re-aiming it at byte 0 continues a used conversation rather than
     * beginning one. The first play of a video always got a cold stream and worked; the replay did
     * not, and CI's `itag 137 REWINDING to 0B (last handed through 104401)` is that difference.
     *
     * **An earlier version of this comment said the replay then "discarded every byte it
     * re-fetched as one it already held", and that was wrong** — an adversarial review caught it.
     * `read(from)` sets `served = from` immediately after re-aiming, so the already-read-past guard
     * in `storeMedia` is inert for that read. The `0B kept` lines quoted alongside it are the
     * `header.itag != format.itag` branch (the answer was spent on the audio track requested beside
     * the video), and the `97% wasted` figure counts that same deliberately-requested audio, which
     * `bytesDiscarded` cannot credit to a video track. Both have their own documented causes and
     * neither is evidence for this change. Said here rather than quietly deleted, because the
     * wrong version is in a pushed commit message and somebody will read it.
     *
     * **And the CI failure it was written for was not this either.** The next run opened the stream
     * COLD — `dropped 1 held stream(s) … so a replay opens cold`, then `opened at 0 … (open #1)` —
     * and failed identically. **The cause is not known.** A second explanation was written here and
     * is also retracted: "the embedded player refused it, so SABR fell back to a capped client" died
     * against the runs already on disk — the run that DID use the embedded player failed the same
     * test the same way, and the supposedly capped client had served 11.3MB elsewhere in the same
     * run. The evidence now lives in `docs/todos/sabr-cannot-seek.md`, which had documented this
     * same failure — same video, same bytes — a fortnight earlier, and already names a hypothesis
     * worth testing.
     *
     * This change is kept because continuing a previous play's conversation is still the wrong thing
     * to do, but it has no measured benefit and should not be cited as a fix for anything.
     */
    private val forgetHeldStreams: (MediaItemId) -> Unit = {},
    private val onSabrStalled: (MediaItemId) -> Unit,
    private val prefetchNext: suspend () -> Unit = {},
    private val awaitNetwork: suspend () -> Unit,
    private val scope: CoroutineScope,
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val backoffMs: Long = BACKOFF_MS,
) {
    private var lastItem: MediaItemId? = null
    private var lastPositionMs = 0L
    private var attempts = 0

    /**
     * How many times the rungs BELOW a working stream have rescued this stuck point.
     *
     * Its own counter, because `attempts` is deliberately reset by a successful rescue and therefore
     * cannot bound one. Both network rungs zeroed the budget -- copying the disk rung, where it is safe
     * because a local file cannot 403 -- and neither emits `freshStarts` nor bumps `generation`, so every
     * failure of a rescue walked the ladder again from the top and [nothingIsLeft] was unreachable. In AUDIO or
     * metered AUTO mode the failing stream IS the audio-only one, so the rung replayed the identical dead
     * URL at a 10-25s re-extraction per cycle: the queue parked on one item, re-fetching in the person's
     * pocket, never advancing.
     *
     * Reset only where the budget legitimately starts over -- a fresh start, or real progress -- so a
     * long listen that crosses several leases still gets rescued each time.
     */
    private var rescues = 0

    private var steppedDownAtThisStuckPoint = false

    /** The sound alone was tried at this stuck point, so it is not one of the ways left once [rescues] are used up. */
    private var soundKeptAtThisStuckPoint = false

    /**
     * Bumped by every fresh start. A retry captures it before its backoff and abandons if it has
     * moved on waking, which is how a tap during the wait cancels the retry it would otherwise
     * race — the failure collector is asleep in [delay] and cannot notice on its own.
     */
    @Volatile
    private var generation = 0

    /**
     * The item the QUEUE last started on its own — a tap, an auto-advance, a peek — never one of
     * recovery's own replays (those do not emit [freshStarts]). It is the truth about what is
     * current, and it is separate from [lastItem], which [recover] overwrites with whatever failure
     * it is handling. A failure for anything else is stale and must be ignored: without this, the
     * previous item's recovery, arriving after the next item has started, called [replay] — which
     * acts on the current item — and so replayed the NEW item at the OLD item's dead position (the
     * 2026-08-31 CI cross-item leak).
     */
    private val currentStartedItem = MutableStateFlow<MediaItemId?>(null)

    fun start() {
        scope.launch {
            failures.collect { failure -> keepingJumps(failure.itemId) { recover(failure) } }
        }
        scope.launch {
            freshStarts.collect { itemId ->
                generation++
                attempts = 0
                lastItem = itemId
                lastPositionMs = 0
                rescues = 0
                steppedDownAtThisStuckPoint = false
                soundKeptAtThisStuckPoint = false
                currentStartedItem.value = itemId
                runCatching { forgetHeldStreams(itemId) }
                    .onFailure { Diag.warn("playback", "could not drop held streams for ${itemId.value}", it) }
                Diag.log("playback", "fresh start of ${itemId.value} — recovery starts over")
            }
        }
    }

    private suspend fun isStale(failure: StreamFailure): Boolean {
        val current = currentStartedItem.value ?: return false
        if (failure.itemId == current) return false
        // The player crossed to it and it failed in one go: the queue's own start of it is on its way.
        if (playerIsOn(failure.itemId) &&
            withTimeoutOrNull(QUEUE_FOLLOWS_WITHIN_MS) { currentStartedItem.first { it == failure.itemId } } != null
        ) {
            return false
        }
        Diag.log(
            "playback",
            "ignoring a stale failure for ${failure.itemId.value} at ${failure.positionMs}ms — " +
                "the queue has moved on to ${current.value}",
        )
        return true
    }

    private suspend fun streamedInsteadOfTheCopy(failure: StreamFailure): Boolean {
        if (failure.reason != StreamFailure.Reason.UnreadableCopy) return false
        Diag.warn(
            "playback",
            "${failure.itemId.value}: the copy on disk cannot be read; it is marked failed and the item streams",
        )
        dropUnreadableCopy(failure.itemId, UNREADABLE_COPY)
        if (attempts++ < maxAttempts && replay(failure.positionMs)) return true
        Diag.warn("playback", "could not stream ${failure.itemId.value} instead of its copy on disk")
        giveUpOnTheStream(failure, attempts, generation)
        return true
    }

    private suspend fun answeredAtOnce(failure: StreamFailure): Boolean =
        isStale(failure) || streamedInsteadOfTheCopy(failure) || wentOnFromTheWholeFile(failure)

    private suspend fun wentOnFromTheWholeFile(failure: StreamFailure): Boolean {
        if (failure.reason != StreamFailure.Reason.SoundOnlyRanOut) return false
        if (!playTheWholeFile(failure.positionMs)) return false
        lastItem = failure.itemId
        lastPositionMs = failure.positionMs
        attempts = 0
        return true
    }

    private suspend fun waitedForTheNetwork(failure: StreamFailure): Boolean {
        val connected = isOnline()
        Diag.log(
            "playback",
            "dewidebug stream unreachable at ${failure.positionMs}ms — waiting for a network " +
                "[connected=$connected shown=${!connected}]",
        )
        if (connected) {
            awaitNetwork()
            return true
        }
        if (holdThePlace(failure.positionMs) { awaitNetwork() }) return true
        Diag.log(
            "playback",
            "dewidebug the wait for ${failure.itemId.value} was stopped from the strip; " +
                "not resuming, the place stays at ${failure.positionMs}ms",
        )
        return false
    }

    private suspend fun recover(failure: StreamFailure) {
        // Before anything else, and for every failure: whatever address just died must not be
        // handed out again. Recovery's own replay forgets it, but only for itself — so a tap on
        // the same item afterwards got a cache hit on the dead URL and failed before it began.
        runCatching { forgetResolved(failure.itemId) }
            .onFailure { Diag.warn("playback", "could not forget the failed stream for ${failure.itemId.value}", it) }
        if (failure.sabrStalled) {
            runCatching { onSabrStalled(failure.itemId) }
                .onFailure { Diag.warn("playback", "could not record the SABR stall for ${failure.itemId.value}", it) }
            Diag.log("playback", "${failure.itemId.value} stalled over SABR: recorded before any replay resolves it")
        }
        // Stale failures do nothing beyond forgetting their dead URL above. `replay` acts on the
        // queue's CURRENT item, so acting on a failure for anything else replays the wrong item at
        // the wrong position — the cross-item leak. Only drop when we positively know it is stale;
        // a null means no fresh start has been seen yet, and blocking then would break app-start.
        if (answeredAtOnce(failure)) return
        val generationAtFailure = generation
        if (failure.shouldResetBudget()) {
            attempts = 0
            rescues = 0
            steppedDownAtThisStuckPoint = false
            soundKeptAtThisStuckPoint = false
        }
        if (failure.reason == StreamFailure.Reason.Unreachable) noteTrouble(LinkTrouble.STREAM_UNREACHABLE)
        val firstFailureForThisItem = attempts == 0
        lastItem = failure.itemId
        lastPositionMs = failure.positionMs

        if (firstFailureForThisItem) {
            // In parallel with the retries, not after them. An extraction costs 20-25s on a real
            // phone, so starting it only once recovery has given up puts that whole cost into
            // silence the user is already sitting through. Fire-and-forget: if recovery works the
            // resolved result simply waits in the cache, and if it does not, the next item is
            // ready the moment we move on.
            Diag.log("playback", "resolving the next item too, in case this one cannot be saved")
            scope.launch { runCatching { prefetchNext() } }
        }

        val budget = failure.budget()
        if (attempts >= budget) {
            giveUpOnTheStream(failure, attempts, generationAtFailure)
            return
        }
        attempts++
        if (failure.reason == StreamFailure.Reason.Unreachable) {
            // No request until there is something to make it on. Retrying into a dead
            // network would burn the budget without ever having had a chance.
            if (!waitedForTheNetwork(failure)) return
            Diag.log("playback", "network is back — resuming ${failure.itemId.value} from ${failure.positionMs}ms")
            // This is the longest wait there is — a tunnel can be minutes — so it is the one most
            // likely to be overtaken by the user picking something else.
            if (overtaken(failure, generationAtFailure)) return
        } else {
            // The reason and the budget, not the word "expired". Every one of these lines used to
            // say "expired" whatever had happened, including fourteen times in 0.1.390 for URLs
            // with six hours of lease left — so the trail asserted the diagnosis that was wrong.
            Diag.log(
                "playback",
                "re-resolving after ${failure.reason} (attempt $attempts of $budget) " +
                    "from ${failure.positionMs}ms",
            )
        }
        // A retry with no gap is not a retry. Measured on the emulator 2026-07-31 with
        // packets dropped while Android still reported a validated network: the whole
        // three-attempt budget was spent in 56 MILLISECONDS and the item skipped, because
        // each replay failed the instant it was tried. Weak signal and captive portals look
        // exactly like that, so the guard against a dead item was skipping live ones.
        if (attempts > 1) {
            val backoff = backoffMs * (attempts - 1)
            Diag.log("playback", "waiting ${backoff}ms before attempt $attempts, so the retry is a real one")
            delay(backoff)
            if (overtaken(failure, generationAtFailure)) return
        }
        if (!replay(failure.positionMs)) {
            Diag.warn("playback", "could not replay after ${failure.reason} — nothing current, or it would not resolve")
            // No failure follows a play that never started, so nothing else would ask for the ways that are left.
            if (!overtaken(failure, generationAtFailure)) giveUpOnTheStream(failure, attempts, generationAtFailure)
        }
    }

    /**
     * The copy on the disk, and without one the network: while there is none, no other way is worth trying, and the
     * queue has nothing better further on. The place is held until it is back. True when that is the end of it.
     */
    private suspend fun playsFromTheDiskOrWaits(failure: StreamFailure, generationAtFailure: Int): Boolean {
        val at = failure.positionMs
        // A copy that cannot be read would fail the same way again, and nothing counts that.
        if (failure.reason != StreamFailure.Reason.UnreadableCopy && playWithoutTheStream(at)) {
            Diag.log("playback", "playing ${failure.itemId.value} from the copy on disk instead")
            attempts = 0
            // NOT counted as a rescue: a local file cannot 403, so it cannot loop.
            return true
        }
        var waits = 0
        while (!isOnline()) {
            if (!waitedForTheNetwork(failure) || overtaken(failure, generationAtFailure)) return true
            delay(backoffMs * ++waits)
            if (overtaken(failure, generationAtFailure) || replay(at)) return true
        }
        return false
    }

    /**
     * What to do once re-resolving has stopped helping: the rungs below a working stream, best first.
     *
     * Its own function because it is a distinct decision from "should I retry", and because [recover]
     * had reached the length where the two read as one thing. The ORDER is the substance: a copy on the
     * disk costs no data and cannot stall, the sound without the picture keeps the item playing, and
     * moving on is what is left.
     */
    private suspend fun giveUpOnTheStream(failure: StreamFailure, spent: Int, generationAtFailure: Int) {
        // Giving up on THIS item is the point — re-resolving forever against something
        // genuinely gone would be the same infinite loop wearing a different hat. But
        // giving up on the whole queue is not: a real report had the player dead on one
        // item with 58 more behind it, going nowhere. So move on, and say so.
        Diag.warn("playback", "stream still failing after $spent recoveries; giving up on the stream")
        // Before abandoning the item, ask whether it is already on the disk. The rule that an
        // audio-only copy must not silently replace a video you are watching assumes a working
        // stream to prefer; once there is not one, the choice is audio or nothing, and report
        // 0.1.383 had the audio sitting downloaded through three failed attempts and a skip.
        if (playsFromTheDiskOrWaits(failure, generationAtFailure)) return
        // A copy at home was the first choice and does not answer. Its stream was never refused, so it comes next.
        if (playItsStream(failure.positionMs)) {
            attempts = 0
            return
        }
        // The ladder's own budget, checked AFTER the disk rung. Above it, a copy that finished
        // downloading DURING the recovery was never consulted -- which is the exact report-0.1.383 harm
        // the disk rung was added for. The disk rung stays exempt from counting because it is the one
        // rung that cannot come back round: a local file is not re-fetched.
        if (rescues >= MAX_RESCUES) {
            // What was not tried at this stuck point is still tried. Each answers once, so this cannot go round.
            if (rescuedBelowSabr(failure)) {
                attempts = 0
                rescues++
            } else {
                Diag.warn(
                    "playback",
                    "already rescued ${failure.itemId.value} $rescues time(s) at this stuck point and it " +
                        "keeps failing; giving up rather than rescuing it again",
                )
                nothingIsLeft(failure.itemId)
            }
            return
        }
        // The protocol YouTube is actually serving, before the picture is given up for good. Below
        // the disk (which is full quality and free) and above the sound (which loses the picture).
        //
        // Only near the start. SABR asks for a media TIME and cannot yet begin at an arbitrary
        // offset, so hour-deep it would either fail slowly or — far worse — "succeed" from the top
        // and throw away someone's place, which is the exact harm `listen()` did before it was
        // given the position. The guard lives HERE rather than in the wiring so the rule is visible
        // at the decision and provable by a test, instead of resting on a lambda's good manners.
        if (steppedDownAtThisStuckPoint) {
            Diag.log(
                "playback",
                "not stepping the picture down again for ${failure.itemId.value}: it already was at this stuck point",
            )
        } else if (linkQuality() == LinkQuality.WEAK) {
            steppedDownAtThisStuckPoint = true
            if (playOneHeightLower(failure.positionMs)) {
                Diag.warn(
                    "playback",
                    "dewidebug link is WEAK: stepped ${failure.itemId.value} down one height and kept the place " +
                        "at ${failure.positionMs}ms [reason=${failure.reason} spent=$spent rescues=$rescues]",
                )
                attempts = 0
                return
            }
            Diag.log(
                "playback",
                "dewidebug link is WEAK but ${failure.itemId.value} has no lower height to step to " +
                    "[reason=${failure.reason} position=${failure.positionMs}ms]",
            )
        } else {
            Diag.log(
                "playback",
                "dewidebug not stepping ${failure.itemId.value} down a height: the link is not WEAK " +
                    "[reason=${failure.reason}]",
            )
        }
        val start = startsAt(failure.itemId, failure.positionMs)
        if (start > SABR_START_WINDOW_MS) {
            Diag.log(
                "playback",
                "not trying SABR for ${failure.itemId.value} at ${start}ms (failed at ${failure.positionMs}ms) — " +
                    "it cannot start mid-item, and restarting would lose your place",
            )
        } else if (playOverSabr(failure.positionMs)) {
            Diag.warn(
                "playback",
                "playing ${failure.itemId.value} over SABR instead — the ordinary stream was refused, " +
                    "so the picture is capped at 1080p30 rather than lost",
            )
            attempts = 0
            rescues++
            return
        }
        if (rescuedBelowSabr(failure)) {
            attempts = 0
            rescues++
            return
        }
        Diag.warn("playback", "nothing on disk for ${failure.itemId.value} either; no way to play it is left")
        nothingIsLeft(failure.itemId)
    }

    private suspend fun rescuedBelowSabr(failure: StreamFailure): Boolean {
        val at = failure.positionMs
        val soundIsLeft = rescues < MAX_RESCUES || !soundKeptAtThisStuckPoint
        return (failure.reason == StreamFailure.Reason.Rejected && playTheWholeFile(at)) ||
            playTallerCopy(at, true) ||
            (soundIsLeft && keptTheSound(failure)) ||
            playTallerCopy(at, false)
    }

    /**
     * The sound, if the picture is all that was refused. Tried AFTER the disk (a copy costs no data and cannot stall)
     * and BEFORE moving on, because a video playing as audio is still the thing the person asked for.
     */
    private suspend fun keptTheSound(failure: StreamFailure): Boolean {
        if (!playWithoutThePicture(failure.positionMs)) return false
        soundKeptAtThisStuckPoint = true
        Diag.warn(
            "playback",
            "keeping the sound for ${failure.itemId.value} without its picture — the video " +
                "stream was refused and no copy is on disk",
        )
        return true
    }

    /**
     * Whether the wait we just came out of has been overtaken, in which case this attempt is
     * pointless and possibly harmful. Both waits — the backoff and the one for a network — end
     * here, because time passing is the only thing that makes either case possible.
     *
     * The second case hands the budget back: if the item is playing again, an earlier attempt
     * worked and the stuck point is genuinely over.
     */
    private fun overtaken(failure: StreamFailure, generationAtFailure: Int): Boolean {
        if (generation != generationAtFailure) {
            Diag.log(
                "playback",
                "dropping attempt $attempts for ${failure.itemId.value} — something else started while it waited",
            )
            return true
        }
        if (isPlaying(failure.itemId)) {
            Diag.log(
                "playback",
                "dropping attempt $attempts — ${failure.itemId.value} is playing again, the stuck point is over",
            )
            attempts = 0
            return true
        }
        return false
    }

    /**
     * A retry budget is per stuck point, not per item. Playing on and expiring again later
     * is a different, legitimate failure — a long listen crosses more than one lease — so
     * real progress since the last one earns a fresh budget. Without this, three expiries in
     * one sitting would permanently disable recovery for that item.
     */
    private fun StreamFailure.shouldResetBudget(): Boolean =
        itemId != lastItem || positionMs > lastPositionMs + PROGRESS_MS

    /**
     * How many re-resolves this kind of failure is worth.
     *
     * A [StreamFailure.Reason.Rejected] gets ONE, because the URL's own lease says the address is
     * alive and being turned away — and a newly-signed one is turned away identically. Report
     * 0.1.390 proved it three times over: `expire` 1787013066, then …073, then …081, each freshly
     * signed and each 403 within 150ms, at 12–18 seconds of extraction apiece. The one attempt is
     * kept because a single bad CDN node is real and a fresh URL can land elsewhere; the other two
     * only delayed reaching the audio that was already on the disk.
     *
     * An [StreamFailure.Reason.Expired] keeps the full budget — 0.1.170, paused overnight and
     * resumed in the morning, is genuinely fixed by a fresh URL.
     *
     * A copy at home gets one too: its address never changes, so a server that does not answer is only waited for, a
     * connection timeout at a time, while the item's own stream may still play.
     */
    private fun StreamFailure.budget(): Int =
        if (reason == StreamFailure.Reason.Rejected || playsFromHome()) REFUSED_MAX_ATTEMPTS else maxAttempts

    private companion object {
        const val UNREADABLE_COPY = "⚠️ the saved file could not be read; try again to fetch it fresh"
        const val MAX_ATTEMPTS = 3
        const val QUEUE_FOLLOWS_WITHIN_MS = 1_000L

        /** One, so a bad CDN node is covered and a refusing client is not argued with. */
        const val REFUSED_MAX_ATTEMPTS = 1

        /**
         * How many times the rungs below a working stream may rescue ONE stuck point.
         *
         * Two, so a genuinely re-resolved audio URL gets a second chance while a dead one cannot loop.
         * The ladder must always be able to reach [nothingIsLeft]; this is what guarantees it.
         */
        const val MAX_RESCUES = 2

        /** Multiplied by the attempt number, so the second waits 2s and the third 4s. */
        const val BACKOFF_MS = 2_000L

        /** Playback this much further on means the previous re-resolve worked. */
        const val PROGRESS_MS = 30_000L

        /**
         * How far in SABR is still worth trying. Generous enough to cover a failure during the
         * opening seconds — which is when a refusal almost always lands, the first megabyte being
         * exactly what an unattested client is given — and short enough that no real listening
         * position is ever restarted from zero.
         */
        const val SABR_START_WINDOW_MS = 10_000L
    }
}
