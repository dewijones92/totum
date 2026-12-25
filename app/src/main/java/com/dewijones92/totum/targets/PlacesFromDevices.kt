package com.dewijones92.totum.targets

import android.content.Context
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlaceRule
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.PhonePlace
import com.dewijones92.totum.data.targets.PlaceQuestion
import com.dewijones92.totum.data.targets.PlaceVerdict
import com.dewijones92.totum.data.targets.SentNote
import com.dewijones92.totum.data.targets.WentOn
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.reminders.kit.JsonPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

class PlacesFromDevices(
    internal val store: PlaybackProgressStore,
    private val inThePlayer: () -> String?,
    private val playing: () -> String? = inThePlayer,
    load: () -> PlaceBook = { PlaceBook() },
    private val keep: (PlaceBook) -> Unit = {},
    internal val clock: () -> Long = System::currentTimeMillis,
    private val linedUp: () -> String? = { null },
    internal val movedWhilePaused: (String, Long) -> Boolean = { _, _ -> false },
) {
    private val mutex = Mutex()

    @Volatile
    internal var book = load()
        private set
    private val shown = MutableStateFlow(book.others)
    val others: StateFlow<Map<String, OtherPlace>> = shown.asStateFlow()
    private val fromDevices = MutableStateFlow(book.reached())
    val reached: StateFlow<Map<String, NotedPlace>> = fromDevices.asStateFlow()
    val starts = StartsFromDevices { id, atMs -> reachedOn(id, atMs) }

    init {
        book.tellTheReport()
    }

    fun ask(phoneId: String) = DevicePlacesAsk(phoneId, book.seq)

    suspend fun arrived(answer: DevicePlacesAnswer?) {
        try {
            mutex.withLock { if (answer == null) Vitals.set(CAME, "this Pi sends none") else take(answer) }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Vitals.add(FAILED, 1)
            Diag.warn(TAG, "$LOG: the places from the Pi were not all taken in; the next read asks again", e)
        }
    }

    private suspend fun take(answer: DevicePlacesAnswer) {
        val was = book
        if (was.epoch != null && was.epoch != answer.epoch) {
            Diag.warn(TAG, "$LOG: the Pi's file of places is a new one, so it is read from its start")
            return change { it.copy(epoch = answer.epoch, seq = 0) }
        }
        if (answer.latest < was.seq) {
            Diag.warn(TAG, "$LOG: the Pi's file went back, #${was.seq} to #${answer.latest}; its places move nothing")
            return change { it.copy(seq = 0, readingOld = true) }
        }
        val news = answer.places.mapTo(HashSet()) { it.itemId }
        was.others.filter { (id, other) -> other.waits && id !in news && !isInThePlayer(id) }
            .forEach { (id, other) -> decide(id, other) }
        answer.places.sortedBy { it.seq }.forEach { decide(it.itemId, it.asOther(answer, was, clock())) }
        if (was.epoch == answer.epoch && was.seq == answer.latest && !was.readingOld) return
        change {
            it.copy(
                epoch = answer.epoch,
                seq = answer.latest,
                readingOld = false,
                cameAtMs = if (answer.places.isEmpty()) it.cameAtMs else clock(),
            )
        }
    }

    private fun isInThePlayer(id: String): Boolean = id == inThePlayer() || id == linedUp()

    suspend fun aboutToStart(id: String) {
        if (book.others[id]?.waits != true || playing() == id) return
        mutex.withoutLongWait(id) {
            book.others[id]?.takeIf { it.waits && playing() != id }?.let { decide(id, it, letGo = true) }
        }
    }

    suspend fun whereADeviceStarts(id: String): Long? {
        if (book.waitingAhead(id, ofMs = -1) == null || playing() == id) return null
        return mutex.withoutLongWait(id) {
            book.waitingAhead(id, ofMs = -1)?.let { place ->
                val verdict = judge(id, place, store.phonePlaceOf(id))
                val taken = verdict is PlaceVerdict.Take
                Diag.log(
                    TAG,
                    "$LOG: $id is sent to a device while ${place.positionMs}ms on ${place.device} waits: it starts " +
                        "${if (taken) "there" else "at the phone's place"}, ${verdict.because}; the phone's stays",
                )
                place.positionMs.takeIf { taken }
            }
        }
    }

    suspend fun furtherThan(id: String, playingAtMs: Long, pausedMs: Long?): Long? {
        if (book.waitingAhead(id, playingAtMs) == null) return null
        return mutex.withoutLongWait(id) {
            book.waitingAhead(id, playingAtMs)?.let { place ->
                val pausedAtMs = pausedMs?.let { clock() - it } ?: store.lastSavedAtEpochMs(MediaItemId(id))
                val phone = PhonePlace(PlayState.InProgress(playingAtMs, place.durationMs), pausedAtMs)
                if (!decide(id, place, phone, letGo = true)) return@let null
                Vitals.add("devicePlaces.carriedOn", 1)
                Diag.log(
                    TAG,
                    "$LOG: $id carries on at ${place.positionMs}ms, reached on ${place.device}, not at the phone's " +
                        "${playingAtMs}ms [age=${place.atMs?.let { clock() - it }}ms " +
                        "phoneAge=${pausedAtMs?.let { clock() - it }}ms]; the account is not asked",
                )
                place.positionMs
            }
        }
    }

    private suspend fun decide(
        id: String,
        place: OtherPlace,
        paused: PhonePlace? = null,
        letGo: Boolean = false,
    ): Boolean {
        val phone = paused ?: store.phonePlaceOf(id)
        val now = clock()
        val question = book.question(id, place, phone, now, inThePlayer = !letGo && isInThePlayer(id))
        val verdict = DevicePlaceRule.decide(question)
        val taken = verdict is PlaceVerdict.Take && store.playedTo(id, place, phone)
        Vitals.add("devicePlaces.${if (taken) "taken" else verdict.word()}", 1)
        Diag.log(
            TAG,
            "$LOG: $id ${if (taken) "taken" else verdict.word()}: ${verdict.because} [${place.device}=" +
                "${question.device} age=${place.atMs?.let { now - it }}ms phone=${phone.state} " +
                "age=${phone.savedAtMs?.let { now - it }}ms sentWith=${question.sent?.state} " +
                "begun=${place.begun} movedBefore=${question.sent?.movedBefore} waiting=${question.waiting} " +
                "resetAge=${question.resetAtMs?.let { now - it }}ms wentOnFrom=${place.wentOnFromMs}ms " +
                "wentOnAge=${place.wentOnAtMs?.let { now - it }}ms]",
        )
        when {
            taken -> change { it.took(id, place, phone) }
            verdict is PlaceVerdict.Same -> change { it.same(id, place) }
            verdict is PlaceVerdict.StartedOver -> change { it.startedOver(id, place) }
            else -> change { it.withOther(id, place.copy(waits = verdict is PlaceVerdict.Wait)) }
        }
        return taken
    }

    suspend fun asTheyStand(ids: List<String>, begun: (String) -> Begun): Map<String, NotedPlace> {
        val held = store.savedPlaces()
        return ids.associateWith {
            NotedPlace.of(held[MediaItemId(it)]?.state ?: PlayState.Unplayed).copy(begun = begun(it))
        }
    }

    suspend fun sent(asTheyStood: Map<String, NotedPlace>, answered: Boolean = true) = mutex.withLock {
        change { it.sent(asTheyStood, answered) }
    }

    suspend fun paused(id: String, place: NotedPlace) = mutex.withLock {
        change { it.paused(id, place) }
    }

    suspend fun reset(id: String) = mutex.withLock {
        change { it.reset(id, clock()) }
    }

    suspend fun leftFor(id: String, positionMs: Long, durationMs: Long?) = mutex.withLock {
        val from = deviceOf(id, positionMs)
        val left = OtherPlace(positionMs.coerceAtLeast(0), durationMs, device = from, atMs = clock())
        Diag.log(TAG, "$LOG: $id goes to its other place ${book.others[id]?.positionMs}ms and leaves ${positionMs}ms")
        change { it.withOther(id, left) }
    }

    private fun change(how: (PlaceBook) -> PlaceBook) {
        val next = how(book)
        if (next == book) return
        book = next
        keep(next)
        shown.value = next.others
        fromDevices.value = next.reached()
        next.tellTheReport()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(book: PlaceBook): String = json.encodeToString(PlaceBook.serializer(), book)

        fun decode(text: String): PlaceBook = json.decodeFromString(PlaceBook.serializer(), text)

        internal fun keyOf(home: String): String = "book:${home.hashCode().toUInt().toString(HEX)}"

        fun saved(
            context: Context,
            home: String,
            store: PlaybackProgressStore,
            inThePlayer: () -> String?,
            playing: () -> String?,
            linedUp: () -> String? = { null },
            movedWhilePaused: (String, Long) -> Boolean = { _, _ -> false },
        ): PlacesFromDevices {
            val prefs = JsonPrefs(context.applicationContext, "totum_device_places", TAG)
            return PlacesFromDevices(
                store,
                inThePlayer,
                playing,
                load = { prefs.read(keyOf(home), PlaceBook(), ::decode) },
                keep = { prefs.write(keyOf(home), encode(it)) },
                linedUp = linedUp,
                movedWhilePaused = movedWhilePaused,
            )
        }
    }
}

