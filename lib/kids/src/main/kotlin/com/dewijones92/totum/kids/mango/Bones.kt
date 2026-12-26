@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

public class Chain internal constructor(public val size: Int) {
    private val xs = FloatArray(size)
    private val ys = FloatArray(size)

    public fun x(nth: Int): Float = xs[nth]

    public fun y(nth: Int): Float = ys[nth]

    internal fun put(nth: Int, x: Float, y: Float) {
        xs[nth] = x
        ys[nth] = y
    }

    internal fun goes(nth: Int, degrees: Float, far: Float) {
        val turned = degrees * PI.toFloat() / 180f
        put(nth, x(nth - 1) + cos(turned) * far, y(nth - 1) + sin(turned) * far)
    }

    internal fun away(x: Float, y: Float): Float = (0 until size).minOf { hypot(x(it) - x, y(it) - y) }
}

public class Bones {
    public val body: Chain = Chain(4)
    public val tail: Chain = Chain(TAIL_FAR.size + 1)
    public val leftArm: Chain = Chain(3)
    public val rightArm: Chain = Chain(3)
    public val feet: Chain = Chain(2)
    public var headX: Float = 0f
        private set
    public var headY: Float = 0f
        private set
    public var headTurned: Float = 0f
        private set

    public fun follow(rig: Rig) {
        val lies = rig[Joint.LIES].coerceIn(0f, 1f)
        val up = rig[Joint.LIFT].coerceAtLeast(0f)
        bendsBody(rig, lies, up)
        bendsTail(rig, lies)
        bendsArm(leftArm, between(-1f, 1f, lies), rig[Joint.LEFT_SHOULDER], rig[Joint.LEFT_ELBOW], -rig[Joint.REACH])
        bendsArm(rightArm, 1f, rig[Joint.RIGHT_SHOULDER], rig[Joint.RIGHT_ELBOW], rig[Joint.REACH])
        feet.put(0, between(-36f, -124f, lies), between(-4f, -14f, lies) - up * 0.8f)
        feet.put(1, between(38f, -96f, lies), between(-4f, -8f, lies) - up * 0.8f)
        val lean = rig[Joint.LEAN] * (1f - lies)
        headTurned = lean * 0.5f + rig[Joint.HEAD]
        val turned = headTurned * PI.toFloat() / 180f
        val neckX = body.x(NECK)
        val neckY = body.y(NECK)
        headX = neckX + between(sin(turned) * HEAD_UP, 34f, lies)
        headY = neckY - between(cos(turned) * HEAD_UP, 40f, lies)
    }

    public fun spot(x: Float, y: Float): Spot? {
        val toTheHead = hypot(x - headX, y - headY)
        return when {
            toTheHead < 34f -> Spot.NOSE
            toTheHead < 104f -> if (y < headY - 24f) Spot.EARS else Spot.NOSE
            body.away(x, y) < 72f -> Spot.BELLY
            tail.away(x, y) < 58f -> Spot.TAIL
            else -> null
        }
    }

    public fun looksTo(x: Float, y: Float): Dot = Dot(
        ((x - headX) / SEES).coerceIn(-1f, 1f),
        ((y - headY) / SEES).coerceIn(-1f, 1f),
    )

    private fun bendsBody(rig: Rig, lies: Float, up: Float) {
        val lean = rig[Joint.LEAN]
        val tall = rig[Joint.TALL]
        STANDS.forEachIndexed { nth, (x, y) ->
            val (alongX, alongY) = BELLY_DOWN[nth]
            val leant = sin(lean * PI.toFloat() / 180f) * (HIP_UP - y)
            body.put(nth, between(x + leant, alongX, lies), between(y * tall, alongY * tall, lies) - up)
        }
    }

    private fun bendsTail(rig: Rig, lies: Float) {
        val coils = rig[Joint.COILS].coerceIn(0f, 1f)
        val hipX = body.x(0)
        val hipY = body.y(0)
        tail.put(0, hipX + between(26f, 0f, maxOf(lies, coils)), hipY + between(6f, 10f, coils))
        var bent = rig[Joint.TAIL_ROOT]
        TAIL_FAR.forEachIndexed { nth, far ->
            if (nth in 1..2) bent += rig[Joint.TAIL_MIDDLE] / 2f
            if (nth in 3..5) bent += rig[Joint.TAIL_TIP] / 3f
            val rests = between(TAIL_STANDS[nth], TAIL_LIES[nth], lies) + bent * (1f - coils)
            val coil = if (nth == 0) COIL / 2f else COIL
            tail.goes(nth + 1, between(rests, TAIL_COILS[nth], coils), between(far, coil, coils))
        }
    }

    private fun bendsArm(chain: Chain, side: Float, shoulder: Float, elbow: Float, reach: Float) {
        val longer = 1f + reach.coerceIn(0f, 1f) * 0.45f
        chain.put(0, body.x(CHEST) + side * 34f, body.y(CHEST) + 2f)
        val out = side.coerceIn(-1f, 1f)
        chain.goes(1, 90f - shoulder * out, 52f * longer)
        chain.goes(2, 90f - (shoulder + elbow) * out, 48f * longer)
    }

    private fun between(from: Float, to: Float, share: Float) = from + (to - from) * share

    public companion object {
        public const val CHEST: Int = 2
        public const val NECK: Int = 3
        public const val WIDE: Float = 430f
        public const val HIGH: Float = 430f
        private const val HEAD_UP = 58f
        private const val HIP_UP = -38f
        private const val SEES = 220f
        private const val COIL = 62f
        private val STANDS = listOf(0f to -40f, 0f to -84f, 0f to -122f, 0f to -150f)
        private val BELLY_DOWN = listOf(-98f to -46f, -38f to -56f, 24f to -56f, 60f to -80f)
        private val TAIL_FAR = floatArrayOf(66f, 62f, 58f, 54f, 46f, 36f)
        private val TAIL_STANDS = floatArrayOf(14f, -22f, -58f, -84f, -84f, -62f)
        private val TAIL_LIES = floatArrayOf(-176f, -154f, -122f, -86f, -46f, -6f)
        private val TAIL_COILS = floatArrayOf(166f, 14f, 166f, 14f, 166f, 14f)
    }
}
