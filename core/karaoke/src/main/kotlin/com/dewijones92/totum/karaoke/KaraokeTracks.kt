package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl

/** The parts of a song at normal speed and in its own key, all with the same start and the same length. */
public data class KaraokeTracks(
    public val sampleRate: Int,
    public val samples: Int,
    public val tracks: List<KaraokeTrack>,
) {
    public val parts: Set<SongPart> get() = tracks.mapTo(mutableSetOf()) { it.part }
}

public data class KaraokeTrack(
    public val part: SongPart,
    public val channels: Int,
    /** Silence that MP3 puts before every piece, in samples, for a decoder that leaves it in. */
    public val cutAtStart: Int,
    public val pieces: List<TrackPiece>,
)

/** One file of a track. It overlaps the one before it, and [from] is where it starts in the whole track. */
public data class TrackPiece(public val address: HttpUrl, public val from: Int, public val samples: Int) {
    public val end: Int get() = from + samples
}

/** Null when the parts cannot be laid side by side: another length, a gap between two pieces, or no piano. */
internal fun List<KaraokeTrack>.sideBySide(sampleRate: Int, samples: Int): KaraokeTracks? {
    val whole = all { it.covers(samples) } && distinctBy { it.part }.size == size && any { it.part == SongPart.PIANO }
    return if (whole && samples in 1..sampleRate * LONGEST_SECONDS) KaraokeTracks(sampleRate, samples, this) else null
}

private fun KaraokeTrack.covers(samples: Int): Boolean {
    val soundIsKnown = channels in 1..2 && cutAtStart >= 0
    val joined = pieces.zipWithNext().all { (one, next) -> next.from in one.from..one.end && next.end >= one.end }
    val fromStartToEnd = pieces.firstOrNull()?.from == 0 && pieces.last().end == samples
    return soundIsKnown && joined && fromStartToEnd
}

private const val LONGEST_SECONDS = 20 * 60
