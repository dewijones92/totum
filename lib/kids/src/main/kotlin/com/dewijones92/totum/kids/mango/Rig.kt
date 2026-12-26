@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import kotlin.math.PI

public enum class Joint(internal val quick: Float, internal val damped: Float, internal val rest: Float = 0f) {
    LIFT(3.0f, 0.55f),
    LEAN(2.2f, 0.45f),
    TALL(3.6f, 0.4f, rest = 1f),
    LIES(1.7f, 0.85f),
    HEAD(2.6f, 0.5f),
    LOOK_X(5f, 1f),
    LOOK_Y(5f, 1f),
    LIDS(9f, 1f, rest = 1f),
    BROWS(5f, 0.7f),
    CHEEK(5f, 0.9f),
    JAW(6f, 0.65f, rest = 0.45f),
    ROUND_MOUTH(6f, 0.9f),
    TONGUE(5f, 0.6f),
    LEFT_EAR(3f, 0.3f),
    RIGHT_EAR(2.2f, 0.28f),
    LEFT_SHOULDER(2.8f, 0.5f, rest = 38f),
    LEFT_ELBOW(3.2f, 0.45f, rest = -86f),
    RIGHT_SHOULDER(2.8f, 0.5f, rest = 40f),
    RIGHT_ELBOW(3.2f, 0.45f, rest = -92f),
    REACH(3f, 0.7f),
    TAIL_ROOT(1.9f, 0.5f),
    TAIL_MIDDLE(1.4f, 0.4f),
    TAIL_TIP(1.05f, 0.32f),
    COILS(3f, 0.7f),
    SCARF(1.2f, 0.28f),
}

public class Rig(public var still: Boolean = false) {
    private val at = FloatArray(Joint.entries.size) { Joint.entries[it].rest }
    private val speed = FloatArray(at.size)
    private val aims = FloatArray(at.size)

    public var finger: Dot? = null

    public operator fun get(joint: Joint): Float = at[joint.ordinal]

    public fun moves(mood: Mood, sinceMs: Long, nowMs: Long, tookMs: Long) {
        aimAt(mood, aims)
        if (still) {
            aims.copyInto(at)
            return
        }
        aims.alive(mood, sinceMs / MS, nowMs)
        finger?.takeIf { mood != Mood.Sleeps }?.let(::looksAt)
        aims[Joint.TAIL_MIDDLE.ordinal] -= speed[Joint.LEAN.ordinal] * DRAGS + speed[Joint.TAIL_ROOT.ordinal] * TRAILS
        aims[Joint.TAIL_TIP.ordinal] -= speed[Joint.TAIL_MIDDLE.ordinal] * TRAILS
        aims[Joint.SCARF.ordinal] += speed[Joint.LIFT.ordinal] * BLOWS
        var left = tookMs.coerceIn(0, LONGEST_MS) / MS
        while (left > 0f) {
            val step = minOf(left, STEP)
            Joint.entries.forEach { it.springs(step) }
            left -= step
        }
    }

    private fun looksAt(finger: Dot) {
        aims[Joint.LOOK_X.ordinal] = finger.x.coerceIn(-1f, 1f)
        aims[Joint.LOOK_Y.ordinal] = finger.y.coerceIn(-1f, 1f)
        aims[Joint.HEAD.ordinal] += finger.x.coerceIn(-1f, 1f) * TURNS
    }

    private fun Joint.springs(seconds: Float) {
        val pull = 2f * PI.toFloat() * quick
        speed[ordinal] += (pull * pull * (aims[ordinal] - at[ordinal]) - 2f * damped * pull * speed[ordinal]) * seconds
        at[ordinal] += speed[ordinal] * seconds
    }

    private companion object {
        const val MS = 1_000f
        const val STEP = 1f / 120f
        const val LONGEST_MS = 100L
        const val DRAGS = 0.18f
        const val TRAILS = 0.12f
        const val BLOWS = 0.05f
        const val TURNS = 7f
    }
}
