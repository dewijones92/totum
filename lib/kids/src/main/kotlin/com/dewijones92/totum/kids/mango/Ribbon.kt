@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import kotlin.math.abs
import kotlin.math.hypot

internal class Ribbon(joints: Int) {
    private val size = (joints - 1) * STEPS + 1
    private val xs = FloatArray(size)
    private val ys = FloatArray(size)
    private val wide = FloatArray(size)
    private val normalX = FloatArray(size)
    private val normalY = FloatArray(size)

    fun along(chain: Chain, widths: FloatArray, awayX: Float = 0f, awayY: Float = 0f) {
        repeat(size) { nth ->
            val joint = minOf(nth / STEPS, chain.size - 2)
            val share = (nth - joint * STEPS) / STEPS.toFloat()
            xs[nth] = smooth(chain.size, joint, share, chain::x) - awayX
            ys[nth] = smooth(chain.size, joint, share, chain::y) - awayY
            wide[nth] = smooth(widths.size, joint, share, widths::get)
        }
        repeat(size) { nth ->
            val before = maxOf(nth - 1, 0)
            val after = minOf(nth + 1, size - 1)
            val far = hypot(xs[after] - xs[before], ys[after] - ys[before]).coerceAtLeast(0.01f)
            normalX[nth] = -(ys[after] - ys[before]) / far
            normalY[nth] = (xs[after] - xs[before]) / far
        }
    }

    fun draw(pen: Pen, paint: Paint, alpha: Float = 1f, from: Float = 0f, thick: Float = 1f, flat: Float = 1f) {
        val first = (from * (size - 1)).toInt()
        pen.from(edgeX(first, thick), edgeY(first, thick))
        for (nth in first + 1 until size) pen.to(edgeX(nth, thick), edgeY(nth, thick))
        pen.cap(size - 1, thick, flat, 1f)
        for (nth in size - 1 downTo first) pen.to(edgeX(nth, -thick), edgeY(nth, -thick))
        if (first == 0) pen.cap(0, -thick, flat, -1f)
        pen.fill(paint, alpha)
    }

    private fun edgeX(nth: Int, thick: Float) = xs[nth] + normalX[nth] * wide[nth] * thick

    private fun edgeY(nth: Int, thick: Float) = ys[nth] + normalY[nth] * wide[nth] * thick

    private fun Pen.cap(nth: Int, thick: Float, flat: Float, onwards: Float) {
        val outX = normalY[nth] * wide[nth] * onwards * flat * abs(thick)
        val outY = -normalX[nth] * wide[nth] * onwards * flat * abs(thick)
        val topX = xs[nth] + outX
        val topY = ys[nth] + outY
        bend(edgeX(nth, thick * ROUND) + outX * 0.92f, edgeY(nth, thick * ROUND) + outY * 0.92f, topX, topY)
        bend(
            edgeX(nth, -thick * ROUND) + outX * 0.92f,
            edgeY(nth, -thick * ROUND) + outY * 0.92f,
            edgeX(nth, -thick),
            edgeY(nth, -thick),
        )
    }

    private fun smooth(count: Int, joint: Int, share: Float, value: (Int) -> Float): Float {
        val a = value(maxOf(joint - 1, 0))
        val b = value(joint)
        val c = value(joint + 1)
        val d = value(minOf(joint + 2, count - 1))
        val two = share * share
        val bent = (c - a) * share + (2 * a - 5 * b + 4 * c - d) * two + (3 * b - a - 3 * c + d) * two * share
        return b + bent / 2f
    }

    private companion object {
        const val STEPS = 8
        const val ROUND = 0.92f
    }
}
