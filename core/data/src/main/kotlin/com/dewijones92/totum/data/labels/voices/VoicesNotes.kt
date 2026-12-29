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

    /** The AI could not tell, or took it for one person, which it is wrong about too often to be shown. */
    NOT_SAID,
    NOT_ENGLISH,
    TOO_SHORT,

    /** Nearly all of it is adverts, an intro and the like. */
    NEARLY_ALL_SKIPPED,
    NO_TRANSCRIPT(14.days),
    TRANSCRIPT_NOT_FETCHED(1.days),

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
) {
    /** For the log and a report: how it ended and whose words, and nothing of the item. */
    public val told: String get() = outcome.name.lowercase() + from?.let { " (${it.name.lowercase()})" }.orEmpty()
}

/** What was asked, by item, and how much was asked on [day]. No word of a transcript is kept. */
@Serializable
public data class VoicesNotebook(
    val notes: Map<String, VoicesNote> = emptyMap(),
    val day: Long = 0,
    val transcripts: Int = 0,
    val pieces: Int = 0,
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
        return note.outcome.again?.let { since >= it } == true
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
        val note = VoicesNote(outcome, version, now(), from)
        change { it.copy(notes = it.notes.noted(id.value, note) { old -> old.at }) }
        return note
    }

    public suspend fun countTranscript(): Unit = change { it.copy(transcripts = it.transcripts + 1) }

    public suspend fun countPiece(): Unit = change { it.copy(pieces = it.pieces + 1) }

    private suspend fun change(how: (VoicesNotebook) -> VoicesNotebook) = notebook.change { how(it.on(day())) }

    private fun day(): Long = now().milliseconds.inWholeDays

    private fun VoicesNotebook.on(today: Long) =
        if (day == today) this else copy(day = today, transcripts = 0, pieces = 0)
}
