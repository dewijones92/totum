package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.QueueChange
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.family.FamilyDoor
import com.dewijones92.totum.playback.cast.family.FamilyNumbers
import com.dewijones92.totum.playback.cast.family.FamilySeal
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.TvMemory
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

/** What the phone did here, for whoever looks at this device. */
public sealed interface FromAfar {
    public data class Controlled(
        val phone: String,
        val control: TargetControl,
        val outcome: FamilyOutcome,
    ) : FromAfar

    public data class Sent(
        val phone: String,
        val request: TargetQueueRequest,
        val outcome: FamilyOutcome,
        /** How many of them came into the queue here. */
        val items: Int,
    ) : FromAfar

    public data class LetGo(val phone: String) : FromAfar
}

/**
 * The controlled device's side of ADR 344. It asks the home server for orders and does those its controller sealed. It
 * tells that controller, and nobody else, what it plays. [device] is only touched where [run] was called.
 */
public class FamilyTablet(
    private val me: () -> FamilyId,
    private val relay: FamilyRelayApi,
    private val controllers: AdoptedMemory,
    private val device: ControlledDevice,
    /** How long the device has been on, asleep or not. No clock of the day, for those are put back. */
    private val elapsed: () -> Long,
    private val working: CoroutineDispatcher = Dispatchers.Default,
    onShown: (TvPairingShown?) -> Unit = {},
    private val onOrder: (FromAfar) -> Unit = {},
    private val labelOf: (Adopted) -> String = { it.name },
) {
    private val numbers = FamilyNumbers(elapsed)
    private val picture = FamilyPicture(me, elapsed)
    private val watched = MutableStateFlow(false)
    private val telling = Mutex()
    private var told: FamilyPicture.Shown? = null
    private var toldRows: Long? = null
    private var tooLong: Long? = null

    public val door: FamilyDoor = FamilyDoor(
        { me().id },
        { me().name },
        object : TvMemory {
            override fun phones(): List<PairedPhone> =
                controllers.all().map { PairedPhone(it.id, it.name, it.secret) }

            override fun keep(phone: PairedPhone) {
                controllers.all().filter { it.id != phone.id }.forEach { controllers.forget(it.id) }
                controllers.keep(Adopted(phone.id, phone.name, phone.secret))
                startAgain()
            }

            override fun renew(phone: PairedPhone) = Unit

            override fun forget(phoneId: String) = controllers.forget(phoneId)
        },
        elapsed,
        onShown,
    )

    public val controller: Adopted? get() = controllers.all().firstOrNull()

    /** False when there is nobody to listen to, and nothing is asked then. */
    public val listens: Boolean get() = controller != null || door.isOpen

    /** Until nobody controls this device any more, or it is cancelled. */
    public suspend fun run(changes: Flow<*>): Unit = coroutineScope {
        startAgain()
        val teller = launch {
            combine(changes, device.asked, watched) { _, _, looks -> looks }.conflate().collect { looks ->
                tell(onlyWhatMatters = !looks)
                if (looks) {
                    delay(BETWEEN_TELLS_MS)
                } else {
                    withTimeoutOrNull(BETWEEN_QUIET_TELLS_MS) { watched.first { it } }
                }
            }
        }
        var failures = 0
        while (listens) {
            door.tick()
            val began = elapsed()
            val knew = watched.value
            when (val heard = relay.listen(listening(knew))) {
                is HomeAnswer.Ok -> {
                    failures = 0
                    hear(heard.value)
                    val nothing = heard.value.asks.isEmpty() && heard.value.watched == knew
                    if (nothing && elapsed() - began < SOON_MS) delay(AFTER_NOTHING_MS)
                }
                is HomeAnswer.No -> {
                    startAgain()
                    val wait = (FIRST_WAIT_MS shl failures.coerceAtMost(MOST_DOUBLINGS)).coerceAtMost(LONGEST_WAIT_MS)
                    failures++
                    if (failures == 1 || failures % LOG_EVERY == 0) {
                        Diag.warn(TAG, "dewidebug no orders can come: ${heard.reason} [times=$failures wait=${wait}ms]")
                    }
                    delay(wait)
                }
            }
        }
        teller.cancel()
        Diag.log(TAG, "dewidebug this device listens to no phone any more")
    }

    private fun listening(knew: Boolean) = FamilyListen(
        me().id,
        numbers.current(),
        knew,
        waitMs = if (knew) FamilyWire.LISTEN_MS else FamilyWire.IDLE_LISTEN_MS,
    )

    /** Taken back on this device, which obeys it no more from here on. Only then is the phone told, if it can be. */
    public suspend fun end() {
        val gone = controller ?: return
        controllers.forget(gone.id)
        Diag.log(TAG, "dewidebug ${gone.id} controls this device no more: ended here")
        tell(onlyWhatMatters = false, over = gone)
    }

    private fun startAgain() {
        told = null
        toldRows = null
    }

    private suspend fun hear(heard: FamilyHeard) {
        if (!heard.holdsState) startAgain()
        watched.value = heard.watched
        heard.asks.forEach { passed ->
            // Seen through, for the order that ends it all also ends [run], and the phone waits for its answer.
            val sent = withContext(NonCancellable) {
                relay.answer(if (passed.ask.kind == FamilyWire.PAIR) paired(passed) else obey(passed))
            }
            if (sent is HomeAnswer.No) Diag.warn(TAG, "dewidebug the answer to an order was not taken: ${sent.reason}")
        }
        if (told == null || heard.asks.isNotEmpty()) tell(onlyWhatMatters = false)
    }

    private fun paired(passed: PassedAsk): FamilyAnswer {
        val reply = door.reply(passed.ask.from, passed.ask.parts.singleOrNull().orEmpty())
        return FamilyAnswer(me().id, passed.id, once = "", listOf(reply.status.toString(), reply.body))
    }

    private suspend fun obey(passed: PassedAsk): FamilyAnswer {
        val ask = passed.ask
        fun no(why: FamilyNo): FamilyAnswer {
            Diag.warn(TAG, "dewidebug an order from ${ask.from} is refused: $why")
            val once = if (why == FamilyNo.NOT_PAIRED) "" else numbers.current()
            return FamilyAnswer(me().id, passed.id, once, no = why.name)
        }
        val from = controller?.takeIf { it.id == ask.from } ?: return no(FamilyNo.NOT_PAIRED)
        val seal = FamilySeal(from.secret)
        val text = withContext(working) { seal.open(FamilySeal.Of.ORDER, ask.once, ask.parts) }
            ?: return no(FamilyNo.NOT_PAIRED)
        if (!numbers.use(ask.once)) return no(FamilyNo.TOO_LATE)
        val order = try {
            withContext(working) { TargetsJson.decodeFromString(FamilyOrder.serializer(), text) }
        } catch (_: SerializationException) {
            return no(FamilyNo.NOT_UNDERSTOOD)
        }
        val outcome = carryOut(from, order)
        val shown = shown(over = order is FamilyOrder.Over)
        val holds = when (order) {
            is FamilyOrder.Control -> order.holds
            is FamilyOrder.Queue -> order.holds
            FamilyOrder.Over -> shown.rows.revision
        }
        fun letter(done: FamilyDone) =
            seal.seal(FamilySeal.Of.ANSWER, ask.back, TargetsJson.encodeToString(FamilyDone.serializer(), done))
        val whole = withContext(working) { letter(doneWithRows(outcome, shown, holds)) }
        val fits = whole.inRequests().size == 1
        if (!fits) tell(onlyWhatMatters = false)
        val parts = if (fits) whole else letter(FamilyDone(outcome.name, shown.now))
        return FamilyAnswer(me().id, passed.id, numbers.current(), parts)
    }

    private suspend fun shown(over: Boolean): FamilyPicture.Shown {
        val now = device.now()
        return withContext(working) { picture.of(now, over) }
    }

    private fun doneWithRows(outcome: FamilyOutcome, shown: FamilyPicture.Shown, holds: Long): FamilyDone {
        val done = FamilyDone(outcome.name, shown.now)
        if (shown.rows.revision == holds) return done
        val change = picture.rowsAt(holds)?.let { QueueChange.between(holds, it.entries, shown.rows.entries) }
        return if (change == null) done.copy(rows = shown.rows) else done.copy(change = change)
    }

    private fun carryOut(from: Adopted, order: FamilyOrder): FamilyOutcome = when (order) {
        is FamilyOrder.Control -> device.carryOut(order.control).also {
            onOrder(FromAfar.Controlled(labelOf(from), order.control, it))
        }
        is FamilyOrder.Queue -> device.carryOut(order.request).let { (outcome, items) ->
            onOrder(FromAfar.Sent(labelOf(from), order.request, outcome, items))
            outcome
        }
        FamilyOrder.Over -> {
            controllers.forget(from.id)
            Diag.log(TAG, "dewidebug ${from.id} controls this device no more: ended there")
            onOrder(FromAfar.LetGo(labelOf(from)))
            FamilyOutcome.DONE
        }
    }

    /** [over] is whoever controlled this device until now. */
    private suspend fun tell(onlyWhatMatters: Boolean, over: Adopted? = null): Unit = telling.withLock {
        val to = over ?: controller ?: return
        val shown = shown(over != null)
        val worth = if (onlyWhatMatters) {
            FamilyPicture.differsForNobody(told, shown)
        } else {
            FamilyPicture.differs(told, shown)
        }
        if (!worth) return
        val revision = shown.rows.revision
        val rows = shown.rows.takeIf { revision != toldRows && revision != tooLong }
        val answer = send(to, shown.now.copy(tooLong = revision == tooLong), rows)
        if (rows != null && (answer as? HomeAnswer.No)?.httpCode == HTTP_TOO_LARGE) {
            Diag.warn(TAG, "dewidebug the list of ${rows.entries.size} is too long for the way to the home server")
            tooLong = revision
            if (send(to, shown.now.copy(tooLong = true), null) is HomeAnswer.Ok) told = shown
        } else if (answer is HomeAnswer.Ok) {
            told = shown
            toldRows = revision
        } else {
            told = null
        }
        if (controller?.secret != to.secret) startAgain()
    }

    private suspend fun send(to: Adopted, now: FamilyNow, rows: FamilyRows?): HomeAnswer<FamilyOk> {
        val sealedNow = withContext(working) { sealed(to, TargetsJson.encodeToString(FamilyNow.serializer(), now)) }
        val told = FamilyTold(me().id, sealedNow)
        if (rows == null) return pass(told)
        val sealedRows = withContext(working) {
            sealed(to, TargetsJson.encodeToString(FamilyRows.serializer(), rows)).copy(mark = "${rows.revision}")
        }
        val requests = sealedRows.parts.inRequests()
        if (requests.size == 1) return pass(told.copy(rows = sealedRows))
        requests.forEachIndexed { index, some ->
            val piece = Piece(sealedRows.once, index, requests.size)
            val answer = pass(told.copy(rows = sealedRows.copy(parts = some), piece = piece))
            if (answer is HomeAnswer.No) return answer
        }
        return HomeAnswer.Ok(FamilyOk())
    }

    private suspend fun pass(told: FamilyTold): HomeAnswer<FamilyOk> {
        val answer = relay.tell(told)
        val noRoom = answer is HomeAnswer.Ok && !answer.value.ok
        return if (noRoom) HomeAnswer.No("⏳ The home server has no room for it now") else answer
    }

    private fun sealed(to: Adopted, text: String): SealedState {
        val once = FamilyNumbers.unasked()
        return SealedState(once, FamilySeal(to.secret).seal(FamilySeal.Of.STATE, once, text))
    }

    private companion object {
        const val TAG = "family"
        const val BETWEEN_TELLS_MS = 1_000L
        const val BETWEEN_QUIET_TELLS_MS = 5_000L
        const val SOON_MS = 1_000L
        const val AFTER_NOTHING_MS = 2_000L
        const val FIRST_WAIT_MS = 2_000L
        const val LONGEST_WAIT_MS = 120_000L
        const val MOST_DOUBLINGS = 6
        const val LOG_EVERY = 20
        const val HTTP_TOO_LARGE = 413
    }
}
