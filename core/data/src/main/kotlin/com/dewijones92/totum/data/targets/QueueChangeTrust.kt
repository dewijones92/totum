package com.dewijones92.totum.data.targets

/** Stops asking a device for changes after [LIMIT] in a row that did not add up, until the app starts again. */
public class QueueChangeTrust {
    private val wrongInARow = HashMap<String, Int>()

    /** Without its mark, a device's list is only ever sent whole or not at all. */
    @Synchronized
    public fun asking(held: TargetState): TargetState =
        if (stopped(held.target.id)) held.copy(revisionMark = null) else held

    @Synchronized
    public fun addedUp(id: String) {
        if (!stopped(id)) wrongInARow.remove(id)
    }

    /** True when this one makes it stop. */
    @Synchronized
    public fun wrong(id: String): Boolean {
        val before = wrongInARow[id] ?: 0
        wrongInARow[id] = before + 1
        return before + 1 == LIMIT
    }

    private fun stopped(id: String) = (wrongInARow[id] ?: 0) >= LIMIT

    private companion object {
        const val LIMIT = 2
    }
}
