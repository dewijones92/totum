package com.dewijones92.totum.targets

import android.content.Context
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.targets.DevicePlaceRule
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.PhonePlace
import com.dewijones92.totum.data.targets.PlaceQuestion
import com.dewijones92.totum.data.targets.PlaceVerdict
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.reminders.kit.JsonPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

class PlacesFromDevices(
    private val store: PlaybackProgressStore,
    private val inThePlayer: () -> String?,
    load: () -> PlaceBook = { PlaceBook() },
    private val keep: (PlaceBook) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    @Volatile
    private var book = load()
    private val shown = MutableStateFlow(book.others)
    val others: StateFlow<Map<String, OtherPlace>> = shown.asStateFlow()

    init {
        tellTheReport()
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
        val loaded = inThePlayer()
        was.others.filter { (id, other) -> other.waits && id !in news && id != loaded }
            .forEach { (id, other) -> decide(id, other) }
        answer.places.sortedBy { it.seq }.forEach { decide(it.itemId, it.asOther(answer, was.readingOld, clock())) }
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

    private suspend fun decide(id: String, place: OtherPlace) {
        val itemId = MediaItemId(id)
        val phone = PhonePlace(store.playState(itemId), store.lastSavedAtEpochMs(itemId))
        val now = clock()
        val question = PlaceQuestion(
            device = place.state(),
            deviceAtMs = place.atMs,
            phone = phone,
            sentWith = book.sentWith[id]?.state(),
            resetAtMs = book.resets[id],
            nowMs = now,
            inThePlayer = inThePlayer() == id,
            fromBefore = place.fromBefore,
            beforeItWasSentAgain = place.beforeItWasSentAgain,
        )
        val verdict = DevicePlaceRule.decide(question)
        val taken = verdict is PlaceVerdict.Take && store.restore(itemId, question.device, now)
        Vitals.add("devicePlaces.${if (taken) "taken" else verdict.word()}", 1)
        Diag.log(
            TAG,
            "$LOG: $id ${if (taken) "taken" else verdict.word()}: ${verdict.because} [${place.device}=" +
                "${question.device} age=${place.atMs?.let { now - it }}ms phone=${phone.state} " +
                "age=${phone.savedAtMs?.let { now - it }}ms sentWith=${question.sentWith} " +
                "resetAge=${question.resetAtMs?.let { now - it }}ms]",
        )
        when {
            taken -> change { it.took(id, place, phone) }
            verdict is PlaceVerdict.Same -> change { it.withOther(id, it.others[id]?.takeIf { o -> o.device == null }) }
            else -> change { it.withOther(id, place.copy(waits = verdict is PlaceVerdict.Wait)) }
        }
    }

    private fun PlaceVerdict.word(): String = when (this) {
        is PlaceVerdict.Take -> "refused by the store"
        is PlaceVerdict.Keep -> "kept"
        is PlaceVerdict.Wait -> "waits"
        is PlaceVerdict.Same -> "same"
    }

    suspend fun asTheyStand(ids: List<String>): Map<String, NotedPlace> {
        val held = store.savedPlaces()
        return ids.associateWith { NotedPlace.of(held[MediaItemId(it)]?.state ?: PlayState.Unplayed) }
    }

    suspend fun sent(asTheyStood: Map<String, NotedPlace>) = mutex.withLock {
        change { it.sent(asTheyStood) }
    }

    suspend fun reset(id: String) = mutex.withLock {
        change { it.reset(id, clock()) }
    }

    suspend fun leftFor(id: String, positionMs: Long, durationMs: Long?) = mutex.withLock {
        val left = OtherPlace(positionMs.coerceAtLeast(0), durationMs, atMs = clock())
        Diag.log(TAG, "$LOG: $id goes to its other place ${book.others[id]?.positionMs}ms and leaves ${positionMs}ms")
        change { it.withOther(id, left) }
    }

    fun tellStart(id: String, positionMs: Long) {
        val noted = book.sentWith[id] ?: return
        val from = noted.from ?: return
        if (DevicePlaceRule.samePlace(noted.state(), PlayState.InProgress(positionMs, noted.durationMs))) {
            Diag.log(TAG, "$LOG: $id is asked where it resumes: ${positionMs}ms, from $from")
        }
    }

    private fun change(how: (PlaceBook) -> PlaceBook) {
        val next = how(book)
        if (next == book) return
        book = next
        keep(next)
        shown.value = next.others
        tellTheReport()
    }

    private fun tellTheReport() {
        Vitals.set(CAME, book.cameAtMs?.let { "last at $it" } ?: "none yet")
        val sizes = "sent=${book.sentWith.size} other=${book.others.size} reset=${book.resets.size}"
        Vitals.set("devicePlaces.held", sizes)
    }

    companion object {
        private const val TAG = "targets"
        private const val LOG = "dewidebug device-place"
        private const val CAME = "devicePlaces.came"
        private const val FAILED = "devicePlaces.failed"
        private const val KEY = "book"
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(book: PlaceBook): String = json.encodeToString(PlaceBook.serializer(), book)

        fun decode(text: String): PlaceBook = json.decodeFromString(PlaceBook.serializer(), text)

        fun saved(
            context: Context,
            home: String,
            store: PlaybackProgressStore,
            inThePlayer: () -> String?,
        ): PlacesFromDevices {
            val prefs = JsonPrefs(context.applicationContext, "totum_device_places", TAG)
            return PlacesFromDevices(
                store,
                inThePlayer,
                load = { prefs.read("$KEY:$home", PlaceBook(), ::decode) },
                keep = { prefs.write("$KEY:$home", encode(it)) },
            )
        }
    }
}
