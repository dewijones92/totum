package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.SoundChoice
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

public interface MemoryStore {
    public fun load(): String?

    public fun save(text: String)
}

public class SendingMemory(
    private val store: MemoryStore? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Refusal(
        val receiver: String,
        val kind: String,
        val rung: Rung,
        val said: Int? = null,
        val atMs: Long = 0,
    )

    @Serializable
    private data class Kept(
        val refusals: List<Refusal> = emptyList(),
        val choices: Map<String, SoundChoice> = emptyMap(),
    )

    private var kept = read()
    private val onlyTried = mutableListOf<Refusal>()

    @Synchronized
    public fun refusedBy(receiver: String, saysItTakes: String?, kind: FileKind): Set<Rung> {
        val said = saysItTakes?.hashCode()
        val stands = kept.refusals.filter { now() - it.atMs < FORGOTTEN_AFTER_MS && !it.isAboutAnOlder(receiver, said) }
        if (stands.size < kept.refusals.size) {
            Diag.log("cast", "dewidebug $receiver: ${kept.refusals.size - stands.size} old refusal(s) are forgotten")
            keep(kept.copy(refusals = stands))
        }
        return stands.filter { it.receiver == receiver && it.kind == "$kind" }.map { it.rung }.toSet()
    }

    @Synchronized
    public fun refused(receiver: String, saysItTakes: String?, kind: FileKind, rung: Rung) {
        onlyTried += Refusal(receiver, "$kind", rung, saysItTakes?.hashCode(), now())
    }

    @Synchronized
    public fun worked(receiver: String, kind: FileKind, rung: Rung) {
        val confirmed = onlyTried.filter { it.receiver == receiver && it.kind == "$kind" && it.rung != rung }
        onlyTried.removeAll { it.receiver == receiver }
        if (confirmed.isEmpty()) return
        val others = kept.refusals.filterNot { it.receiver == receiver && it.kind == "$kind" }
        Diag.log(
            "cast",
            "dewidebug $receiver: $rung plays $kind after ${confirmed.joinToString { it.rung.name }} would not, " +
                "so that is remembered for ${FORGOTTEN_AFTER_MS / DAY_MS} days",
        )
        keep(kept.copy(refusals = (others + confirmed).takeLast(MOST_KEPT)))
    }

    @Synchronized
    public fun notPlayed(receiver: String) {
        onlyTried.removeAll { it.receiver == receiver }
    }

    @Synchronized
    public fun choiceFor(receiver: String): SoundChoice? = kept.choices[receiver]

    @Synchronized
    public fun choose(receiver: String, choice: SoundChoice) {
        Diag.log("cast", "dewidebug $receiver: the sound of a film goes as $choice from now on, as chosen")
        keep(
            Kept(
                refusals = kept.refusals.filterNot { it.receiver == receiver },
                choices = kept.choices + (receiver to choice),
            ),
        )
    }

    private fun Refusal.isAboutAnOlder(receiver: String, said: Int?): Boolean =
        this.receiver == receiver && said != null && this.said != said

    private fun keep(next: Kept) {
        kept = next
        store?.save(JSON.encodeToString(Kept.serializer(), next))
    }

    private fun read(): Kept = try {
        store?.load()?.let { JSON.decodeFromString(Kept.serializer(), it) } ?: Kept()
    } catch (e: SerializationException) {
        Diag.warn("cast", "dewidebug what devices refused before could not be read, so it is forgotten", e)
        Kept()
    }

    public companion object {
        private const val DAY_MS = 24 * 60 * 60_000L
        public const val FORGOTTEN_AFTER_MS: Long = 14 * DAY_MS
        private const val MOST_KEPT = 200
        private val JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
