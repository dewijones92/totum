package com.dewijones92.totum.data.targets

public class RestoredTargets(public val states: List<TargetState>, public val keptHeld: List<String>)

public object TargetRevisions {

    private const val SEPARATOR = '@'

    public fun encodeHave(held: List<TargetState>): List<String> = held
        .filter { it.revision > 0 && !it.entriesUnchanged }
        .map { "${it.revision}$SEPARATOR${it.target.id}" }

    public fun decodeHave(values: List<String>): Map<String, Long> {
        val have = LinkedHashMap<String, Long>()
        values.forEach { value ->
            val at = value.indexOf(SEPARATOR)
            val revision = if (at > 0) value.substring(0, at).toLongOrNull() else null
            val id = if (at >= 0) value.substring(at + 1) else ""
            if (revision != null && revision > 0 && id.isNotEmpty()) have[id] = revision
        }
        return have
    }

    public fun answer(states: List<TargetState>, have: Map<String, Long>): List<TargetState> = states.map { state ->
        if (state.revision > 0 && have[state.target.id] == state.revision) {
            state.copy(entries = emptyList(), entriesUnchanged = true)
        } else {
            state
        }
    }

    public fun restore(read: List<TargetState>, held: List<TargetState>): RestoredTargets {
        val heldById = held.associateBy { it.target.id }
        val keptHeld = mutableListOf<String>()
        val states = read.mapNotNull { fresh ->
            if (!fresh.entriesUnchanged) return@mapNotNull fresh
            val have = heldById[fresh.target.id]
            if (have != null && !have.entriesUnchanged && have.revision == fresh.revision) {
                fresh.copy(entries = have.entries, entriesUnchanged = false)
            } else {
                keptHeld += fresh.target.id
                have
            }
        }
        return RestoredTargets(states, keptHeld)
    }
}
