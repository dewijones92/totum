package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.UUID
import kotlin.coroutines.CoroutineContext

public interface PlaylistSyncApi {
    public suspend fun sync(ask: PlaylistAsk): HomeAnswer<PlaylistNews>
}

public sealed interface SharingSign {
    public data object Off : SharingSign

    public data object NoHomeServer : SharingSign

    public data object NotSignedIn : SharingSign

    /** No copy of the playlists could be kept, so this device does not join. */
    public data object NoCopy : SharingSign

    public data class Asking(val joining: Boolean) : SharingSign

    public data class Same(val atMs: Long) : SharingSign

    public data class NotNow(val waiting: Int, val heardAtMs: Long?, val piTooOld: Boolean) : SharingSign
}

/** What this device is, for the others and for the rule about which playlists stay here. */
public class SharingDevice(
    /** "phone" or "tablet". */
    public val word: () -> String,
    public val leftOut: Set<PlaylistId>,
    /** Writes the playlists to a file before the first join, the way back if it goes wrong. */
    public val keepCopy: suspend () -> Unit,
    /** The version of the app: what it cannot read is asked for again once another version runs. */
    public val app: String = "",
    public val read: (JsonObject) -> PlayableItem? = JsonObject::toSharedPlayable,
)

/**
 * The playlists all signed-in devices share (ADR 296). [store] is the one the app uses; [sync] tells the Pi what
 * changed here and takes what changed elsewhere, in one call for both.
 */
