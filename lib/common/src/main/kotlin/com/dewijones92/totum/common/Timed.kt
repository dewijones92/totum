package com.dewijones92.totum.common

/** Something with its own time in what plays: a line of a transcript, a line of a song, one syllable of it. */
public interface Timed {
    public val startMs: Long
    public val endMs: Long
}

/** The last one that has begun, or -1 before the first. */
public fun List<Timed>.indexAt(positionMs: Long): Int = indexOfLast { it.startMs <= positionMs }
