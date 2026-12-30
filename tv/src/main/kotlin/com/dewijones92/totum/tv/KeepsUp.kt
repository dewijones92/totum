package com.dewijones92.totum.tv

internal class KeepsUp {
    data class Frames(val missed: Int, val all: Int)

    private class Look(val atMs: Long, val shown: Int, val dropped: Int)

    private val looks = ArrayDeque<Look>()
    private var movesSinceMs: Long? = null

    var last: Frames? = null
        private set

    fun startAgain() {
        looks.clear()
        movesSinceMs = null
        last = null
    }

    fun tooSlow(atMs: Long, shown: Int, dropped: Int, moves: Boolean): Boolean {
        val before = looks.lastOrNull()
        val countsAnew = before != null && (shown < before.shown || dropped < before.dropped)
        if (!moves || countsAnew) startAgain()
        if (!moves) return false
        val since = movesSinceMs ?: atMs.also { movesSinceMs = it }
        if (atMs - since < SETTLES_MS) return false
        looks.addLast(Look(atMs, shown, dropped))
        while (looks.size > 1 && atMs - looks[1].atMs >= WINDOW_MS) looks.removeFirst()
        val first = looks.first()
        if (atMs - first.atMs < WINDOW_MS) return false
        val missed = dropped - first.dropped
        val frames = Frames(missed, missed + shown - first.shown).also { last = it }
        return frames.all >= FEWEST_FRAMES && frames.missed * ONE_IN >= frames.all
    }

    companion object {
        const val SETTLES_MS = 3_000L
        const val WINDOW_MS = 6_000L
        const val FEWEST_FRAMES = 30
        const val ONE_IN = 3
    }
}
