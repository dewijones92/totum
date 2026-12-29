package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId

/**
 * The player refuses a jump in an item that it has not opened yet. The last one is kept here: an item that opens goes
 * there, and one that fails starts there the next time, because [jumps] stays open for it until then (ADR 331).
 */
internal class JumpsWhileItOpens(private val jumps: JumpsDuringRestarts) {
    private class Refused(val id: MediaItemId, val toMs: Long)

    private var last: Refused? = null

    fun refused(id: MediaItemId, toMs: Long) {
        if (last?.id != id) {
            areOver()
            jumps.began(id)
        }
        last = Refused(id, toMs)
        jumps.jumped(id, toMs)
    }

    /** Where the item that the player has now is to go, said once and only when [isOpen]. */
    fun dueIn(id: MediaItemId?, isOpen: Boolean): Long? {
        val jump = last ?: return null
        if (jump.id == id && !isOpen) return null
        areOver()
        return jump.toMs.takeIf { jump.id == id }
    }

    /** Another start takes the item where it is to go, or the player follows a jump by itself. */
    fun areOver() {
        last?.let { jumps.ended(it.id) }
        last = null
    }
}
