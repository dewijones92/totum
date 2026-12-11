package com.dewijones92.totum.data.moments

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.canonicalItemId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
public data class Moment(
    val id: String,
    val itemId: String,
    val title: String,
    val positionMs: Long,
    val label: String,
    val savedAtMs: Long,
)

public interface MomentStore {
    public fun load(): List<Moment>

    public fun save(moments: List<Moment>)
}

public class InMemoryMomentStore(private var moments: List<Moment> = emptyList()) : MomentStore {
    override fun load(): List<Moment> = moments

    override fun save(moments: List<Moment>) {
        this.moments = moments
    }
}

public class FileMomentStore(private val file: File) : MomentStore {
    override fun load(): List<Moment> = runCatching {
        if (!file.exists()) emptyList() else MomentJson.decodeFromString(LIST, file.readText())
    }.getOrElse {
        Diag.warn(TAG, "dewidebug the saved moments are unreadable, starting afresh: $it")
        emptyList()
    }

    override fun save(moments: List<Moment>) {
        runCatching { file.writeTextReplacing(MomentJson.encodeToString(LIST, moments)) }
            .onFailure { Diag.warn(TAG, "dewidebug the saved moments were not written: $it") }
    }
}

public sealed interface MomentSaved {
    public val moment: Moment

    public data class Added(override val moment: Moment) : MomentSaved

    public data class AlreadyHeld(override val moment: Moment) : MomentSaved
}

public class Moments(
    private val store: MomentStore = InMemoryMomentStore(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    private val state = MutableStateFlow(store.load())
    public val all: StateFlow<List<Moment>> = state.asStateFlow()

    public fun of(itemId: MediaItemId): List<Moment> {
        val wanted = canonicalItemId(itemId.value)
        return state.value.filter { it.itemId == wanted }.sortedBy { it.positionMs }
    }

    public fun save(item: MediaItem, positionMs: Long, label: String, from: String): MomentSaved {
        val itemId = canonicalItemId(item.id.value)
        val at = positionMs.coerceAtLeast(0)
        val near = state.value.firstOrNull { it.itemId == itemId && kotlin.math.abs(it.positionMs - at) < NEAR_MS }
        if (near != null) {
            Diag.log(
                TAG,
                "dewidebug moment not saved again ($from): \"${near.label}\" at ${near.positionMs}ms of $itemId " +
                    "already holds ${at}ms [nearMs=$NEAR_MS]",
            )
            return MomentSaved.AlreadyHeld(near)
        }
        val moment = Moment(newId(), itemId, item.title, at, label.ifBlank { "Moment" }, clock())
        state.update { it + moment }
        Diag.log(
            TAG,
            "dewidebug moment saved ($from): \"${moment.label}\" at ${at}ms of $itemId; " +
                "${of(item.id).size} on this item, ${state.value.size} in all",
        )
        store.save(state.value)
        return MomentSaved.Added(moment)
    }

    public fun rename(id: String, label: String, from: String) {
        val clean = label.trim()
        if (clean.isEmpty() || state.value.none { it.id == id }) {
            val why = if (clean.isEmpty()) "blank label" else "unknown"
            Diag.log(TAG, "dewidebug moment $id not renamed ($from): $why")
            return
        }
        state.update { list -> list.map { if (it.id == id) it.copy(label = clean) else it } }
        Diag.log(TAG, "dewidebug moment $id renamed to \"$clean\" ($from)")
        store.save(state.value)
    }

    public fun remove(id: String, from: String): Moment? {
        val gone = state.value.firstOrNull { it.id == id }
        if (gone == null) {
            Diag.log(TAG, "dewidebug moment $id is not held ($from)")
            return null
        }
        state.update { list -> list.filterNot { it.id == id } }
        Diag.log(TAG, "dewidebug moment \"${gone.label}\" of ${gone.itemId} removed ($from); ${state.value.size} kept")
        store.save(state.value)
        return gone
    }

    public fun restore(moment: Moment, from: String) {
        if (state.value.any { it.id == moment.id }) return
        state.update { it + moment }
        Diag.log(TAG, "dewidebug moment \"${moment.label}\" of ${moment.itemId} put back ($from)")
        store.save(state.value)
    }

    public fun encode(): String = MomentJson.encodeToString(LIST, state.value)

    public fun mergeMissing(saved: List<Moment>): Int {
        val known = state.value.mapTo(HashSet()) { it.id }
        val missing = saved.filter { it.id !in known }
        if (missing.isEmpty()) return 0
        state.update { it + missing }
        Diag.log(TAG, "dewidebug restored ${missing.size} moment(s) from a backup; ${state.value.size} kept")
        store.save(state.value)
        return missing.size
    }

    public companion object {
        public const val NEAR_MS: Long = 3_000

        public fun decode(json: String): List<Moment> = MomentJson.decodeFromString(LIST, json)
    }
}

private const val TAG = "moments"
private val MomentJson = Json { ignoreUnknownKeys = true }
private val LIST = ListSerializer(Moment.serializer())
