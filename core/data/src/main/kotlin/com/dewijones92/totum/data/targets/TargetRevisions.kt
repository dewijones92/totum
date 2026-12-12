package com.dewijones92.totum.data.targets

public class RestoredTargets(public val states: List<TargetState>, public val keptHeld: List<String>)

public object TargetRevisions {

    public fun encodeHave(held: List<TargetState>): List<String> = emptyList()

    public fun decodeHave(values: List<String>): Map<String, Long> = emptyMap()

    public fun answer(states: List<TargetState>, have: Map<String, Long>): List<TargetState> = states

    public fun restore(read: List<TargetState>, held: List<TargetState>): RestoredTargets =
        RestoredTargets(read, emptyList())
}
