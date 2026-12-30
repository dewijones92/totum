package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.cast.family.FamilySeal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** The phone's side of ADR 344: it sees what its devices play, and orders them, in words only they can read. */
public class FamilyPhone(
    private val me: () -> FamilyId,
    private val relay: FamilyRelayApi,
    private val adopted: AdoptedMemory,
    /** For how long ago something was. No clock of the day, for those are put back. */
    private val elapsed: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    private val working: CoroutineDispatcher = Dispatchers.Default,
    private val labelOf: (Adopted) -> String = { it.name },
) {
    private val post = FamilyPost(me, relay, elapsed, working)
    private val seen = ConcurrentHashMap<String, FamilySeen>()

    public fun devices(): List<Adopted> = adopted.all()

    public fun controls(id: String): Boolean = adopted.all().any { it.id == id }

    /** Looks at every device at once. What is not answered stays as it was last seen. */
    public suspend fun look(): List<TargetState> {
        val all = adopted.all()
        if (all.isEmpty()) return emptyList()
        val asked = FamilyLook(all.map { LookedAt(it.id, seenOf(it).rows?.revision?.toString()) })
        when (val sights = relay.look(asked)) {
            is HomeAnswer.Ok -> all.forEach { device ->
                sights.value.devices.firstOrNull { it.device == device.id }?.let { note(device, it) }
            }
            is HomeAnswer.No -> Diag.warn(TAG, "dewidebug what our devices play could not be read: ${sights.reason}")
        }
        return adopted.all().map(::stateOf)
    }

    public fun stateOf(device: Adopted): TargetState =
        seenOf(device).shownAs(Target(device.id, labelOf(device), TargetKind.OWN_DEVICE))

    /** How long ago it was heard. Null when the home server has not heard it since it started. */
    public fun heardAgoMs(id: String): Long? = seen[id]?.heardAgoMs()

    /** It obeys another phone now, or none, and did not say so in words this phone can read. */
    public fun isRefusedBy(id: String): Boolean = seen[id]?.refusesUs == true

    public suspend fun order(id: String, order: (holds: Long) -> FamilyOrder): HomeAnswer<TargetState> {
        val device = adopted.all().firstOrNull { it.id == id } ?: return FamilyNos.NOT_OURS
        val view = seenOf(device)
        return view.turn.withLock {
            if (view.once.isEmpty()) look()
            val wanted = order(view.rows?.revision ?: 0)
            finished(device, sent(device, view, wanted))
        }
    }

    private suspend fun sent(device: Adopted, view: FamilySeen, order: FamilyOrder): Said {
        val first = post.send(device, view, order)
        return if (first is Said.TooLate) post.send(device, view, order) else first
    }

    /** Taken back on this phone, at once. Only then is the device told, if it can be. */
    public suspend fun end(id: String) {
        val device = adopted.all().firstOrNull { it.id == id } ?: return
        val view = seenOf(device)
        forget(id)
        Diag.log(TAG, "dewidebug this phone controls $id no more: ended here")
        val said = view.turn.withLock { sent(device, view, FamilyOrder.Over) }
        Diag.log(TAG, "dewidebug $id was told that it is over: ${said is Said.Done}")
    }

    public fun forget(id: String) {
        adopted.forget(id)
        seen.remove(id)
    }

    private suspend fun finished(device: Adopted, said: Said): HomeAnswer<TargetState> = when (said) {
        is Said.No -> {
            if (said.no == FamilyNos.DOES_NOT_KNOW_US) seenOf(device).refusesUs = true
            said.no
        }
        Said.TooLate -> FamilyNos.TOO_LATE
        is Said.Done -> {
            val view = seenOf(device)
            view.refusesUs = false
            val rows = withContext(working) { said.done.rowsAfter(view.rows) }
            if (rows == null) {
                look()
            } else if (!view.isOld(said.done.now)) {
                view.rows = rows
                view.take(said.done.now, elapsed())
            }
            val outcome = FamilyOutcome.of(said.done.outcome)
            Diag.log(TAG, "dewidebug ${device.id} did what it was asked: ${said.done.outcome}")
            when (outcome) {
                FamilyOutcome.DONE, FamilyOutcome.WAITS_FOR_THE_GAME, null -> HomeAnswer.Ok(stateOf(device))
                FamilyOutcome.NOT_DURING_A_GAME -> FamilyNos.GAME_OPEN
                FamilyOutcome.STALE -> FamilyNos.CHANGED
                FamilyOutcome.NOTHING_PLAYABLE -> FamilyNos.NOTHING_PLAYABLE
                FamilyOutcome.NOT_FROM_AFAR -> FamilyNos.NOT_FROM_AFAR
            }
        }
    }

    private suspend fun note(device: Adopted, sight: FamilySight) {
        val view = seenOf(device)
        val at = elapsed()
        view.heardAtMs = sight.heardAgoMs?.let { at - it } ?: view.heardAtMs
        if (sight.once.isNotEmpty()) view.once = sight.once
        val seal = FamilySeal(device.secret)
        val told = sight.now ?: return
        val toldSinceWeLook = sight.toldAgoMs?.let { at - it >= view.sinceMs } == true
        val opens = withContext(working) { seal.open(FamilySeal.Of.STATE, told.once, told.parts) } != null
        if (opens || toldSinceWeLook) view.refusesUs = !opens
        val now = withContext(working) { seal.read(FamilySeal.Of.STATE, told, FamilyNow.serializer()) } ?: return
        if (view.isOld(now)) return
        val rows = sight.rows?.let {
            withContext(working) { seal.read(FamilySeal.Of.STATE, it, FamilyRows.serializer()) }
        }
        if (rows != null) view.rows = rows
        if (!now.tooLong && view.rows?.revision != now.state.revision) return
        view.take(now, at - (sight.toldAgoMs ?: 0))
        if (now.over) {
            forget(device.id)
            Diag.log(TAG, "dewidebug this phone controls ${device.id} no more: ended there")
        }
    }

    private fun seenOf(device: Adopted): FamilySeen = seen.compute(device.id) { _, old ->
        old?.takeIf { it.secret == device.secret } ?: FamilySeen(device.secret, elapsed)
    }!!

    private companion object {
        const val TAG = "family"
        const val NANOS_PER_MS = 1_000_000L
    }
}
