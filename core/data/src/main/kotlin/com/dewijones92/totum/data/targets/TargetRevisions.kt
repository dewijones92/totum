package com.dewijones92.totum.data.targets

/** [keptHeld] and [wrong] name the devices whose answer could not be used, so what the phone held stays. */
public class RestoredTargets(
    public val states: List<TargetState>,
    public val keptHeld: List<String>,
    public val wrong: List<String> = emptyList(),
)

/** What the Pi remembers of the lists it has answered with. */
public interface AnsweredQueues {
    public fun rows(id: String, revision: Long): List<TargetEntry>?

    /** Remembers this list, and gives the mark that a revision of this device belongs to. */
    public fun noting(state: TargetState): String?

    public companion object {
        public val NONE: AnsweredQueues = object : AnsweredQueues {
            override fun rows(id: String, revision: Long): List<TargetEntry>? = null
            override fun noting(state: TargetState): String? = null
        }
    }
}

public object TargetRevisions {

    private const val SEPARATOR = '@'

    public fun encodeHave(held: List<TargetState>): List<String> = named(held)
        .map { "${it.revision}$SEPARATOR${it.target.id}" }

    /** A phone that names a mark can read a [QueueChange]. */
    public fun encodeMarks(held: List<TargetState>): List<String> = named(held)
        .mapNotNull { state -> state.revisionMark?.let { "$it$SEPARATOR${state.target.id}" } }

    private fun named(held: List<TargetState>) = held.filter { it.revision > 0 && !it.entriesUnchanged }

    public fun decodeHave(values: List<String>): Map<String, Long> {
        val have = LinkedHashMap<String, Long>()
        decodeMarks(values).forEach { (id, text) ->
            text.toLongOrNull()?.takeIf { it > 0 }?.let { have[id] = it }
        }
        return have
    }

    public fun decodeMarks(values: List<String>): Map<String, String> = values
        .filter { it.indexOf(SEPARATOR) in 1 until it.lastIndex }
        .associate { it.substringAfter(SEPARATOR) to it.substringBefore(SEPARATOR) }

    public fun answer(
        states: List<TargetState>,
        have: Map<String, Long>,
        marks: Map<String, String> = emptyMap(),
        answered: AnsweredQueues = AnsweredQueues.NONE,
    ): List<TargetState> = states.map { state ->
        if (state.revision <= 0) return@map state
        val id = state.target.id
        val asked = have[id]
        val named = marks[id]
        val old = asked?.takeIf { named != null && it != state.revision }?.let { answered.rows(id, it) }
        val mark = answered.noting(state)
        val short = when {
            named != null && named != mark -> null
            asked == state.revision -> state.copy(entries = emptyList(), entriesUnchanged = true)
            asked == null || old == null -> null
            else -> QueueChange.between(asked, old, state.entries)?.let {
                state.copy(entries = emptyList(), change = it)
            }
        }
        (short ?: state).copy(revisionMark = mark)
    }

    public fun restore(read: List<TargetState>, held: List<TargetState>): RestoredTargets {
        val heldById = held.associateBy { it.target.id }
        val keptHeld = mutableListOf<String>()
        val wrong = mutableListOf<String>()
        val states = read.mapNotNull { fresh ->
            val have = heldById[fresh.target.id]?.takeUnless { it.entriesUnchanged }
            val change = fresh.change
            when {
                change != null ->
                    have?.takeIf { it.revision == change.since }?.let { change.appliedTo(it.entries) }
                        ?.let { fresh.copy(entries = it, change = null) }
                        ?: have.also { wrong += fresh.target.id }
                !fresh.entriesUnchanged -> fresh
                have != null && have.revision == fresh.revision ->
                    fresh.copy(entries = have.entries, entriesUnchanged = false)
                else -> heldById[fresh.target.id].also { keptHeld += fresh.target.id }
            }
        }
        return RestoredTargets(states, keptHeld, wrong)
    }
}
