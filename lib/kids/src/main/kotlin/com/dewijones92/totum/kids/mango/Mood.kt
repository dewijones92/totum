package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot

public enum class Spot { BELLY, NOSE, TAIL, EARS }

public sealed interface Mood {
    public sealed interface Lasting : Mood

    public sealed interface Passing : Mood {
        public val lastsMs: Long
    }

    public data object Rests : Lasting

    public data object Listens : Lasting

    public data object Thinks : Lasting

    public data class Points(val at: Dot) : Lasting

    public data class Dances(val beatMs: Long) : Lasting

    public data object Juggles : Lasting

    public data object Sleeps : Lasting

    public data object Yawns : Passing {
        override val lastsMs: Long = 2_400
    }

    public data object Cheers : Passing {
        override val lastsMs: Long = 1_800
    }

    public data object Curious : Passing {
        override val lastsMs: Long = 1_400
    }

    public data object Surprised : Passing {
        override val lastsMs: Long = 1_100
    }

    public data object Slides : Passing {
        override val lastsMs: Long = 2_200
    }

    public data class Tickled(val spot: Spot, val nth: Int) : Passing {
        override val lastsMs: Long = 1_300
    }
}

public sealed interface Happening {
    public sealed interface ByTheChild : Happening

    public data object Touched : ByTheChild

    public data class Tickle(val spot: Spot) : ByTheChild

    public data object Right : ByTheChild

    public data object SomethingElse : ByTheChild

    public data object StopDone : ByTheChild

    public data object Asked : Happening

    public data object AskedAndDone : Happening

    public data class Shows(val at: Dot) : Happening

    public data class Music(val beatMs: Long) : Happening

    public data object MusicEnds : Happening

    public data object Wonder : Happening

    public data object Bedtime : Happening

    public data object InPlace : Happening

    public data object ShownEnough : Happening
}
