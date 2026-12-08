package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.Diag

public data class TargetPlaysNoted(val began: List<TargetPlayBegan>, val seeding: Boolean)

public class TargetPlayTracker(private val who: String) {
    private val playing = HashMap<String, String>()
    private var seeded = false

    public fun noteWholeRead(listed: List<TargetState>, why: String): TargetPlaysNoted =
        note(listed, why, wholeRead = true)

    public fun noteOne(state: TargetState): TargetPlaysNoted =
        note(listOf(state), "state of ${state.target.label}", wholeRead = false)

    @Synchronized
    private fun note(listed: List<TargetState>, why: String, wholeRead: Boolean): TargetPlaysNoted {
        val seen = TargetPlayLog.seen(playing.toMap(), listed)
        if (wholeRead) playing.clear() else playing.keys.removeAll(listed.map { it.target.id }.toSet())
        playing.putAll(seen.playing)
        val seeding = wholeRead && !seeded
        if (wholeRead) seeded = true
        if (seeding && seen.began.isNotEmpty()) {
            Diag.log(
                "targets",
                "dewidebug $who: first read of the devices ($why): ${seen.began.size} already playing, " +
                    "not logged as new plays: ${seen.began.joinToString { it.target.label }}",
            )
        }
        return TargetPlaysNoted(if (seeding) emptyList() else seen.began, seeding)
    }
}
