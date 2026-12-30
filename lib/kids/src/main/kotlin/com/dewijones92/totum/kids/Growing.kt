package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
public data class Size(val step: Step = Step.FIRST, val alone: Int = 0, val held: Boolean = false)

public enum class InPlace { TOUCH, MISS, HELP }

@Serializable
public data class Begun(
    val step: Step,
    val touched: Boolean = false,
    val misses: Int = 0,
    val helped: Boolean = false,
    val watched: Boolean = false,
) {
    internal val tooHard: Boolean get() = helped || misses >= TOO_MANY
    internal val alone: Boolean get() = !tooHard && misses <= A_SLIP
    internal val tellsNothing: Boolean get() = !touched || watched && !tooHard

    internal fun after(what: InPlace): Begun = when (what) {
        InPlace.TOUCH -> copy(touched = true)
        InPlace.MISS -> copy(touched = true, misses = (misses + 1).coerceAtMost(TOO_MANY))
        InPlace.HELP -> if (touched) copy(helped = true) else copy(watched = true)
    }

    private companion object {
        const val A_SLIP = 1
        const val TOO_MANY = 3
    }
}

public val Stop.grows: Movement?
    get() = when (this) {
        Stop.BONES, Stop.FEED, Stop.BRIDGE, Stop.BOATS, Stop.TOWER, Stop.WHALES, Stop.RINGS, Stop.STALL,
        Stop.FEELINGS,
        -> Movement.DRAG
        Stop.PIANO, Stop.STARS, Stop.LANTERNS -> Movement.TOUCH
        Stop.DIG, Stop.WASH, Stop.GUITAR -> Movement.WIPE
        Stop.ECHO, Stop.SOUNDS -> Movement.LISTEN
        Stop.TRACE -> Movement.DRAW
        Stop.PAINTS -> Movement.TURN
        Stop.PATCH, Stop.BAKERY, Stop.FLIGHT, Stop.PARTY, Stop.EGG, Stop.RAINBOW, Stop.FIREWORKS -> null
    }

private val Movement.startsWith: Game
    get() = when (this) {
        Movement.TOUCH, Movement.WIPE -> Game.COUNT
        Movement.DRAG, Movement.TURN, Movement.DRAW -> Game.FIND
        Movement.LISTEN -> Game.PAIRS
    }

public fun Movement.example(step: Step): Int = when (this) {
    Movement.TOUCH -> MusicMeadow.song(step, ride = 0).notes.size
    Movement.DRAG -> Harbour.tower(step, Random).pieces.size
    Movement.WIPE -> Harbour.mud(step)
    Movement.TURN -> NightMarket.stirs(step)
    Movement.DRAW -> SeaAndSky.ways(step, ride = 0).size
    Movement.LISTEN -> MusicMeadow.echo(step, Random).patterns.maxOf(List<Int>::size)
}

public fun Progress.size(of: Movement, languages: Set<Language>): Size =
    sizes[of] ?: Size(languages.minOfOrNull { step(of.startsWith, it) } ?: Step.FIRST)

public fun Progress.sizeIn(stop: Stop, languages: Set<Language>): Step =
    begun[stop]?.step ?: stop.grows?.let { size(it, languages).step } ?: Step.FIRST

public fun Progress.entering(stop: Stop, languages: Set<Language>): Progress =
    if (stop.grows == null || stop in begun) this else copy(begun = begun + (stop to Begun(sizeIn(stop, languages))))

public fun Progress.during(stop: Stop, what: InPlace, languages: Set<Language>): Progress {
    val movement = stop.grows ?: return this
    val before = begun[stop] ?: return this
    val now = before.after(what)
    val noted = copy(begun = begun + (stop to now))
    return if (now.tooHard && !before.tooHard) noted.moved(movement, languages) { it.smaller() } else noted
}

public fun Progress.finished(stop: Stop, languages: Set<Language>): Progress {
    val movement = stop.grows ?: return this
    val place = begun[stop] ?: return this
    val left = copy(begun = begun - stop)
    return when {
        place.tellsNothing -> left
        place.alone -> left.moved(movement, languages) { it.onceMoreAlone() }
        else -> left.moved(movement, languages) { it.copy(alone = 0) }
    }
}

public fun Progress.resize(of: Movement, step: Step, languages: Set<Language>): Progress =
    copy(sizes = sizes + (of to size(of, languages).copy(step = step, alone = 0)), begun = begun.without(of))

public fun Progress.holdSize(of: Movement, held: Boolean, languages: Set<Language>): Progress = copy(
    sizes = sizes + (of to size(of, languages).copy(held = held, alone = 0)),
    begun = if (held) begun.without(of) else begun,
)

private fun Map<Stop, Begun>.without(of: Movement) = filterKeys { it.grows != of }

private fun Progress.moved(of: Movement, languages: Set<Language>, by: (Size) -> Size): Progress {
    val before = size(of, languages)
    return if (before.held) this else copy(sizes = sizes + (of to by(before)))
}

private fun Size.smaller() = copy(step = step.down(), alone = 0)

private fun Size.onceMoreAlone() =
    if (alone + 1 < TIMES_ALONE) copy(alone = alone + 1) else copy(step = step.up(), alone = 0)

private const val TIMES_ALONE = 2
