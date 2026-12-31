package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.Diag

public data class TargetPlaysNoted(val began: List<TargetPlayBegan>, val seeding: Boolean)

public class TargetPlayTracker(private val who: String) {
    private val playing = HashMap<String, String>()
    private var seeded = false

    public fun noteWholeRead(listed: List<TargetState>, why: String): TargetPlaysNoted =
        note(listed.map { it.toLook() }, why, wholeRead = true)

    public fun noteWholeLook(looks: List<TargetLook>, why: String): TargetPlaysNoted =
        note(looks, why, wholeRead = true)

    public fun noteOne(state: TargetState): TargetPlaysNoted = noteOne(state.toLook())

    public fun noteOne(look: TargetLook): TargetPlaysNoted =
        note(listOf(look), "state of ${look.target.label}", wholeRead = false)

    @Synchronized
    private fun note(looks: List<TargetLook>, why: String, wholeRead: Boolean): TargetPlaysNoted {
        val seen = TargetPlayLog.seenIn(playing.toMap(), looks)
        if (wholeRead) playing.clear() else playing.keys.removeAll(looks.map { it.target.id }.toSet())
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
