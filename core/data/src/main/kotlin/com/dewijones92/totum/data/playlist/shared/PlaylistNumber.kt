package com.dewijones92.totum.data.playlist.shared

import kotlinx.serialization.Serializable

/** A run of numbers one start of the Pi gave out: everything after [from], until the next run's. */
@Serializable
public data class NumberRun(val id: String, val from: Long)

/**
 * Which state of the shared playlists a device holds: the file it came from, the run that gave the number out, and the
 * number. The run is there because a Pi put back to an older file counts on from an older number: without it, a number
 * from before would look like one from after.
 */
internal data class PlaylistNumber(val book: String, val run: String, val at: Long) {
    val text: String get() = "$book-$run-$at"

    companion object {
        private const val PARTS = 3

        fun of(text: String?): PlaylistNumber? {
            val parts = text?.split('-')?.takeIf { it.size == PARTS } ?: return null
            return parts[2].toLongOrNull()?.let { PlaylistNumber(parts[0], parts[1], it) }
        }
    }
}

internal sealed interface HeldNumber {
    val from: Long

    data object Never : HeldNumber {
        override val from: Long = 0
    }

    data class Fits(override val from: Long, val removalsForgotten: Boolean) : HeldNumber

    data object NotOurs : HeldNumber {
        override val from: Long = 0
    }
}

internal fun SharedPlaylistBook.numberAt(at: Long): String =
    PlaylistNumber(book, (runs.lastOrNull { it.from < at } ?: runs.first()).id, at).text

internal fun SharedPlaylistBook.judge(heard: String?): HeldNumber {
    if (heard == null) return HeldNumber.Never
    val number = PlaylistNumber.of(heard) ?: return HeldNumber.NotOurs
    // It heard of nothing yet, so all it has to say still waits there. Nothing has to be said again.
    if (number.at == 0L) return HeldNumber.Fits(0, removalsForgotten = forgottenUpTo > 0)
    if (number.book != book) return HeldNumber.NotOurs
    val index = runs.indexOfFirst { it.id == number.run }
    val fits = when {
        index < 0 -> runsForgotten && number.at <= runs.first().from
        else -> number.at in runs[index].from..(runs.getOrNull(index + 1)?.from ?: at)
    }
    return if (fits) HeldNumber.Fits(number.at, removalsForgotten = number.at < forgottenUpTo) else HeldNumber.NotOurs
}
