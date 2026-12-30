package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.JellyfinApi
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinResume
import com.dewijones92.totum.data.jellyfin.LocalResume
import com.dewijones92.totum.data.jellyfin.ResumeVerdict
import com.dewijones92.totum.domain.JellyfinIds
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

internal class JellyfinResumeStore(
    private val inner: PlaybackProgressStore,
    private val api: () -> JellyfinApi?,
    private val offline: () -> Boolean,
    private val scope: CoroutineScope,
    private val unsent: UnsentPositions,
    signIn: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val readTimeoutMs: Long = READ_TIMEOUT_MS,
    private val pushEveryMs: Long = PUSH_EVERY_MS,
) : PlaybackProgressStore by inner {

    private val scheduled = ConcurrentHashMap.newKeySet<String>()
    private val sendingUnsent = Mutex()
    private val nobodyKeepsPlaces = NobodyKeepsPlaces(signIn, clock, askAgainMs = RETRY_REFUSED_MS)

    /** From when a position that goes through is a reason to try the waiting ones too. Null: none is known to wait. */
    @Volatile
    private var othersDueAt: Long? = null

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? {
        val jellyfinId = jellyfinIdOf(itemId) ?: return inner.resumePositionMs(itemId)
        val localPosition = inner.resumePositionMs(itemId)
        val local = LocalResume(
            localPosition,
            inner.lastSavedAtEpochMs(itemId),
            inner.playState(itemId) is PlayState.Played,
        )
        val remote = readRemote(itemId, jellyfinId) ?: return localPosition.also {
            Diag.log(TAG, "${itemId.value}: resuming from this phone's own $local (the Pi's was not read)")
        }
        val pending = unsent.of(jellyfinId)
        if (pending != null && (remote.atMs <= 0L || pending.atMs >= remote.atMs)) {
            Diag.log(
                TAG,
                "dewidebug ${itemId.value}: keeping phone place over Jellyfin's older $remote " +
                    "because a newer unsent update waits [$pending]",
            )
            return localPosition
        }
        return when (val verdict = JellyfinResume.decide(local, remote.takeIf { it.id.isNotBlank() })) {
            is ResumeVerdict.UseLocal -> {
                Diag.log(
                    TAG,
                    "${itemId.value}: resume kept from this phone [phone=$local jellyfin=$remote]: ${verdict.reason}",
                )
                localPosition
            }
            is ResumeVerdict.AdoptRemote -> {
                if (pending != null) unsent.remove(pending)
                adopt(itemId, local, verdict)
            }
        }
    }

    private suspend fun adopt(itemId: MediaItemId, local: LocalResume, verdict: ResumeVerdict.AdoptRemote): Long? {
        val remote = verdict.remote
        Diag.log(
            TAG,
            "${itemId.value}: resume taken from Jellyfin [phone=$local jellyfin=$remote]: ${verdict.reason}",
        )
        when {
            remote.played -> inner.setPlayed(itemId, true)
            else -> {
                if (local.played) inner.setPlayed(itemId, false)
                inner.save(itemId, remote.positionMs, remote.durationMs, Chosen.AS_A_RECORD)
            }
        }
        return inner.resumePositionMs(itemId)
    }

    private suspend fun readRemote(itemId: MediaItemId, jellyfinId: String): JellyfinProgress? {
        val client = api() ?: return null.also { Diag.log(TAG, "${itemId.value}: no home server, not asked") }
        if (offline()) return null.also { Diag.log(TAG, "${itemId.value}: offline, the Pi was not asked") }
        if (!nobodyKeepsPlaces.mayAskFor(jellyfinId)) return null
        val answer = withTimeoutOrNull(readTimeoutMs) { client.progress(listOf(jellyfinId)) }
        if (answer is HomeAnswer.Ok) nobodyKeepsPlaces.over()
        return when (answer) {
            null -> null.also { Diag.warn(TAG, "${itemId.value}: the Pi did not answer within ${readTimeoutMs}ms") }
            is HomeAnswer.No -> null.also {
                if (answer.notSetUp) {
                    nobodyKeepsPlaces.told(jellyfinId, answer.reason)
                } else {
                    Diag.warn(TAG, "${itemId.value}: the Pi said no: ${answer.reason}")
                }
            }
            is HomeAnswer.Ok -> answer.value.progress.firstOrNull { it.id == jellyfinId }
                ?: JellyfinProgress(id = "")
        }
    }

    override suspend fun save(itemId: MediaItemId, positionMs: Long, durationMs: Long?, chosen: Chosen) {
        inner.save(itemId, positionMs, durationMs, chosen)
        val jellyfinId = jellyfinIdOf(itemId) ?: return
        if (chosen == Chosen.AS_A_RECORD) return
        val played = inner.playState(itemId) is PlayState.Played
        val shown = JellyfinProgress(jellyfinId, if (played) 0 else positionMs, durationMs, played, clock())
        queue(jellyfinId, shown, immediate = chosen == Chosen.BY_SEEKING)
    }

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        val duration = inner.durationMs(itemId)
        inner.setPlayed(itemId, played)
        val jellyfinId = jellyfinIdOf(itemId) ?: return
        queue(jellyfinId, JellyfinProgress(jellyfinId, 0, duration, played, clock()), immediate = true)
    }

    private fun queue(jellyfinId: String, progress: JellyfinProgress, immediate: Boolean) {
        unsent.put(progress)
        if (immediate) {
            scope.launch { flush(jellyfinId) }
        } else if (scheduled.add(jellyfinId)) {
            scope.launch {
                delay(pushEveryMs)
                scheduled.remove(jellyfinId)
                flush(jellyfinId)
            }
        }
    }

    private suspend fun flush(jellyfinId: String) {
        val progress = unsent.of(jellyfinId) ?: return
        val sending = send(progress)
        val due = othersDueAt
        if (sending != Sending.TAKEN) {
            othersWaitAfter(sending)
        } else if (due != null && clock() >= due) {
            sendUnsent("the home server is taking positions again")
        }
    }

    /** A refusal may be for good (the film is gone from Jellyfin), so it is not asked about again with every push. */
    private fun othersWaitAfter(sending: Sending) {
        val due = clock() + if (sending == Sending.REFUSED) RETRY_REFUSED_MS else 0L
        othersDueAt = minOf(othersDueAt ?: due, due)
    }

    suspend fun sendUnsent(why: String) {
        sendingUnsent.withLock {
            if (nobodyKeepsPlaces.isKnown()) return
            othersDueAt = null
            val waiting = unsent.oldestFirst()
            if (waiting.isNotEmpty()) {
                Diag.log(TAG, "${waiting.size} position(s) waiting for the Pi, trying now: $why")
            }
            for (progress in waiting) {
                if (clock() - progress.atMs > KEEP_UNSENT_MS) {
                    unsent.remove(progress)
                    Diag.warn(TAG, "${progress.id}: position given up on, it waited over 30 days [$progress]")
                } else {
                    val sending = send(progress)
                    if (sending != Sending.TAKEN) othersWaitAfter(sending)
                    if (sending == Sending.NOT_REACHED || sending == Sending.NOT_SET_UP) break
                }
            }
        }
    }

    private enum class Sending { TAKEN, REFUSED, NOT_REACHED, NOT_SET_UP }

    private suspend fun send(progress: JellyfinProgress): Sending {
        val client = api()
        if (client == null || offline()) {
            val why = if (client == null) "no home server" else "offline"
            Diag.log(TAG, "${progress.id}: position kept to send later ($why) [$progress]")
            return Sending.NOT_REACHED
        }
        if (nobodyKeepsPlaces.isKnown()) return Sending.NOT_SET_UP
        return when (val answer = client.report(progress)) {
            is HomeAnswer.Ok -> {
                nobodyKeepsPlaces.over()
                val newest = unsent.remove(progress)
                Diag.log(
                    TAG,
                    "${progress.id}: sent to the Pi [sent=$progress] -> Jellyfin now holds [${answer.value}]" +
                        if (newest) "" else "; a newer one is waiting",
                )
                Sending.TAKEN
            }
            is HomeAnswer.No -> notTaken(progress, answer)
        }
    }

    private fun notTaken(progress: JellyfinProgress, answer: HomeAnswer.No): Sending {
        if (answer.notSetUp) {
            nobodyKeepsPlaces.told(progress.id, answer.reason)
            return Sending.NOT_SET_UP
        }
        Diag.warn(
            TAG,
            "${progress.id}: the Pi did not take the position, kept to send later [$progress]: ${answer.reason}",
        )
        return if (answer.unreachable) Sending.NOT_REACHED else Sending.REFUSED
    }

    private fun jellyfinIdOf(itemId: MediaItemId): String? =
        itemId.value.takeIf { it.startsWith(JellyfinIds.PREFIX) }?.removePrefix(JellyfinIds.PREFIX)

    companion object {
        const val TAG = "jellyfin-resume"
        const val READ_TIMEOUT_MS = 1_500L
        const val PUSH_EVERY_MS = 30_000L
        const val RETRY_REFUSED_MS = 10L * 60 * 1000
        const val KEEP_UNSENT_MS = 30L * 24 * 60 * 60 * 1000
    }
}