private const val TAG = "targets"
private const val LOG = "dewidebug device-place"
private const val CAME = "devicePlaces.came"
private const val FAILED = "devicePlaces.failed"
private const val HEX = 16
private const val LOCK_TRIES = 15
private const val LOCK_STEP_MS = 20L

internal fun PlacesFromDevices.judge(id: String, place: OtherPlace, phone: PhonePlace): PlaceVerdict =
    DevicePlaceRule.decide(book.question(id, place, phone, clock()))

private fun PlaceBook.tellTheReport() {
    Vitals.set(CAME, cameAtMs?.let { "last at $it" } ?: "none yet")
    Vitals.set("devicePlaces.held", "sent=${sentWith.size} other=${others.size} reset=${resets.size}")
}

private suspend fun PlaybackProgressStore.phonePlaceOf(id: String) =
    MediaItemId(id).let { PhonePlace(playState(it), lastSavedAtEpochMs(it)) }

private suspend fun PlaybackProgressStore.playedTo(id: String, place: OtherPlace, phone: PhonePlace): Boolean {
    val item = MediaItemId(id)
    val lengthMs = place.durationMs ?: (phone.state as? PlayState.InProgress)?.durationMs
    val reached = place.copy(durationMs = lengthMs).state()
    if (reached is PlayState.InProgress) {
        save(item, reached.positionMs, lengthMs)
    } else {
        setPlayed(item, played = true)
    }
    return DevicePlaceRule.samePlace(playState(item), reached)
}

