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
        if (lasting == Mood.Sleeps && what !is Happening.ByTheChild) return this
        val slept = mood(nowMs) == Mood.Sleeps
        val awake = if (what is Happening.ByTheChild) copy(touchedMs = nowMs) else this
        return when (what) {
            Happening.Touched -> if (slept) awake.briefly(Mood.Surprised, nowMs) else awake
            is Happening.Tickle -> awake.briefly(Mood.Tickled(what.spot, giggles), nowMs).copy(giggles = giggles + 1)
            Happening.Right -> awake.briefly(Mood.Cheers, nowMs)
            Happening.SomethingElse -> awake.briefly(Mood.Curious, nowMs)
            Happening.StopDone -> awake.briefly(Mood.Slides, nowMs)
            Happening.Wonder -> awake.briefly(Mood.Surprised, nowMs)
            Happening.Asked -> awake.goesOn(Mood.Listens, nowMs)
            Happening.AskedAndDone -> awake.goesOn(Mood.Thinks, nowMs)
            is Happening.Shows -> awake.goesOn(Mood.Points(what.at), nowMs)
            is Happening.Music -> awake.goesOn(Mood.Dances(what.beatMs), nowMs)
            Happening.MusicEnds -> awake.goesOn(Mood.Rests, nowMs)
            Happening.Bedtime -> awake.briefly(Mood.Yawns, nowMs).goesOn(Mood.Sleeps, nowMs)
        }
    }

    private fun briefly(mood: Mood.Passing, nowMs: Long) = copy(passing = mood, passingSinceMs = nowMs)

    private fun goesOn(mood: Mood.Lasting, nowMs: Long) =
        if (mood == lasting) this else copy(lasting = mood, lastingSinceMs = nowMs)

    private fun now(nowMs: Long): Pair<Mood, Long> {
        val brief = passing
        if (brief != null && nowMs - passingSinceMs < brief.lastsMs) return brief to passingSinceMs
        val alone = nowMs - touchedMs
        val asleep = SLEEPY_MS + Mood.Yawns.lastsMs
        return when {
            lasting == Mood.Sleeps -> Mood.Sleeps to lastingSinceMs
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
