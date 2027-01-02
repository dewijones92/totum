package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.FamilyAnswer
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyHeard
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyPassed
import com.dewijones92.totum.data.family.FamilyPassed.How
import com.dewijones92.totum.data.family.FamilySight
import com.dewijones92.totum.data.family.FamilySights
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.FamilyWire
import com.dewijones92.totum.data.family.PassedAsk
import com.dewijones92.totum.data.family.SealedState
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Passes sealed letters between a phone and the device it controls. It keeps the last state each device told, in memory
 * and nowhere else, and never keeps an order that nobody fetched (ADR 344).
 */
internal class FamilyRelay(
    private val clock: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val listenMs: Long = FamilyWire.IDLE_LISTEN_MS,
    private val askMs: Long = FamilyWire.ASK_MS,
    private val watchedForMs: Long = FamilyWire.WATCHED_FOR_MS,
    private val mostRows: Long = MOST_ROWS,
    private val mostLetters: Long = MOST_LETTERS,
) {
    private class Waiting(val passed: PassedAsk) {
        var fetched = false
        var answer: FamilyAnswer? = null
    }

    private class Seat {
        val asks = LinkedHashMap<String, Waiting>()
        var turn = 0
        var listening = false
        var once = ""
        var heardAt: Long? = null
        var leftAt: Long? = null
        var watchedAt: Long? = null
        var toldAt = 0L
        var now: SealedState? = null
        var rows: SealedState? = null
        var rowsWentAway = false

        val holdsState: Boolean get() = now != null && !rowsWentAway
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val seats = LinkedHashMap<String, Seat>()
    private val drafts = LetterDrafts(clock)
    private var held = 0

    fun ask(sent: FamilyAsk): FamilyPassed = lock.withLock {
        if (letters() + sent.parts.size() > mostLetters) return passed(sent, FamilyPassed(How.BUSY))
        val parts = drafts.whole(sent.from, sent.piece, sent.parts) ?: return FamilyPassed(How.MORE)
        val ask = sent.copy(parts = parts, piece = null)
        val seat = seats[ask.to]?.takeIf { it.isAwake() } ?: return passed(ask, FamilyPassed(How.ASLEEP))
        if (ask.kind == FamilyWire.ORDER) seat.watchedAt = clock()
        if (seat.asks.size >= MOST_ASKS || held >= MOST_THREADS) return passed(ask, FamilyPassed(How.BUSY))
        val id = UUID.randomUUID().toString()
        val waiting = Waiting(PassedAsk(id, ask))
        seat.asks[id] = waiting
        changed.signalAll()
        try {
            waitFor(askMs) { waiting.answer != null }
        } finally {
            seat.asks.remove(id)
        }
        val answer = waiting.answer
        val how = when {
            answer != null -> How.ANSWERED
            waiting.fetched -> How.UNANSWERED
            else -> How.NOT_FETCHED
        }
        passed(ask, FamilyPassed(how, answer))
    }

    /** One at a time for each device: a newer one takes the place of an older one, which goes home with nothing. */
    fun listen(listen: FamilyListen): FamilyHeard = lock.withLock {
        val seat = seatOf(listen.me)
        val turn = ++seat.turn
        seat.once = listen.once
        seat.heardAt = clock()
        seat.listening = true
        changed.signalAll()
        if (held < MOST_THREADS) {
            waitFor(minOf(listen.waitMs, listenMs), until = { seat.watchedUntil() }) {
                seat.turn != turn || seat.unfetched().isNotEmpty() || seat.isWatched() != listen.knowsWatched
            }
        }
        if (seat.turn != turn) return FamilyHeard(watched = seat.isWatched(), holdsState = seat.holdsState)
        seat.listening = false
        seat.leftAt = clock()
        val asks = seat.unfetched().onEach { it.fetched = true }.map { it.passed }
        FamilyHeard(asks, seat.isWatched(), seat.holdsState)
    }

    fun answer(answer: FamilyAnswer): Unit = lock.withLock {
        val seat = seats[answer.me] ?: return
        if (answer.once.isNotEmpty()) seat.once = answer.once
        seat.heardAt = clock()
        seat.asks[answer.ask]?.takeIf { it.fetched }?.answer = answer
        changed.signalAll()
    }

    /** False when there is no room for it now. */
    fun tell(told: FamilyTold): Boolean = lock.withLock {
        val size = told.now.parts.size() + (told.rows?.parts?.size() ?: 0)
        if (told.now.parts.size() > MOST_NOW || letters() + size > mostLetters) return false
        val seat = seatOf(told.me)
        seat.heardAt = clock()
        val rows = told.rows?.let {
            val parts = drafts.whole(told.me, told.piece, it.parts) ?: return true
            it.copy(parts = parts)
        }
        seat.toldAt = clock()
        seat.now = told.now
        if (rows != null) {
            seat.rows = rows
            seat.rowsWentAway = false
            makeRoom(seat)
        }
        true
    }

    /** The rows told longest ago go first. Whoever told them is asked for them again when it listens. */
    private fun makeRoom(besides: Seat) {
        while (seats.values.sumOf { it.rows?.parts?.size() ?: 0 } > mostRows) {
            val oldest = seats.values.filter { it.rows != null && it !== besides }.minByOrNull { it.toldAt } ?: return
            oldest.rows = null
            oldest.rowsWentAway = true
            Diag.log(TAG, "dewidebug the oldest rows of a device went away to make room [devices=${seats.size}]")
        }
    }

    private fun letters(): Long = drafts.size() + seats.values.sumOf { seat ->
        seat.asks.values.sumOf { it.passed.ask.parts.size() }
    }

    fun look(look: FamilyLook): FamilySights = lock.withLock {
        val sights = look.devices.take(MOST_SEATS).map { asked ->
            val seat = seats[asked.device] ?: return@map FamilySight(asked.device)
            seat.watchedAt = clock()
            FamilySight(
                asked.device,
                heardAgoMs = seat.heardAt?.let { clock() - it },
                toldAgoMs = seat.now?.let { clock() - seat.toldAt },
                listens = seat.listening,
                once = seat.once,
                now = seat.now,
                rows = seat.rows?.takeIf { it.mark != asked.holds },
            )
        }
        changed.signalAll()
        FamilySights(sights)
    }

    private fun seatOf(id: String): Seat {
        val seat = seats.remove(id) ?: Seat()
        while (seats.size >= MOST_SEATS) seats.remove(seats.keys.first())
        seats[id] = seat
        return seat
    }

    private fun Seat.isAwake() = listening ||
        listOfNotNull(heardAt, leftAt).maxOrNull()?.let { clock() - it < FamilyWire.HEARD_WITHIN_MS } == true

    private fun Seat.isWatched() = watchedAt?.let { clock() - it < watchedForMs } == true

    private fun Seat.watchedUntil() = watchedAt?.let { it + watchedForMs }?.takeIf { it > clock() }

    private fun Seat.unfetched() = asks.values.filterNot { it.fetched }

    private fun waitFor(most: Long, until: () -> Long? = { null }, done: () -> Boolean) {
        val end = clock() + most
        held++
        try {
            while (!done()) {
                val left = minOf(end, until() ?: end) - clock()
                if (end <= clock()) return
                changed.await(left.coerceAtLeast(1), TimeUnit.MILLISECONDS)
            }
        } finally {
            held--
        }
    }

    private fun passed(ask: FamilyAsk, passed: FamilyPassed): FamilyPassed {
        val characters = ask.parts.sumOf { it.length }
        Diag.log(TAG, "dewidebug ${ask.kind} from ${ask.from} to ${ask.to}: ${passed.how} [characters=$characters]")
        return passed
    }

    internal companion object {
        const val MOST_THREADS = 8
        private const val TAG = "family"
        private const val MOST_ASKS = 4
        private const val MOST_SEATS = 40

        /** In characters, each of which is a byte of memory. All of it is under 27 MB, besides answers on their way. */
        private const val MOST_NOW = 64L * 1024
        private const val MOST_ROWS = 16L * 1024 * 1024
        private const val MOST_LETTERS = 8L * 1024 * 1024
    }
}