@Suppress("TooManyFunctions", "LongParameterList")
public class PlaylistSharing(
    private val own: OwnPlaylists,
    private val notes: PlaylistNotes,
    private val api: () -> PlaylistSyncApi?,
    private val on: StateFlow<Boolean>,
    private val device: SharingDevice,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pauseMs: Long = PAUSE_MS,
    private val work: CoroutineContext = Dispatchers.Default,
) {
    private enum class Trouble { NO_HOME_SERVER, NOT_SIGNED_IN, PI_TOO_OLD, NO_ANSWER, NO_COPY }

    private class Outgoing(val ask: PlaylistAsk, val sent: List<WaitingChange>)

    private val scribe = PlaylistScribe(own, notes, device.word, device.leftOut)
    private val taker = PlaylistTaker(own, notes, device.read)
    private val lock = Mutex()
    private val trouble = MutableStateFlow<Trouble?>(null)

    @Volatile
    private var lastHeardOf: String? = null

    public val store: LocalPlaylistStore = SharingPlaylistStore(own, notes, scribe, clock, lock)

    public val onlyOn: Flow<Map<MediaItemId, String>> = notes.observeOnlyOn()

    public val recentlyDeleted: Flow<List<DeletedPlaylist>> =
        notes.observeState().map { it.deleted }.distinctUntilChanged()

    /** How many playlists became one with another device's in the first join, until it was said once. */
    public val joinedToTell: Flow<Int> = notes.observeState().map { it.tellJoined }.distinctUntilChanged()

    public val waiting: Flow<Int> = notes.observeWaiting()

    /** Items of other devices that only a newer version of the app can show. */
    public val unreadable: Flow<Int> = notes.observeState().map { it.unreadable }.distinctUntilChanged()

    public val sign: Flow<SharingSign> =
        combine(on, trouble, notes.observeState(), notes.observeWaiting()) { isOn, why, state, waits ->
            when {
                !isOn -> SharingSign.Off
                why == Trouble.NO_HOME_SERVER -> SharingSign.NoHomeServer
                why == Trouble.NOT_SIGNED_IN -> SharingSign.NotSignedIn
                why == Trouble.NO_COPY -> SharingSign.NoCopy
                why != null -> SharingSign.NotNow(waits, state.heardAtMs, piTooOld = why == Trouble.PI_TOO_OLD)
                state.heardAtMs == null || state.joining || waits > 0 -> SharingSign.Asking(state.joining)
                else -> SharingSign.Same(state.heardAtMs)
            }
        }.distinctUntilChanged()

    public suspend fun toldJoined(): Unit = notes.together { notes.save(notes.state().copy(tellJoined = 0)) }

    public suspend fun bringBack(shared: String): Unit = notes.together {
        scribe.broughtBack(shared)
        val state = notes.state()
        notes.save(state.copy(deleted = state.deleted.filterNot { it.id == shared }))
        Diag.log(TAG, "dewidebug bring back asked for $shared")
    }

    /** The number the Pi gave with something else it was asked. One number is worth one call, whatever came of it. */
    public suspend fun heardOfNumber(number: String?) {
        if (number == null || !on.value || number == lastHeardOf) return
        lastHeardOf = number
        val held = notes.state().number
        if (held != number) sync("the Pi has another number, $number, and $held is held")
    }

    /** The switch was turned off: every playlist stays as it is, and what sharing knew is forgotten. */
    public suspend fun stop(): Unit = lock.withLock {
        val waits = notes.countWaiting()
        notes.together { notes.clear() }
        trouble.value = null
        Diag.log(TAG, "dewidebug sharing is off: the playlists stay, $waits waiting change(s) are forgotten")
    }

    public suspend fun sync(why: String): Unit = withContext(work) {
        lock.withLock {
            if (!on.value) return@withLock Diag.log(TAG, "dewidebug not asked ($why): sharing is off")
            val pi = api() ?: return@withLock stuck(Trouble.NO_HOME_SERVER, why, "no home server is set up")
            if (notes.state().joined || join(pi, why)) exchange(pi, why)
        }
    }

    private fun stuck(what: Trouble, why: String, said: String) {
        trouble.value = what
        Diag.log(TAG, "dewidebug not the same everywhere yet ($why): $what, $said")
    }

    private fun stuck(answer: HomeAnswer.No, why: String) = stuck(
        when {
            answer.piTooOld -> Trouble.PI_TOO_OLD
            answer.reason == HomePiCall.NOT_SIGNED_IN || answer.httpCode in REFUSED -> Trouble.NOT_SIGNED_IN
            else -> Trouble.NO_ANSWER
        },
        why,
        answer.reason,
    )

    @Suppress("TooGenericExceptionCaught")
    private suspend fun join(pi: PlaylistSyncApi, why: String): Boolean {
        val known = pi.sync(PlaylistAsk(peek = true))
        if (known is HomeAnswer.No) {
            stuck(known, why)
            return false
        }
        try {
            device.keepCopy()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            stuck(Trouble.NO_COPY, why, "no copy could be kept, so no join (${failure.javaClass.simpleName})")
            return false
        }
        val items = notes.together {
            val said = scribe.everything(notes.state().fromBackup)
            notes.save(SharingState(joined = true, joining = true))
            said
        }
        Diag.log(TAG, "dewidebug first join ($why): ${notes.links().size} playlist(s), $items item(s) to say")
        return true
    }

    private suspend fun exchange(pi: PlaylistSyncApi, why: String) {
        var rounds = 0
        var more = true
        var notKnown = 0
        while (more && rounds < MAX_ROUNDS) {
            if (rounds++ > 0) delay(pauseMs)
            val out = notes.together { outgoing() }
            when (val answer = pi.sync(out.ask)) {
                is HomeAnswer.No -> return stuck(answer, why)
                is HomeAnswer.Ok -> {
                    more = take(answer.value, out, why)
                    notKnown = answer.value.notKnown.size
                }
            }
        }
        trouble.value = if (notKnown > 0) Trouble.PI_TOO_OLD else null
        finishJoining()
    }

    private suspend fun outgoing(): Outgoing {
        val state = notes.state()
        val rows = state.batch?.let { notes.waiting(Int.MAX_VALUE, it.lastSeq) }
            ?: notes.waiting(SharedPlaylistBook.CHANGES_A_BATCH)
        val fromTheStart = state.fromTheStart || (state.unreadable > 0 && state.readBy != device.app)
        val ask = PlaylistAsk(state.number, fromTheStart = fromTheStart)
        if (rows.isEmpty()) return Outgoing(ask, emptyList())
        val batch = state.batch ?: SentBatch(UUID.randomUUID().toString(), rows.last().seq)
        if (state.batch == null) notes.save(state.copy(batch = batch))
        val bodies = bodiesOf(rows)
        val changes = rows.map { row -> row.change.copy(item = bodies[row.change.list to row.itemId]) }
        return Outgoing(ask.copy(batch = batch.id, changes = changes), rows)
    }

    private suspend fun bodiesOf(rows: List<WaitingChange>): Map<Pair<String, String?>, JsonObject> {
        val links = notes.links().associateBy { it.shared }
        return rows.filter { it.change.does == Does.ADD }.groupBy { it.change.list }.flatMap { (shared, adds) ->
            val list = links[shared]?.list ?: return@flatMap emptyList()
            own.itemsOf(PlaylistId(list), adds.mapNotNull { it.itemId }.distinct().map(::MediaItemId))
                .mapNotNull { row -> row.sharedForm()?.let { (shared to row.item.id.value) to it.item } }
        }.toMap()
    }

    private suspend fun take(news: PlaylistNews, out: Outgoing, why: String): Boolean = notes.together {
        val took = taker.take(news, out.sent)
        val state = notes.state()
        val again = if (news.joinAgain) scribe.everything(emptySet()) else null
        val unreadable = notes.countUnreadable()
        notes.save(
            state.copy(
                number = news.number,
                fromTheStart = took.missing > 0,
                unreadable = unreadable,
                readBy = device.app,
                batch = null,
                heardAtMs = clock(),
                deleted = news.deleted ?: state.deleted,
                cameFromElsewhere = state.cameFromElsewhere + took.newLists,
                together = if (state.joining) state.together + took.together else emptySet(),
            ),
        )
        val waits = notes.countWaiting()
        Diag.log(
            TAG,
            "dewidebug synced ($why): said ${out.sent.size}, heard ${news.lists.size} list(s) with " +
                "${news.lists.sumOf { it.items.size }} item(s); here ${took.added} came, ${took.removed} went" +
                "; ${news.refused.size} refused, ${news.notKnown.size} not known to this Pi, " +
                "${took.missing} left out by the Pi but not here, $unreadable unreadable by app ${device.app}; " +
                "$waits wait; number ${out.ask.heard} -> ${news.number}, more=${news.more}" +
                (if (out.ask.fromTheStart) "; asked again from the start" else "") +
                (again?.let { "; the Pi went back, so all $it item(s) here are said again" } ?: "") +
                (if (news.onlyThese != null) "; told what is left" else ""),
        )
        took.missing == 0 && (news.more || waits > news.notKnown.size)
    }

    private suspend fun finishJoining() = notes.together {
        val state = notes.state()
        if (state.joining) {
            notes.save(state.copy(joining = false, together = emptySet(), tellJoined = state.together.size))
            Diag.log(TAG, "dewidebug first join done: ${state.together.size} playlist(s) joined with others'")
        }
    }

    private companion object {
        const val TAG = "playlists"
        const val PAUSE_MS = 250L
        const val MAX_ROUNDS = 500
        val REFUSED = setOf(401, 403)
    }
}
