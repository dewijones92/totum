package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Step
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Tried
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.domain.sending.inOneLine
import com.dewijones92.totum.domain.sending.isPlaying

/**
 * Writes down what happens while items are sent to one device. The code that decides calls it, on the phone and on
 * the Pi alike, and nothing else makes a [Sending]. [tell] gets all of them after each change, and one without an item
 * while there is only the device. A step of the device needs no item id. What is told about an item that was not begun,
 * or was let go, is passed over: it comes from a try that is over. Only the last few items are kept and the one that
 * plays, for they are all told each time. A device fetches [from] here unless told otherwise.
 *
 * [tell] is called while the recorder is locked, so that what is told comes in the order in which it happened. It must
 * only hand the list over, to a flow for example: whatever waits in it holds up the code that sends.
 */
public class SendingRecorder(
    private var to: Receiver,
    private val times: UsualTimes = UsualTimes(),
    now: () -> Long = System::currentTimeMillis,
    private val from: ComesFrom = ComesFrom.UNKNOWN,
    private val tell: (List<Sending>) -> Unit,
) {
    internal val clock: () -> Long = now
    private var device = Sending(to = to, steps = StepKind.OF_THE_DEVICE.map(::Step), startedAtMs = now())
    internal val items = LinkedHashMap<String, Sending>()

    /** Made ready while another one still plays. What happens to them is written down, and told once they go. */
    internal val early = HashSet<String>()

    /** Can be set at any moment, also before the item is begun. */
    @get:Synchronized
    public var onlySound: OnlySound? = null
        @Synchronized set(value) {
            val before = field
            field = value
            items.values.filter { it.toldWith(before) != it.toldWith(value) }.forEach { publish(it) }
        }

    /** What a step was before it failed, for when the failure turns out to be over. */
    internal val beforeFailing = HashMap<Pair<String?, StepKind>, StepState>()

    @Synchronized
    public fun receiver(learned: (Receiver) -> Receiver) {
        val next = learned(to)
        if (next == to) return
        to = next
        publish(device)
    }

    @Synchronized
    public fun begin(itemId: String) {
        items.remove(itemId)
        val playsNow = items.values.lastOrNull { it.isPlaying }?.itemId
        while (items.size >= ITEMS_KEPT) items.remove(items.keys.first { it != playsNow })
        beforeFailing.keys.removeAll { (id, _) -> id != null && id !in items }
        items[itemId] = anItem(itemId, to, from, clock())
        publish(items.getValue(itemId))
    }

    /** The way that was tried is dropped and another one follows. */
    @Synchronized
    public fun tryAnotherWay(itemId: String, why: Why) {
        val before = items[itemId] ?: return
        beforeFailing.keys.removeAll { it.first == itemId }
        val dropped = Tried(before.toldWith(onlySound).picture, before.sound, why, clock() - before.startedAtMs)
        items[itemId] = anItem(itemId, to, from, clock()).copy(tried = before.tried + dropped, without = before.without)
        publish(items.getValue(itemId))
    }

    /** For everything but the steps. */
    @Synchronized
    public fun about(itemId: String, facts: Sending.() -> Sending) {
        val before = items[itemId] ?: return
        change(before, before.facts().copy(steps = before.steps))
    }

    public fun going(kind: StepKind, itemId: String? = null, percent: Int? = null): Unit = move(kind, itemId) { state ->
        when (state) {
            is StepState.Going -> state.copy(percent = percent ?: state.percent)
            is StepState.Done, is StepState.Hangs, StepState.NotNeeded -> state
            else -> StepState.Going(clock(), percent)
        }
    }

    public fun done(kind: StepKind, itemId: String? = null): Unit = move(kind, itemId) { state ->
        if (state is StepState.Done) state else StepState.Done(state.startedAt()?.let { clock() - it })
    }

    /** Only a watch says this, after the time it allows. */
    public fun hangs(kind: StepKind, itemId: String? = null): Unit = move(kind, itemId) { state ->
        when (state) {
            is StepState.Done, is StepState.Failed, is StepState.Hangs -> state
            else -> StepState.Hangs(state.startedAt() ?: clock(), times.of(to.way, kind))
        }
    }

    public fun failed(kind: StepKind, why: Why, itemId: String? = null): Unit = move(kind, itemId) { state ->
        if (state !is StepState.Failed) beforeFailing[itemId to kind] = state
        StepState.Failed(why, state.startedAt()?.let { clock() - it })
    }

    public fun notNeeded(kind: StepKind, itemId: String): Unit = move(kind, itemId) { StepState.NotNeeded }

    public fun cannotSee(kind: StepKind, why: Unseen, itemId: String): Unit =
        move(kind, itemId) { StepState.CannotSee(why) }

    @Synchronized
    public fun forget(itemId: String) {
        beforeFailing.keys.removeAll { it.first == itemId }
        early.remove(itemId)
        if (items.remove(itemId) != null) publish(device)
    }

    @Synchronized
    internal fun move(kind: StepKind, itemId: String?, next: (StepState) -> StepState) {
        val before = (if (kind.ofTheDevice) device else items[itemId]) ?: return
        val state = before.steps.first { it.kind == kind }.state
        val after = next(state)
        if (after == state) return
        if (after is StepState.Done) after.tookMs?.let { times.took(to.way, kind, it) }
        val moved = before.copy(steps = before.steps.map { if (it.kind == kind) Step(kind, after) else it })
        val plays = kind == StepKind.PLAYING && after is StepState.Done
        change(before, if (plays) moved.nowThatItPlays(clock()) else moved)
    }

    private fun change(before: Sending, after: Sending) {
        if (after == before) return
        val itemId = after.itemId
        if (itemId == null) device = after else items[itemId] = after
        publish(after, worthALine = after.withoutCounts() != before.withoutCounts())
    }

    internal fun publish(changed: Sending, worthALine: Boolean = true) {
        val whole = { sending: Sending ->
            val steps = if (sending.itemId == null) sending.steps else device.steps + sending.steps
            sending.toldWith(onlySound).copy(to = to, steps = steps, saidAtMs = clock())
        }
        val ahead = if (changed.itemId in early) "made ready ahead: " else ""
        if (worthALine) Diag.log(TAG, "dewidebug sending $ahead${whole(changed).inOneLine()}")
        tell(items.values.filterNot { it.itemId in early }.ifEmpty { listOf(device) }.map(whole))
    }

    private companion object {
        const val TAG = "cast"

        /** The one that plays, the next one, and under a second name the same two on the Pi. */
        const val ITEMS_KEPT = 4
    }
}

