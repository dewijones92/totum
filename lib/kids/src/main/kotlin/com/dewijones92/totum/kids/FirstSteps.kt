package com.dewijones92.totum.kids

public enum class Lesson(public val movement: Movement, public val things: Int) {
    FLOWERS(Movement.TOUCH, things = 3),
    CLOUDS(Movement.WIPE, things = 3),
    COLOUR(Movement.DRAG, things = 2),
    WORD(Movement.LISTEN, things = 2),
    ;

    public val next: Lesson? get() = entries.getOrNull(ordinal + 1)
}

public data class FirstSteps(val lesson: Lesson, val done: Set<Int> = emptySet(), val misses: Int = 0) {
    public val asked: Int? get() = (0 until lesson.things).firstOrNull { it !in done }
    public val mangoDoes: Boolean get() = done.isEmpty()
    public val finished: Boolean get() = asked == null

    public fun touch(nth: Int): FirstSteps = when {
        nth !in 0 until lesson.things || nth in done -> this
        lesson.movement == Movement.LISTEN && nth != asked -> copy(misses = misses + 1)
        else -> copy(done = done + nth, misses = 0)
    }

    public companion object {
        public val WORDS: List<Passenger.Ours> =
            listOf(Passenger.Ours("🦆", WordId("duck")), Passenger.Ours("🚂", WordId("train")))
    }
}