private fun PlaceBook.question(
    id: String,
    place: OtherPlace,
    phone: PhonePlace,
    nowMs: Long,
    inThePlayer: Boolean = false,
) = PlaceQuestion(
    device = place.state(),
    deviceAtMs = place.atMs,
    phone = phone,
    sent = sentWith[id]?.let { SentNote(it.state(), it.movedBefore) },
    resetAtMs = resets[id],
    nowMs = nowMs,
    begun = place.begun,
    waiting = waitingSinceBeforeTheSend(id)?.takeIf { it != place }?.state(),
    inThePlayer = inThePlayer,
    fromBefore = place.fromBefore,
    beforeItWasSentAgain = place.beforeItWasSentAgain,
    wentOn = place.wentOnFromMs?.let { WentOn(it, place.wentOnAtMs) },
)

private fun PlaceVerdict.word(): String = when (this) {
    is PlaceVerdict.Take -> "refused by the store"
    is PlaceVerdict.Keep -> "kept"
    is PlaceVerdict.Wait -> "waits"
    is PlaceVerdict.Same -> "same"
    is PlaceVerdict.StartedOver -> "kept"
}

private suspend fun <T> Mutex.withoutLongWait(id: String, settle: suspend () -> T?): T? {
    repeat(LOCK_TRIES) {
        if (tryLock()) return settledOrNull(id, settle)
        delay(LOCK_STEP_MS)
    }
    Vitals.add("devicePlaces.busy", 1)
    Diag.warn(TAG, "$LOG: $id starts where the phone has it: places were still being taken in when play was pressed")
    return null
}

private suspend fun <T> Mutex.settledOrNull(id: String, settle: suspend () -> T?): T? = try {
    settle()
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
    Vitals.add(FAILED, 1)
    Diag.warn(TAG, "$LOG: $id starts where the phone has it: its waiting place could not be judged", e)
    null
} finally {
    unlock()
}
