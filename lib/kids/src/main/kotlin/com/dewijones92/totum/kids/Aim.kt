package com.dewijones92.totum.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

public data class Goal(val at: Dot, val open: Boolean = true)

public data class Aim(val goal: Int, val arrived: Boolean, val sure: Boolean = true) {
    public companion object {
        public const val ON_ITS_WAY: Float = 0.3f
        private const val MOVED = 0.08f
        private const val ON_IT = 0.17f
        private const val NEARER_ON_IT = 0.8f
        private const val NEARER_BESIDE_IT = 0.6f
        private const val PAST_IT = 1.15f
        private const val ONE_GOAL_DEGREES = 40f
        private const val MANY_GOALS_DEGREES = 25f
        private const val APART_DEGREES = 8f
        private const val FARTHER_ON_DEGREES = 12f
        private const val FARTHER_ON = 0.9f
        private const val LATE = 0.6f

        public fun of(from: Dot, there: Dot, goals: List<Goal>, reach: Float): Aim? {
            if (from.to(there) < MOVED) return null
            val nearest = goals.indices.minByOrNull { goals[it].at.to(there) } ?: return null
            val away = goals[nearest].at.to(there)
            val next = goals.nextAfter(nearest, there)
            fun clearlyNearer(share: Float) = goals[nearest].open && away <= next * share
            fun arrived() = Aim(nearest, arrived = true, sure = !mayGoFarther(from, there, goals, nearest))
            if (away < minOf(ON_IT, reach)) return if (clearlyNearer(NEARER_ON_IT)) arrived() else null
            val way = onTheWay(from, there, goals)
            val nearly = away < reach && (way == nearest || way == null && clearlyNearer(NEARER_BESIDE_IT))
            return if (nearly) arrived() else way?.let { Aim(it, arrived = false) }
        }

        private fun mayGoFarther(from: Dot, there: Dot, goals: List<Goal>, nearest: Int): Boolean =
            goals.withIndex().any { (nth, goal) ->
                nth != nearest && goal.open && turned(from, there, goal) <= FARTHER_ON_DEGREES &&
                    from.to(there) < FARTHER_ON * from.to(goal.at)
            }

        private fun onTheWay(from: Dot, there: Dot, goals: List<Goal>): Int? {
            val open = goals.indices.filter { goals[it].open }
            fun off(nth: Int) = turned(from, there, goals[nth])
            val byWay = open.sortedBy(::off)
            val best = byWay.firstOrNull() ?: return null
            val widest = if (open.size == 1) ONE_GOAL_DEGREES else MANY_GOALS_DEGREES
            val clear = off(best) <= widest && (byWay.size == 1 || off(byWay[1]) - off(best) >= APART_DEGREES)
            val share = from.to(there) / from.to(goals[best].at)
            val between = share > LATE && goals[best].at.to(there) > NEARER_ON_IT * goals.nextAfter(best, there)
            return best.takeIf { clear && !between && share in ON_ITS_WAY..PAST_IT }
        }

        private fun List<Goal>.nextAfter(nth: Int, there: Dot): Float =
            filterIndexed { other, _ -> other != nth }.minOfOrNull { it.at.to(there) } ?: Float.MAX_VALUE

        private fun turned(from: Dot, there: Dot, goal: Goal): Float =
            between(from.towards(there), from.towards(goal.at))

        private fun Dot.to(other: Dot): Float = hypot(other.x - x, other.y - y)

        private fun Dot.towards(other: Dot): Float = atan2(other.y - y, other.x - x) * HALF_A_TURN / PI.toFloat()

        private fun between(one: Float, other: Float): Float =
            abs((one - other).mod(2 * HALF_A_TURN)).let { minOf(it, 2 * HALF_A_TURN - it) }

        private const val HALF_A_TURN = 180f
    }
}
