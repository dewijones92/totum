@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot

public object Pebble {
    public const val THROW_MS: Long = 1_050

    public fun at(bones: Bones, sinceMs: Long): Dot {
        val nth = (sinceMs / THROW_MS).toInt()
        val share = sinceMs.mod(THROW_MS) / THROW_MS.toFloat()
        val from = bones.catches(nth)
        val to = bones.catches(nth + 1)
        val high = 4f * share * (1f - share) * if (nth % 4 == 2) 128f else 92f
        return Dot(from.x + (to.x - from.x) * share, from.y + (to.y - from.y) * share - high)
    }

    private fun Bones.catches(nth: Int): Dot =
        if (nth % 4 == 3) {
            Dot(tail.x(tail.size - 1), tail.y(tail.size - 1) - 24f)
        } else {
            Dot(rightArm.x(2), rightArm.y(2) - 22f)
        }
}
