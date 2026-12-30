package com.dewijones92.totum.kids

public enum class OnTheWay(public val stopsTheTrain: Boolean) {
    SLEEPER(stopsTheTrain = true),
    WATER(stopsTheTrain = false),
    HALT(stopsTheTrain = true),
    TUNNEL(stopsTheTrain = false),
    FLOCK(stopsTheTrain = false),
    PUDDLE(stopsTheTrain = false),
}

public data class Met(val what: OnTheWay, val who: Passenger.Ours, val at: Float)

public data class Ride(val to: Stop, val meets: List<Met>) {
    val long: Float get() = (meets.lastOrNull()?.at ?: 0f) + LAST_STRETCH

    public companion object {
        internal const val FIRST_STRETCH = 1.15f
        internal const val STRETCH = 1.35f
        internal const val OUT_OF_THE_TUNNEL = 0.6f
        internal const val LAST_STRETCH = 1.2f

        public fun of(voyage: Voyage): Ride? {
            val to = voyage.train
            if (to == Stop.PARTY) return null
            val ways = if (to in voyage.stickers) SHORTER else WHOLE
            val way = ways.nth(voyage.rides)
            val met = way.zip(places(way)) { what, at -> Met(what, to.chapter.meets(what, voyage.rides), at) }
            return Ride(to, met)
        }

        private fun places(way: List<OnTheWay>): List<Float> =
            way.zipWithNext().runningFold(FIRST_STRETCH) { at, (one, next) ->
                val more = if (one == OnTheWay.TUNNEL && next == OnTheWay.HALT) OUT_OF_THE_TUNNEL else 0f
                at + STRETCH + more
            }
    }
}

internal class Ways(many: Int, private val step: Int) {
    val all: List<List<OnTheWay>> = orders(many).filter { way ->
        val stops = way.map(OnTheWay::stopsTheTrain)
        val twoStopsTogether = stops.zipWithNext().any { (one, next) -> one && next }
        !twoStopsTogether && (many < WHOLE_WAY || stops.any { it })
    }

    fun nth(ride: Int): List<OnTheWay> = all[(ride.toLong() * step).mod(all.size)]

    private fun orders(many: Int): List<List<OnTheWay>> =
        if (many == 0) {
            listOf(emptyList())
        } else {
            orders(many - 1).flatMap { way -> (OnTheWay.entries - way.toSet()).map { way + it } }
        }

    private companion object {
        const val WHOLE_WAY = 3
    }
}

internal val WHOLE = Ways(many = 3, step = 17)
internal val SHORTER = Ways(many = 2, step = 11)

private class Dwellers(val sleep: List<String>, val wait: List<String>, val swim: List<String>, val fly: List<String>)

private fun Chapter.meets(what: OnTheWay, ride: Int): Passenger.Ours {
    val here = LIVES_HERE.getValue(this)
    val some = when (what) {
        OnTheWay.SLEEPER -> here.sleep
        OnTheWay.HALT -> here.wait
        OnTheWay.WATER -> here.swim
        OnTheWay.FLOCK -> here.fly
        OnTheWay.TUNNEL -> LIGHTS
        OnTheWay.PUDDLE -> PADDLES
    }
    val word = Words[WordId(some[(ride + ride / some.size).mod(some.size)])]
    return Passenger.Ours(word.pictures.first(), word.id)
}

private val LIVES_HERE: Map<Chapter, Dwellers> = mapOf(
    Chapter.BIRTHDAY to Dwellers(
        sleep = listOf("cow", "sheep", "pig"),
        wait = listOf("dog", "rabbit", "cat"),
        swim = listOf("duck", "fish"),
        fly = listOf("bird", "hen"),
    ),
    Chapter.VALLEY to Dwellers(
        sleep = listOf("dinosaur", "snake"),
        wait = listOf("elephant", "monkey", "tiger"),
        swim = listOf("frog", "duck"),
        fly = listOf("dragon", "butterfly"),
    ),
    Chapter.HARBOUR to Dwellers(
        sleep = listOf("sheep", "dog", "horse"),
        wait = listOf("cat", "mouse", "bear"),
        swim = listOf("fish", "whale", "duck"),
        fly = listOf("bird", "bee"),
    ),
    Chapter.MEADOW to Dwellers(
        sleep = listOf("cow", "mouse", "horse"),
        wait = listOf("rabbit", "bear", "fox"),
        swim = listOf("frog", "duck"),
        fly = listOf("butterfly", "bee", "bird"),
    ),
    Chapter.SEA to Dwellers(
        sleep = listOf("cat", "dog", "pig"),
        wait = listOf("elephant", "bear", "monkey"),
        swim = listOf("whale", "fish"),
        fly = listOf("bird", "butterfly"),
    ),
    Chapter.MARKET to Dwellers(
        sleep = listOf("tiger", "lion", "sheep"),
        wait = listOf("fox", "monkey", "rabbit"),
        swim = listOf("frog", "fish"),
        fly = listOf("dragon", "bee"),
    ),
    Chapter.FESTIVAL to Dwellers(
        sleep = listOf("lion", "cow", "dinosaur"),
        wait = listOf("elephant", "cat", "dog"),
        swim = listOf("whale", "duck"),
        fly = listOf("dragon", "bird", "butterfly"),
    ),
)

private val LIGHTS = listOf("lantern", "star", "moon")
private val PADDLES = listOf("duck", "frog")
