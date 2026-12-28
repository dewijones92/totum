package com.dewijones92.totum.kids.mango

public data class Heart(
    private val lasting: Mood.Lasting = Mood.Rests,
    private val lastingSinceMs: Long = 0,
    private val passing: Mood.Passing? = null,
    private val passingSinceMs: Long = 0,
    private val touchedMs: Long = 0,
    private val giggles: Int = 0,
) {
    public fun mood(nowMs: Long): Mood = now(nowMs).first

    public fun sinceMs(nowMs: Long): Long = nowMs - now(nowMs).second

    public fun feels(what: Happening, nowMs: Long): Heart {
        if (lasting == Mood.Sleeps) return this
        val slept = mood(nowMs) == Mood.Sleeps
        val awake = if (what is Happening.ByTheChild) copy(touchedMs = nowMs) else this
        val brief = passingAfter(what, slept)
        val next = lastingAfter(what)
        val moved = if (brief == null) awake else awake.briefly(brief, nowMs)
        val after = if (next == null) moved else moved.goesOn(next, nowMs)
        return if (what is Happening.Tickle) after.copy(giggles = giggles + 1) else after
    }

    private fun passingAfter(what: Happening, slept: Boolean): Mood.Passing? = when (what) {
        Happening.Touched -> Mood.Surprised.takeIf { slept }
        is Happening.Tickle -> Mood.Tickled(what.spot, giggles)
        Happening.Right -> Mood.Cheers
        Happening.InPlace -> Mood.Cheers.takeUnless { slept }
        Happening.SomethingElse -> Mood.Curious
        Happening.StopDone -> Mood.Slides.takeUnless { slept }
        Happening.Bedtime -> Mood.Yawns
        is Happening.Shows, Happening.ShownEnough, Happening.Asked, Happening.AskedAndDone -> null
        is Happening.Music, Happening.MusicEnds -> null
    }

    private fun lastingAfter(what: Happening): Mood.Lasting? = when (what) {
        Happening.Asked -> Mood.Listens.unlessItDances()
        Happening.AskedAndDone -> Mood.Thinks.unlessItDances()
        is Happening.Shows -> Mood.Points(what.at).unlessItDances()
        Happening.ShownEnough -> Mood.Rests.takeIf { lasting is Mood.Points }
        is Happening.Music -> Mood.Dances(what.beatMs)
        Happening.MusicEnds -> Mood.Rests
        Happening.Bedtime -> Mood.Sleeps
        is Happening.ByTheChild, Happening.InPlace, Happening.StopDone -> null
    }

    private fun Mood.Lasting.unlessItDances(): Mood.Lasting? = takeUnless { lasting is Mood.Dances }

    private fun briefly(mood: Mood.Passing, nowMs: Long) = copy(passing = mood, passingSinceMs = nowMs)

    private fun goesOn(mood: Mood.Lasting, nowMs: Long) =
        if (mood == lasting) this else copy(lasting = mood, lastingSinceMs = nowMs)

    private fun now(nowMs: Long): Pair<Mood, Long> {
        val brief = passing
        if (brief != null && nowMs - passingSinceMs < brief.lastsMs) return brief to passingSinceMs
        val alone = nowMs - touchedMs
        val asleep = SLEEPY_MS + Mood.Yawns.lastsMs
        val sleptBefore = lastingSinceMs - touchedMs >= asleep
        return when {
            lasting == Mood.Sleeps -> Mood.Sleeps to lastingSinceMs
            lasting is Mood.Dances && !sleptBefore -> lasting to lastingSinceMs
            alone >= asleep -> Mood.Sleeps to touchedMs + asleep
            alone >= SLEEPY_MS -> Mood.Yawns to touchedMs + SLEEPY_MS
            !lasting.givesWay -> lasting to lastingSinceMs
            nowMs - maxOf(touchedMs, lastingSinceMs) >= PLAYFUL_MS ->
                Mood.Juggles to maxOf(touchedMs, lastingSinceMs) + PLAYFUL_MS
            else -> lasting to maxOf(touchedMs, lastingSinceMs)
        }
    }

    private val Mood.Lasting.givesWay: Boolean get() = this == Mood.Rests || this == Mood.Thinks

    public companion object {
        public const val PLAYFUL_MS: Long = 6_000
        public const val SLEEPY_MS: Long = 60_000
    }
}
