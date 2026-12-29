package com.dewijones92.totum.data.words

import com.dewijones92.totum.data.radio.songKey
import com.dewijones92.totum.data.transcript.Cue
import kotlin.math.abs

/** What is known of the song whose words are wanted. */
public data class SongAsked(val title: String, val artist: String, val lengthMs: Long?) {
    /** The same for every version of the song, so a choice made once counts for each. */
    public val key: String? get() = songKey(title, artist)
}

/** One set of words that somebody wrote down. Other people's: on this device only, never in a log or a report. */
public data class SongWords(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String?,
    val lengthMs: Long?,
    val lines: List<Cue>,
    val plain: String?,
) {
    public val isTimed: Boolean get() = lines.isNotEmpty()

    internal fun apartFrom(song: SongAsked): Long? =
        if (lengthMs == null || song.lengthMs == null) null else abs(lengthMs - song.lengthMs)
}

public sealed interface WordsPick {
    public data class Sure(val words: SongWords) : WordsPick

    /** The same song by name, but the lengths are too far apart, or not known: a person has to say. */
    public data class Ask(val among: List<SongWords>) : WordsPick
    public data object Nothing : WordsPick
}

/**
 * Only words of the same song by the same artist count. Timed words fit a recording of the same length and no other,
 * so the length decides; [SURE_MS] leaves room for how services count it.
 */
public fun List<SongWords>.pickFor(song: SongAsked): WordsPick {
    val key = song.key ?: return WordsPick.Nothing
    val same = filter { songKey(it.title, it.artist) == key && (it.isTimed || !it.plain.isNullOrBlank()) }
    val timed = same.filter { it.isTimed }.sortedBy { it.apartFrom(song) ?: Long.MAX_VALUE }
    val sure = timed.firstOrNull()?.takeIf { best -> best.apartFrom(song)?.let { it <= SURE_MS } == true }
    if (sure != null) return WordsPick.Sure(sure)
    val maybe = timed.filter { words -> words.apartFrom(song)?.let { it <= MAYBE_MS } ?: true }
    if (maybe.isNotEmpty()) return WordsPick.Ask(maybe)
    return same.firstOrNull { !it.isTimed }?.let(WordsPick::Sure) ?: WordsPick.Nothing
}

private const val SURE_MS = 3_000L
private const val MAYBE_MS = 10_000L