/** What is told about it from now on waits until it [goes]. */
public fun SendingRecorder.comesLater(itemId: String): Unit = synchronized(this) { early.add(itemId) }

/** The device gets it now. Its time counts from here, not from when it was made ready. */
public fun SendingRecorder.goes(itemId: String): Unit = synchronized(this) {
    if (!early.remove(itemId)) return
    val ready = items.remove(itemId) ?: return
    items[itemId] = ready.copy(startedAtMs = clock())
    publish(items.getValue(itemId))
}

/** No way to send it was found. A failure that was told before this says more, so that one stays. */
public fun SendingRecorder.cannotBeSent(itemId: String, why: Why): Unit = synchronized(this) {
    if (itemId !in items) begin(itemId)
    if (items.getValue(itemId).failure == null) failed(StepKind.MADE_READY, why, itemId)
}

/** What failed because of [why] is over: the step is again what it was. A failure for another reason stays. */
internal fun SendingRecorder.takeBack(why: Why, itemId: String) = StepKind.OF_AN_ITEM.forEach { kind ->
    move(kind, itemId) { state ->
        val before = beforeFailing[itemId to kind]
        if (state is StepState.Failed && state.why == why && before != null) before else state
    }
}

private fun Sending.toldWith(onlySound: OnlySound?): Sending {
    if (onlySound == null || onlySound.itemId != itemId || picture is Part.Sent) return this
    val left = picture as? Part.LeftOut
    if (left != null && left.why.reason != Reason.ONLY_SOUND_WAS_ASKED_FOR) return this
    return copy(picture = Part.LeftOut(Why(onlySound.reason), left?.what))
}

private fun anItem(itemId: String, to: Receiver, from: ComesFrom, atMs: Long): Sending =
    Sending(itemId, to, steps = StepKind.OF_AN_ITEM.map(::Step), from = from, startedAtMs = atMs)

/** Once it plays, no step before it can still be going on, whether its end was seen or not. */
private fun Sending.nowThatItPlays(atMs: Long): Sending = copy(
    steps = steps.map { step ->
        when (val state = step.state) {
            StepState.Waiting -> step.copy(state = StepState.CannotSee(Unseen.THE_DEVICE_DOES_NOT_SAY))
            is StepState.Going -> step.copy(state = StepState.Done(atMs - state.startedAtMs))
            is StepState.Hangs -> step.copy(state = StepState.Done(atMs - state.startedAtMs))
            is StepState.Failed -> step.copy(state = StepState.Done())
            else -> step
        }
    },
    playedAfterMs = playedAfterMs ?: (atMs - startedAtMs),
)

/** What changes many times a second is on the card, but gets no line in the log of its own. */
private fun Sending.withoutCounts(): Sending = copy(
    fetched = null,
    steps = steps.map { step ->
        val going = step.state as? StepState.Going
        if (going == null) step else step.copy(state = going.copy(percent = null))
    },
)

private fun StepState.startedAt(): Long? = when (this) {
    is StepState.Going -> startedAtMs
    is StepState.Hangs -> startedAtMs
    else -> null
}

/** How long a step usually takes over one way of sending: the middle one of the last few that went well. */
public class UsualTimes {

    private val seen = HashMap<Pair<SendWay, StepKind>, ArrayDeque<Long>>()

    @Synchronized
    public fun took(way: SendWay, kind: StepKind, ms: Long) {
        val times = seen.getOrPut(way to kind) { ArrayDeque() }
        times.addLast(ms)
        if (times.size > KEPT) times.removeFirst()
    }

    @Synchronized
    public fun of(way: SendWay, kind: StepKind): Long? =
        seen[way to kind]?.takeIf { it.size >= ENOUGH }?.sorted()?.let { it[it.size / 2] }

    private companion object {
        const val KEPT = 9
        const val ENOUGH = 3
    }
}
