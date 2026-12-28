package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.TvPlayer
import com.dewijones92.totum.playback.cast.tv.dlna.Held.Step
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Suppress("TooManyFunctions")
public class OtherApps internal constructor(
    private val memory: SenderMemory,
    private val player: TvPlayer,
    private val clock: () -> Long,
    private val unlessAPhoneIsHere: (() -> Unit) -> Boolean,
    private val onChange: () -> Unit,
) {
    private val loads = AtomicLong()
    private val quietUntilMs = ConcurrentHashMap<String, Long>()
    private val lock = Any()

    @Volatile internal var onHeard: () -> Unit = {}

    @Volatile internal var held: Held? = null
        private set

    internal val loudness = Loudness(player)

    internal val standing: Standing get() = Standing.of(held, player.now())

    internal val isPlaying: Boolean get() = held.let { it?.step == Step.GIVEN && !it.isOver(player.now()) }

    internal val face: TvFace? get() = held?.takeIf { it.shown }?.face(player.now())

    internal fun set(sender: Sender, item: SentItem): Refusal? {
        val known = knows(sender)
        val refusal = if (known) null else item.refusal ?: whyNotAsk(sender)
        if (refusal != null) {
            Diag.warn(TAG, "dewidebug what ${sender.said()} sent is refused without a question: $refusal, $item")
            return refusal
        }
        val step = when {
            item.trouble != null -> Step.REFUSED
            known -> Step.STOPPED
            else -> Step.ASKING
        }
        val free = unlessAPhoneIsHere {
            synchronized(lock) {
                val before = held
                val since = before?.takeIf { step == Step.ASKING && it.step == Step.ASKING }?.sinceMs ?: clock()
                if (before?.step == Step.GIVEN) player.stop()
                held = Held(loads.incrementAndGet(), sender, item, step, since)
            }
        }
        Diag.log(TAG, "dewidebug ${sender.said()} sent $item: ${if (free) "$step" else "refused, a phone has the TV"}")
        if (!free) return Refusal.LOCKED
        tell()
        return item.refusal
    }

    internal fun play(sender: Sender): Refusal? {
        val now = held ?: return Refusal.NO_TRANSITION
        if (!mayUse(sender, now)) return Refusal.NOT_AUTHORIZED
        return when (now.step) {
            Step.ASKING -> null.also { change(now) { copy(play = true) } }
            Step.REFUSED -> now.item.refusal ?: Refusal.NOT_AUTHORIZED
            Step.STOPPED -> give(now)
            Step.GIVEN -> goOn(now)
        }
    }

    internal fun pause(sender: Sender): Refusal? {
        val now = held ?: return Refusal.NO_TRANSITION
        return when {
            !mayUse(sender, now) -> Refusal.NOT_AUTHORIZED
            now.step == Step.ASKING -> null.also { change(now) { copy(play = false) } }
            now.step != Step.GIVEN || now.isOver(player.now()) -> Refusal.NO_TRANSITION
            else -> onPlayer(now) { player.pause() }
        }
    }

    internal fun seek(sender: Sender, positionMs: Long): Refusal? {
        val now = held ?: return Refusal.NO_TRANSITION
        return when {
            !mayUse(sender, now) -> Refusal.NOT_AUTHORIZED
            now.step == Step.REFUSED -> Refusal.NO_TRANSITION
            now.step != Step.GIVEN || now.isOver(player.now()) ->
                null.also { change(now) { copy(step = resting(now.step), startAtMs = positionMs) } }
            else -> onPlayer(now) { player.seekTo(positionMs) }
        }
    }

    internal fun stop(sender: Sender): Refusal? {
        val now = held ?: return null
        if (!mayUse(sender, now)) return Refusal.NOT_AUTHORIZED.takeIf { now.step == Step.GIVEN }
        Diag.log(TAG, "dewidebug ${sender.said()} stops it")
        if (now.step == Step.ASKING) change(now) { null } else halt(shown = true)
        return null
    }

    internal fun turn(sender: Sender, how: Loudness.() -> Unit): Refusal? = when {
        !knows(sender) -> Refusal.NOT_AUTHORIZED
        !unlessAPhoneIsHere { loudness.how() } -> Refusal.LOCKED
        else -> null.also { onHeard() }
    }

    public fun answer(sender: Sender, yes: Boolean) {
        val asked = held?.takeIf { it.step == Step.ASKING && it.sender.address == sender.address } ?: return
        Diag.log(TAG, "dewidebug ${sender.said()} ${if (yes) "is allowed from now on" else "is not allowed"}")
        if (yes) {
            memory.allow(asked.sender)
            if (asked.play) give(asked) else change(asked) { copy(step = Step.STOPPED, sinceMs = clock()) }
        } else {
            quietUntilMs.values.removeAll { it <= clock() }
            quietUntilMs[sender.address] = clock() + QUIET_MS
            change(asked) { copy(step = Step.REFUSED, shown = false) }
        }
    }

    public fun forget(sender: Sender) {
        Diag.log(TAG, "dewidebug ${sender.said()} is forgotten")
        memory.forget(sender.address)
        quietUntilMs.remove(sender.address)
        if (held?.sender?.address == sender.address) letGo()
    }

    public fun letGo() {
        halt(shown = false)
        synchronized(lock) { held = null }
        tell()
    }

    internal fun leave(): Boolean {
        val now = held?.takeIf { it.shown } ?: return false
        if (now.step == Step.ASKING) answer(now.sender, yes = false) else halt(shown = false)
        return true
    }

    internal fun aPhoneComes() {
        val was = synchronized(lock) { held.also { held = null } } ?: return
        Diag.log(TAG, "dewidebug a Totum phone comes, so what ${was.sender.said()} sent gives way [${was.step}]")
        onHeard()
    }

    internal fun press(key: TvKey): Boolean {
        val held = held?.takeIf { it.step == Step.GIVEN } ?: return false
        val now = player.now()
        Diag.log(TAG, "dewidebug the remote: $key, playing=${now.playing}")
        when (key) {
            TvKey.PLAY_PAUSE -> if (now.playing) player.pause() else goOn(held)
            TvKey.PLAY -> goOn(held)
            TvKey.PAUSE -> player.pause()
            TvKey.BACK -> player.seekTo((now.positionMs - SeekSteps.BACK_MS).coerceAtLeast(0))
            TvKey.FORWARD -> player.seekTo(
                (now.positionMs + SeekSteps.FORWARD_MS).let { now.durationMs?.let(it::coerceAtMost) ?: it },
            )
            TvKey.PREVIOUS, TvKey.NEXT -> Unit
        }
        return true
    }

    internal fun tick() {
        val now = held ?: return
        val at = clock()
        val over = now.isOver(player.now())
        when {
            now.step == Step.ASKING -> if (at - now.sinceMs >= ASKS_MS) {
                Diag.log(TAG, "dewidebug nobody answered about ${now.sender.said()}, so it is not allowed")
                change(now) { copy(step = Step.REFUSED, shown = false) }
            }
            over && now.overAtMs == null -> synchronized(lock) { if (held === now) held = now.copy(overAtMs = at) }
            over && at - (now.overAtMs ?: at) >= RESTS_MS -> halt(shown = false)
            now.step != Step.GIVEN && now.shown && at - now.sinceMs >= RESTS_MS -> change(now) { copy(shown = false) }
        }
    }

    private fun knows(sender: Sender) = memory.allowed().any { it.address == sender.address }

    private fun mayUse(sender: Sender, held: Held) = held.sender.address == sender.address || knows(sender)

    private fun whyNotAsk(sender: Sender): Refusal? {
        val other = held?.takeIf { it.sender.address != sender.address }
        return when {
            clock() < (quietUntilMs[sender.address] ?: Long.MIN_VALUE) -> Refusal.NOT_AUTHORIZED
            other?.step == Step.ASKING || other != null && isPlaying -> Refusal.LOCKED
            else -> null
        }
    }

    private fun goOn(now: Held): Refusal? =
        if (now.isOver(player.now())) give(now.copy(startAtMs = 0)) else onPlayer(now) { player.play() }

    private fun give(from: Held): Refusal? {
        val next = from.copy(
            load = loads.incrementAndGet(),
            step = Step.GIVEN,
            sinceMs = clock(),
            overAtMs = null,
            shown = true,
        )
        val item = next.item
        val free = unlessAPhoneIsHere {
            synchronized(lock) {
                held = next
                player.load(
                    TvLoad(
                        next.load,
                        item.url,
                        next.startAtMs,
                        play = true,
                        rate = 1f,
                        title = item.title,
                        mime = item.mime,
                        anyAddress = true,
                        playWhatYouCan = true,
                    ),
                )
            }
        }
        Diag.log(TAG, "dewidebug load ${next.load} from ${next.sender.said()} at ${next.startAtMs}ms, given=$free")
        tell()
        return Refusal.LOCKED.takeUnless { free }
    }

    private fun onPlayer(now: Held, work: () -> Unit): Refusal? {
        val free = unlessAPhoneIsHere { synchronized(lock) { if (held === now) work() } }
        return Refusal.LOCKED.takeUnless { free }
    }

    private fun halt(shown: Boolean) {
        synchronized(lock) {
            val now = held ?: return
            if (now.step == Step.GIVEN) player.stop()
            held = now.copy(
                step = resting(now.step),
                play = false,
                startAtMs = 0L,
                sinceMs = clock(),
                overAtMs = null,
                shown = shown,
            )
        }
        tell()
    }

    private fun resting(step: Step) = if (step == Step.GIVEN) Step.STOPPED else step

    private fun change(from: Held, to: Held.() -> Held?) {
        synchronized(lock) { if (held === from) held = from.to() }
        tell()
    }

    private fun tell() {
        onHeard()
        onChange()
    }

    private fun Sender.said() = "\"$name\" ($address)"

    internal companion object {
        private const val TAG = "tv-dlna"
        const val ASKS_MS = 120_000L
        const val QUIET_MS = 120_000L
        const val RESTS_MS = 60_000L
    }
}

internal class Loudness(private val player: TvPlayer) {
    @Volatile private var before: Int? = null

    val percent: Int get() = player.now().volumePercent ?: 0

    val muted: Boolean get() = before != null

    fun set(percent: Int) {
        before = null
        player.volume(percent)
    }

    fun mute(on: Boolean) {
        val was = before
        when {
            on && was == null -> {
                before = percent
                player.volume(0)
            }
            !on && was != null -> set(was)
        }
    }
}
