package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class RescueIntent(
    private val controller: PlaybackController,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val guards = mutableMapOf<MediaItemId, Int>()
    private val overridden = mutableSetOf<MediaItemId>()
    private val running = mutableSetOf<Rescue>()
    private var lastFreshStart: FreshStart? = null

    private class FreshStart(val id: MediaItemId, val atMs: Long)

    private class Rescue(val id: MediaItemId, val askedBy: String) : AbstractCoroutineContextElement(Key) {
        @Volatile
        var supersededBy: FreshStart? = null

        @Volatile
        var work: Job? = null

        companion object Key : CoroutineContext.Key<Rescue>
    }

    fun freshPlay(id: MediaItemId) {
        controller.jumps.startedAfresh(id)
        val start = FreshStart(id, clock())
        val (stale, rescuing) = synchronized(guards) {
            lastFreshStart = start
            val others = running.filter { it.id != id }
            others.forEach { it.supersededBy = start }
            others to (id in guards).also { if (it) overridden += id }
        }
        stale.forEach { it.work?.cancel() }
        if (!rescuing) return
        Diag.log("playback", "${id.value} was asked to play afresh during its rescue; the rescue's hold is dropped")
        controller.holdPausedForNextPlay(null)
    }

    fun dropped(askedBy: String, rescued: MediaItemId, playing: MediaItemId) {
        val askedAtMs = synchronized(guards) { lastFreshStart?.takeIf { it.id == playing }?.atMs } ?: clock()
        logDropped(askedBy, rescued, playing, askedAtMs)
    }

    suspend fun stillWanted(rescued: MediaItemId, playing: MediaItemId?): Boolean {
        val rescue = currentCoroutineContext()[Rescue]
        val newer = rescue?.supersededBy
        if (newer != null) {
            logDropped(rescue.askedBy, rescued, newer.id, newer.atMs)
            return false
        }
        if (playing == null || playing == rescued) return true
        dropped(rescue?.askedBy ?: UNKNOWN_ASKER, rescued, playing)
        return false
    }

    private fun logDropped(askedBy: String, rescued: MediaItemId, playing: MediaItemId, askedAtMs: Long) {
        Diag.log(
            "playback",
            "dewidebug $askedBy rescue for ${rescued.value} dropped: ${playing.value} is playing now " +
                "(asked at ${TIME.format(Instant.ofEpochMilli(askedAtMs))})",
        )
    }

    suspend fun keeping(
        id: MediaItemId,
        rescue: String,
        askedBy: String = rescue,
        playsOn: Boolean = false,
        block: suspend () -> Boolean,
    ): Boolean {
        val current = Rescue(id, askedBy)
        guard(current, playsOn)
        controller.jumps.began(id, if (askedBy == rescue) rescue else "$rescue ($askedBy)")
        var holding: Boolean? = null
        fun observe(state: PlaybackState?) {
            if (state?.itemId != id) return
            val wanting = state.wantsToPlay
            val overriding = synchronized(guards) {
                if (wanting) overridden.remove(id)
                id in overridden
            }
            val hold = !wanting && !overriding
            controller.holdPausedForNextPlay(if (hold) id else null)
            if (hold == holding) return
            holding = hold
            Diag.log(
                "playback",
                if (hold) {
                    "${id.value} is paused during its $rescue; whatever the rescue plays will start paused"
                } else {
                    "${id.value} wants to play during its $rescue; the rescue will play it"
                },
            )
        }
        observe(controller.state.value)
        return coroutineScope {
            val watcher = launch { controller.state.collect(::observe) }
            val work = async(current) { block() }
            current.work = work
            if (current.supersededBy != null) work.cancel()
            try {
                work.await()
            } catch (cancelled: CancellationException) {
                val newer = current.supersededBy
                if (newer == null || !isActive) throw cancelled
                logDropped(askedBy, id, newer.id, newer.atMs)
                true
            } finally {
                watcher.cancel()
                controller.jumps.ended(id)
                synchronized(guards) { running -= current }
                if (release(id)) controller.holdPausedForNextPlay(null)
            }
        }
    }

    private fun guard(rescue: Rescue, playsOn: Boolean) = synchronized(guards) {
        guards[rescue.id] = (guards[rescue.id] ?: 0) + 1
        running += rescue
        if (playsOn) overridden += rescue.id
    }

    private fun release(id: MediaItemId): Boolean = synchronized(guards) {
        val left = (guards[id] ?: 1) - 1
        if (left <= 0) {
            guards.remove(id)
            overridden.remove(id)
        } else {
            guards[id] = left
        }
        left <= 0
    }

    private companion object {
        const val UNKNOWN_ASKER = "replay"
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    }
}
