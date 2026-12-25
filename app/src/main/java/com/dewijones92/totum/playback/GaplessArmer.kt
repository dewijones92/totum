package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.kidlock.KidRules
import com.dewijones92.totum.queue.groupRestartIndex
import com.dewijones92.totum.settings.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

internal interface GaplessLine {
    fun nextUp(): PlayableItem?
    fun armedNext(): MediaItemId?
    fun notNow(): String?
    fun metered(): Boolean
    suspend fun arm(allowStream: Boolean): Boolean
    fun disarm(reason: String)
}

internal class GaplessArmer(
    private val states: StateFlow<PlaybackState?>,
    private val line: GaplessLine,
    private val scope: CoroutineScope,
    private val leadMs: Long = LEAD_MS,
) {
    private var triedFor: Pair<MediaItemId, MediaItemId>? = null

    fun start() {
        scope.launch { states.filterNotNull().collect { consider(it) } }
    }

    internal suspend fun consider(state: PlaybackState) {
        val reason = line.notNow()
        if (reason != null) {
            if (line.armedNext() != null) line.disarm(reason)
            return
        }
        if (line.armedNext() == null && !due(state)) return
        val next = line.nextUp()
        takeBackIfStale(next)
        if (next != null && due(state) && fresh(state, next)) arm(state, next)
    }

    private fun takeBackIfStale(next: PlayableItem?) {
        val armed = line.armedNext() ?: return
        if (armed != next?.item?.id) line.disarm("the queue's next is now ${next?.item?.id?.value ?: "nothing"}")
    }

    private fun due(state: PlaybackState): Boolean {
        val remaining = state.durationMs?.let { it - state.positionMs } ?: return false
        if (state.hasEnded || remaining !in 0..leadMs) return false
        return if (state.onCastDevice) state.isPlaying else settled(state, remaining)
    }

    private fun settled(state: PlaybackState, remaining: Long): Boolean =
        state.isPlaying && !state.isBuffering &&
            state.bufferedPositionMs - state.positionMs >= minOf(remaining, SETTLED_AHEAD_MS)

    private fun fresh(state: PlaybackState, next: PlayableItem): Boolean =
        next.item.id != state.itemId && line.armedNext() != next.item.id && triedFor != (state.itemId to next.item.id)

    private suspend fun arm(state: PlaybackState, next: PlayableItem) {
        triedFor = state.itemId to next.item.id
        val onMetered = line.metered()
        val remaining = state.durationMs?.minus(state.positionMs)
        Diag.log(
            "gapless",
            "${remaining}ms left of ${state.itemId.value} — getting ${next.item.id.value} in line " +
                "(metered=$onMetered, cast=${state.onCastDevice})",
        )
        if (!line.arm(!onMetered)) {
            Diag.log("gapless", "${next.item.id.value} was not put in line; the queue will advance as usual")
        }
    }

    companion object {
        const val LEAD_MS: Long = LONGEST_SILENT_TAIL_MS + 15_000
        const val SETTLED_AHEAD_MS: Long = 10_000
    }
}

internal fun gaplessNotNow(
    settings: AppPreferences.Settings,
    sleepsAfterPlaying: Boolean,
    exploring: Boolean = false,
    lastOfItsGroup: Boolean = false,
    kidLocked: Boolean = false,
    playingGroup: String? = null,
): String? {
    val repeat = KidRules.repeat(kidLocked, playingGroup, settings.repeatMode)
    return when {
        !settings.gaplessQueue -> "gapless queue is off in Settings"
        exploring && KidRules.explores(kidLocked) -> "Explore is on: a related video follows, not the queue's next"
        !KidRules.autoPlay(kidLocked, settings.autoPlayNext) -> "auto-play next is off"
        repeat == RepeatMode.ONE -> "repeat one is on"
        repeat.repeatsGroup && lastOfItsGroup -> "repeat group is on and this is its group's last item"
        sleepsAfterPlaying -> "the sleep timer stops after this item"
        else -> null
    }
}

internal fun startGapless(container: AppContainer, metered: () -> Boolean) {
    val controller = container.playbackController
    val queue = container.playbackQueue
    val line = object : GaplessLine {
        override fun nextUp() = queue.peekNext()
        override fun armedNext() = controller.armedNext
        override fun notNow() = container.appPreferences.settings.value.let { settings ->
            gaplessNotNow(
                settings,
                sleepsAfterPlaying = container.sleepTimer.stopsAfterItem
                    .let { it != null && it == controller.state.value?.itemId },
                exploring = container.exploreMode.on.value,
                lastOfItsGroup = controller.state.value?.itemId
                    ?.let { groupRestartIndex(queue.state.value, it) != null } == true,
                kidLocked = container.kidLock.playsForKids.value,
                playingGroup = queue.state.value.current?.group?.id,
            )
        }
        override fun metered() = metered()
        override suspend fun arm(allowStream: Boolean) = queue.armNext(allowStream)
        override fun disarm(reason: String) = controller.disarmNext(reason)
    }
    GaplessArmer(controller.state, line, container.applicationScope).start()
    container.applicationScope.launch {
        controller.events.filterIsInstance<PlaybackEvent.CrossedOver>().collect { event ->
            val adopted = queue.adoptCrossover(event.itemId)
            Diag.log(
                "advance",
                "${event.fromItemId.value} ${if (event.finished) "ended" else "was skipped"}; the player " +
                    "crossed to ${event.itemId.value} by itself -> queue adopted=$adopted",
            )
        }
    }
}
