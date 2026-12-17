package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.TargetSleep
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.playback.FadeRamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class SleepPlayback(
    val itemId: String?,
    val positionMs: Long?,
    val durationMs: Long?,
    val live: Boolean,
)

@Suppress("TooManyFunctions", "LongParameterList")
internal class DeckSleep(
    private val label: String,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val player: TargetPlayer,
    private val volume: TargetVolume?,
    private val playback: () -> SleepPlayback,
    private val pause: suspend () -> Unit,
    private val switchOff: suspend () -> Unit = {},
    private val stop: suspend () -> Unit = {},
) {
    private class Armed(
        val kind: SleepKind,
        val deadlineMs: Long,
        val itemIds: List<String>,
        val title: String?,
        val ramp: FadeRamp,
        switchOff: Boolean,
        val stop: Boolean,
        val treat: Boolean,
    ) {
        @Volatile
        var switchOff: Boolean = switchOff
        var job: Job? = null
        var fade: VolumeFade? = null
        var base: Int? = null
        val writes = Mutex()
        var closed = false
        var lastGain = 1f
        var lastSet: Int? = null
        var noFadeLogged = false
    }

    @Volatile
    private var armed: Armed? = null

    suspend fun arm(ask: TargetSleepAsk) {
        release("replaced by a new timer")
        val fade = ask.fadeSeconds.coerceIn(0, MAX_FADE_SECONDS).seconds
        val total = ask.seconds.coerceIn(1, MAX_SLEEP_SECONDS).seconds
        val timed = ask.kind == SleepKind.AFTER_TIME
        val sleep = Armed(
            kind = ask.kind,
            deadlineMs = if (timed) clock() + total.inWholeMilliseconds else 0,
            itemIds = ask.itemIds,
            title = ask.title,
            ramp = FadeRamp(if (timed) minOf(fade, total) else fade),
            switchOff = ask.switchOff,
            stop = ask.stop,
            treat = ask.treat,
        )
        armed = sleep
        Diag.log(
            "sleep",
            "dewidebug sleep timer armed on $label: ${ask.kind} " +
                (if (timed) "in $total" else "after ${ask.itemIds.size} item(s) ending ${ask.itemIds.lastOrNull()}") +
                ", fade ${sleep.ramp.length}" +
                if (sleep.switchOff) ", then switch it off" else if (sleep.stop) ", then stop it" else "",
        )
        sleep.job = scope.launch { if (timed) countDown(sleep) else watchItems(sleep) }
    }

    suspend fun release(why: String): Boolean {
        val sleep = armed ?: return false
        armed = null
        sleep.job?.cancel()
        restore(sleep, why)
        Diag.log("sleep", "dewidebug sleep timer on $label released: $why")
        return true
    }

    fun switchesOff(): Boolean = armed?.switchOff == true

    fun switchOffWhenItEnds(switchOff: Boolean): Boolean {
        val sleep = armed
        if (sleep == null) {
            Diag.log(
                "sleep",
                "dewidebug sleep timer on $label: asked to ${if (switchOff) "" else "not "}switch off when it ends, " +
                    "but no timer is armed (it ended or was cancelled first); nothing armed, nothing changed",
            )
            return false
        }
        val was = sleep.switchOff
        sleep.switchOff = switchOff
        Diag.log(
            "sleep",
            "dewidebug sleep timer on $label: switch off when it ends $was -> $switchOff, asked from the phone; " +
                "the ${sleep.kind} timer, its fade (${sleep.ramp.length}) and its title are kept",
        )
        return true
    }

    suspend fun takeTreat(): Boolean? {
        val sleep = armed?.takeIf { it.treat } ?: return null
        armed = null
        sleep.job?.cancel()
        restore(sleep, "the treat's last item ended before its countdown")
        Diag.log(
            "sleep",
            "dewidebug treat timer on $label taken early: the last item ended with the countdown still running " +
                "(switchOff=${sleep.switchOff} stop=${sleep.stop})",
        )
        return sleep.switchOff
    }

    fun endsWith(itemId: String): Boolean =
        armed?.takeIf { it.kind == SleepKind.AFTER_ITEMS }?.itemIds?.lastOrNull() == itemId

    fun leftItems(itemId: String): Boolean =
        armed?.takeIf { it.kind == SleepKind.AFTER_ITEMS }?.let { itemId !in it.itemIds } == true

    suspend fun personSetVolume(wanted: Int): Boolean {
        val sleep = armed ?: return false
        val base = sleep.base ?: return false
        if (!sleep.ramp.faded) return false
        val kept = minOf(base, wanted)
        Diag.log(
            "sleep",
            "dewidebug sleep fade on $label: the person set the volume to $wanted during the fade; " +
                "the fade now runs from $kept (never above the $base it began at)",
        )
        sleep.base = kept
        sleep.lastSet = null
        apply(sleep)
        return true
    }

    fun state(): TargetSleep? {
        val sleep = armed ?: return null
        val current = playback().itemId
        val at = sleep.itemIds.indexOf(current)
        return TargetSleep(
            kind = sleep.kind,
            remainingMs = if (sleep.kind == SleepKind.AFTER_TIME) {
                (sleep.deadlineMs - clock()).coerceAtLeast(0)
            } else {
                null
            },
            itemsLeft = if (sleep.kind == SleepKind.AFTER_ITEMS) sleep.itemIds.size - at.coerceAtLeast(0) else 0,
            title = sleep.title,
            fadeSeconds = sleep.ramp.length.inWholeSeconds.toInt(),
            fading = sleep.ramp.faded,
            switchesOff = sleep.switchOff,
        )
    }

    private suspend fun countDown(sleep: Armed) {
        while (true) {
            val remaining = (sleep.deadlineMs - clock()).coerceAtLeast(0).milliseconds
            step(sleep, remaining)
            if (remaining <= Duration.ZERO) break
            delay(
                if (sleep.ramp.due(remaining)) {
                    FADE_TICK
                } else {
                    (remaining - sleep.ramp.length).coerceIn(FADE_TICK, TICK)
                }
            )
        }
        fire(sleep)
    }

    private suspend fun watchItems(sleep: Armed) {
        while (true) {
            val remaining = remainingInLast(sleep)
            if (remaining != null) step(sleep, remaining)
            delay(if (remaining != null && sleep.ramp.due(remaining)) FADE_TICK else TICK)
        }
    }

    private fun remainingInLast(sleep: Armed): Duration? {
        val facts = playback()
        if (facts.itemId != sleep.itemIds.lastOrNull()) return null
        val duration = facts.durationMs?.takeIf { it > 0 && !facts.live }
        val position = facts.positionMs
        if (duration == null || position == null) {
            noFade(sleep, "${facts.itemId} is live or has no known length")
            return null
        }
        return (duration - position).coerceAtLeast(0).milliseconds
    }

    private suspend fun step(sleep: Armed, remaining: Duration) {
        if (armed !== sleep) return
        if (!sleep.ramp.faded && sleep.ramp.due(remaining)) {
            sleep.fade = if (volume != null) volume.beginFade() else playerFade()
            sleep.base = sleep.fade?.basePercent
            if (sleep.base == null) return noFade(sleep, "its volume is not known")
        }
        val base = sleep.base ?: return
        val gain = sleep.ramp.next(remaining, "$label's volume (from $base%)") ?: return
        sleep.lastGain = gain
        apply(sleep)
    }

    private suspend fun apply(sleep: Armed) {
        val base = sleep.base ?: return
        val level = (base * sleep.lastGain).roundToInt().coerceIn(0, base)
        if (level == sleep.lastSet) return
        sleep.lastSet = level
        sleep.writes.withLock {
            if (sleep.closed) {
                Diag.log(
                    "sleep",
                    "dewidebug sleep fade on $label: a write of $level% came after the timer ended, dropped",
                )
            } else {
                sleep.fade?.set(level)
            }
        }
    }

    private fun playerFade(): VolumeFade? = player.fadeBasePercent?.let { PlayerFade(player, it) }

    private fun noFade(sleep: Armed, why: String) {
        if (sleep.noFadeLogged) return
        sleep.noFadeLogged = true
        Diag.log("sleep", "dewidebug sleep timer on $label: no fade, $why; playback still stops")
    }

    private suspend fun fire(sleep: Armed) {
        Diag.log("sleep", "dewidebug sleep timer on $label fires: the countdown ended, pausing")
        try {
            pause()
            delay(RESTORE_AFTER_PAUSE)
        } finally {
            if (armed === sleep) armed = null
            restore(sleep, "the countdown ended and playback was paused")
        }
        if (sleep.switchOff) {
            Diag.log("sleep", "dewidebug sleep timer on $label: the volume is back, now switching it off")
            switchOff()
        } else if (sleep.stop) {
            Diag.log("sleep", "dewidebug sleep timer on $label: the volume is back, now stopping it")
            stop()
        }
    }

    private suspend fun restore(sleep: Armed, why: String) = withContext(NonCancellable) {
        sleep.writes.withLock {
            sleep.closed = true
            if (!sleep.ramp.end(why)) return@withLock
            val base = sleep.base ?: return@withLock
            val put = sleep.fade?.set(base) ?: false
            if (put) {
                Diag.log("sleep", "dewidebug sleep timer on $label: volume back to $base% after the fade")
            } else {
                Diag.warn(
                    "sleep",
                    "dewidebug sleep timer on $label: the volume could not be put back to $base% after the fade " +
                        "(its volume control is gone); it keeps whatever level it has, and nothing else was made " +
                        "louder in its place",
                )
            }
        }
    }

    private class PlayerFade(private val player: TargetPlayer, private val base: Int) : VolumeFade {
        override val basePercent: Int = base

        override suspend fun set(percent: Int): Boolean {
            player.volume(minOf(percent, base))
            return true
        }
    }

    private companion object {
        val TICK: Duration = 1.seconds
        val FADE_TICK: Duration = 250.milliseconds
        val RESTORE_AFTER_PAUSE: Duration = 1.seconds
        const val MAX_FADE_SECONDS = 60
        const val MAX_SLEEP_SECONDS = 12 * 60 * 60
    }
}
