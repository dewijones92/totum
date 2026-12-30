@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

public data class Tracing(val way: List<Dot>, val reached: Int = 0) {
    public val done: Boolean get() = reached >= way.size
    public val next: Dot? get() = way.getOrNull(reached)

    public fun to(at: Dot): Tracing {
        val further = way.drop(reached).takeWhile { it.within(REACH, at) }.size
        return copy(reached = reached + further)
    }

    public fun onward(by: Int): Tracing = copy(reached = (reached + by).coerceAtMost(way.size))

    private companion object {
        const val REACH = 0.13f
    }
}

public data class Rings(val heights: List<Float>, val through: Int = 0) {
    public val asked: Float? get() = heights.getOrNull(through)
    public val done: Boolean get() = asked == null

    public fun fly(height: Float): Rings {
        val ring = asked ?: return this
        return if (abs(ring - height) < REACH) copy(through = through + 1) else this
    }

    private companion object {
        const val REACH = 0.12f
    }
}

public data class Joining(val stars: List<Dot>, val shows: Passenger.Ours, val joined: Int = 0) {
    public val asked: Int? get() = joined.takeIf { it < stars.size }
    public val done: Boolean get() = asked == null

    public fun touch(star: Int): Joining = if (star == asked) copy(joined = joined + 1) else this
}

public object SeaAndSky {
    private const val POINTS = 36
    private val WAYS: List<(Float) -> Dot> = listOf(
        { Dot(it, 0.5f + 0.24f * sin(it * 2 * PI.toFloat())) },
        { Dot(it, 0.86f - 0.68f * sin(it * PI.toFloat())) },
        { Dot(it, 0.24f + 0.52f * abs((it * 4f).mod(2f) - 1f)) },
        { at -> turning(at) },
        { Dot(it, 0.8f - 0.56f * abs(sin(it * 2 * PI.toFloat()))) },
        { Dot(it, 0.2f + 0.6f * it + 0.12f * sin(it * 4 * PI.toFloat())) },
        { Dot(it, 0.16f + 0.66f * sin(it * PI.toFloat())) },
        { Dot(it, 0.5f + 0.34f * it * sin(it * 4 * PI.toFloat())) },
    )
    private val PICTURES = listOf(
        ("🐟" to "fish") to
            listOf(0.06f to 0.5f, 0.3f to 0.24f, 0.62f to 0.28f, 0.95f to 0.12f, 0.8f to 0.62f, 0.4f to 0.8f),
        ("⛵" to "boat") to
            listOf(0.5f to 0.06f, 0.8f to 0.42f, 0.55f to 0.55f, 0.95f to 0.72f, 0.72f to 0.92f, 0.24f to 0.9f),
        ("❤️" to "heart") to
            listOf(0.5f to 0.3f, 0.76f to 0.1f, 0.95f to 0.36f, 0.5f to 0.92f, 0.06f to 0.36f, 0.24f to 0.1f),
        ("🚀" to "rocket") to
            listOf(0.95f to 0.06f, 0.8f to 0.55f, 0.55f to 0.94f, 0.4f to 0.62f, 0.05f to 0.5f, 0.5f to 0.2f),
        ("🔔" to "bell") to
            listOf(0.5f to 0.05f, 0.8f to 0.34f, 0.96f to 0.82f, 0.5f to 0.95f, 0.04f to 0.82f, 0.2f to 0.34f),
        ("🍃" to "leaf") to
            listOf(0.05f to 0.94f, 0.18f to 0.48f, 0.52f to 0.14f, 0.95f to 0.06f, 0.86f to 0.52f, 0.5f to 0.82f),
    ).map { (shows, stars) ->
        Joining(stars.map { (x, y) -> Dot(x, y) }, Passenger.Ours(shows.first, WordId(shows.second)))
    }
    private val HEIGHTS = listOf(0.25f, 0.5f, 0.78f)

    private fun turning(at: Float): Dot {
        val angle = (at * 1.5f - 0.5f) * 2 * PI.toFloat()
        val round = 0.26f
        return Dot(0.2f + 0.6f * at + round * 0.7f * cos(angle), 0.5f + round * sin(angle))
    }

    public fun ways(step: Step, ride: Int): List<Tracing> {
        val many = 2 + step.ordinal / 3
        val from = if (step < Step.THIRD) 0 else 1
        return List(many) { nth -> WAYS[(from + nth + ride).mod(WAYS.size)] }
            .map { way -> Tracing(List(POINTS) { way(it / (POINTS - 1f)) }) }
    }

    public fun hungry(step: Step, random: Random): Serving {
        val most = 3 + step.ordinal / 2
        return Serving((1..most).shuffled(random).take(3).sorted().map(::Order))
    }

    public fun rings(step: Step, random: Random): Rings {
        val heights = generateSequence(HEIGHTS[1]) { last -> (HEIGHTS - last).random(random) }
        return Rings(heights.drop(1).take(4 + step.ordinal / 2).toList())
    }

    public fun stars(step: Step, ride: Int): Joining =
        PICTURES[ride.mod(PICTURES.size)].let { it.copy(stars = it.stars.take(4 + step.ordinal / 2)) }
}
