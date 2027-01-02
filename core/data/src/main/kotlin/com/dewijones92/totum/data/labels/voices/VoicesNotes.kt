package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.data.labels.Notebook
import com.dewijones92.totum.data.labels.NotebookFile
import com.dewijones92.totum.data.labels.noted
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds

/** How asking about an item ended. [again] is when it is worth another look; null is never, with the same question. */
@Serializable
public enum class VoicesOutcome(public val again: Duration? = null) {
    SEVERAL,

    /** The AI at home judged that one person speaks alone, not a conversation. */
    ONE,

    /** The AI could not tell, or an older version did not separate "one person" from "unsure". */
    NOT_SAID,
    NOT_ENGLISH,
    TOO_SHORT,

    /** Nearly all of it is adverts, an intro and the like. */
    NEARLY_ALL_SKIPPED,
    NO_TRANSCRIPT(14.days),

    /** The same for something new: automatic captions can come hours after the video. */
    NO_TRANSCRIPT_YET(1.days),
    TRANSCRIPT_NOT_FETCHED(1.days),

    /** The home server answered for others, and again and again not for this one. The wait grows: [VoicesNotes]. */
    NO_ANSWER(1.days),

    /** Not the same as "it has none": sending the adverts along could give a wrong answer. */
    SECTIONS_NOT_FETCHED(1.days),
}

/** Whose words were read: a machine's captions, captions made by hand, or the transcript of the show itself. */
@Serializable
public enum class WordsFrom { AUTO_CAPTIONS, CAPTIONS, SHOW }

@Serializable
public data class VoicesNote(
    val outcome: VoicesOutcome,
    val version: Int,
    val at: Long,
    val from: WordsFrom? = null,
    /** How often in a row it was given up without an answer. */
    val givenUp: Int = 0,
) {
    /** For the log and a report: how it ended and whose words, and nothing of the item. */
    public val told: String get() = outcome.name.lowercase() + from?.let { " (${it.name.lowercase()})" }.orEmpty()
}

/** A piece without an answer: how often, and how many others had been answered when it first failed. */
@Serializable
public data class Unanswered(val failures: Int, val answeredBefore: Int)

/** What was asked, by item, and how much was asked on [day]. No word of a transcript is kept. */
@Serializable
public data class VoicesNotebook(
    val notes: Map<String, VoicesNote> = emptyMap(),
    val day: Long = 0,
    val transcripts: Int = 0,
    val pieces: Int = 0,
    val refusedAt: Long = 0,
    val answered: Int = 0,
    val unanswered: Map<String, Unanswered> = emptyMap(),
)

public class VoicesNotes(
    file: NotebookFile<VoicesNotebook>,
    private val now: () -> Long = System::currentTimeMillis,
    io: CoroutineContext = Dispatchers.IO,
) {
    private val notebook = Notebook(file, VoicesNotebook(), io)

    /** What is known by now: empty until the file is read. */
    public val book: StateFlow<VoicesNotebook> get() = notebook.book

    /** Reads the file, the first time. */
    public suspend fun read() {
        notebook.read()
    }

    /** Whether [id] was never asked, was asked an older question, or had something in the way that can be over now. */
    public suspend fun isDue(id: MediaItemId): Boolean {
        val note = notebook.read().notes[id.value] ?: return true
        val since = (now() - note.at).milliseconds
        if (note.version < VoicesQuestion.VERSION) return since >= 1.days
        val wait = if (note.givenUp > 0) WAITS[(note.givenUp - 1).coerceIn(WAITS.indices)] else note.outcome.again
        return wait != null && since >= wait
    }

    public suspend fun today(): VoicesNotebook = notebook.read().on(day())

    /** For a report, which cannot wait: null while the file was not read. */
    public fun ifRead(): VoicesNotebook? = notebook.ifRead()?.on(day())

    public suspend fun note(
        id: MediaItemId,
        outcome: VoicesOutcome,
        version: Int = VoicesQuestion.VERSION,
        from: WordsFrom? = null,
    ): VoicesNote {
        val before = notebook.read().notes[id.value]?.givenUp ?: 0
        val note = VoicesNote(outcome, version, now(), from, if (outcome == VoicesOutcome.NO_ANSWER) before + 1 else 0)
        val answered =
            outcome == VoicesOutcome.SEVERAL || outcome == VoicesOutcome.ONE || outcome == VoicesOutcome.NOT_SAID
        change {
            it.copy(
                notes = it.notes.noted(id.value, note) { old -> old.at },
                answered = it.answered + if (answered) 1 else 0,
                unanswered = it.unanswered - id.value,
            )
        }
        return note
    }

    /** One more try without an answer. True when it is the piece and not the server: others were answered meanwhile. */
    public suspend fun failed(id: MediaItemId): Boolean {
        val book = notebook.read()
        val before = book.unanswered[id.value] ?: Unanswered(failures = 0, book.answered)
        val now = before.copy(failures = before.failures + 1)
        change {
            val all = (it.unanswered - id.value + (id.value to now)).entries.toList()
            it.copy(unanswered = all.takeLast(MOST_UNANSWERED).associate { (key, value) -> key to value })
        }
        return now.failures >= GIVE_UP_AFTER && book.answered > now.answeredBefore
    }

    public suspend fun countTranscript(): Unit = change { it.copy(transcripts = it.transcripts + 1) }

    public suspend fun countPiece(): Unit = change { it.copy(pieces = it.pieces + 1) }

    /** YouTube said "slow down" or "not a bot" at [at]. Written at once, so that an app that is killed keeps it. */
    public suspend fun refused(at: Long) {
        if (at > notebook.read().refusedAt) change { it.copy(refusedAt = at) }
    }

    /** YouTube is left alone for a day after it refused. A moment to come, of a clock set back since, becomes now. */
    public suspend fun restsFromYouTube(): Boolean {
        val book = notebook.read()
        if (book.refusedAt > now()) change { it.copy(refusedAt = now()) }
        return isRefusedIn(book)
    }

    public fun isRefusedIn(book: VoicesNotebook): Boolean =
        book.refusedAt > 0 && now() - book.refusedAt < 1.days.inWholeMilliseconds

    private suspend fun change(how: (VoicesNotebook) -> VoicesNotebook) = notebook.change { how(it.on(day())) }

    private fun day(): Long = now().milliseconds.inWholeDays

    private fun VoicesNotebook.on(today: Long) =
        if (day == today) this else copy(day = today, transcripts = 0, pieces = 0)

    private companion object {
        const val GIVE_UP_AFTER = 3
        const val MOST_UNANSWERED = 100

        /** After it was given up once, twice, and each time from the third on. */
        val WAITS = listOf(1.days, 3.days, 7.days)
    }
}
