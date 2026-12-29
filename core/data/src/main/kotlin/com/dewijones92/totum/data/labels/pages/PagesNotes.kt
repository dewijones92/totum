package com.dewijones92.totum.data.labels.pages

import com.dewijones92.totum.data.labels.Notebook
import com.dewijones92.totum.data.labels.NotebookFile
import com.dewijones92.totum.data.labels.noted
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.days

@Serializable
public enum class PageOutcome {
    READ,

    /** The page has no description. That does not change, so it is as good as read. */
    NO_WORDS,

    /** Another day is another try. */
    FAILED,
}

@Serializable
public data class PageNote(val outcome: PageOutcome, val at: Long, val lengthAsked: Boolean = false)

/** What was done in one night, from noon to noon, so that a night on the charger is one and not two. */
@Serializable
public data class NightTally(
    val night: Long = 0,
    /** When it last did something. */
    val at: Long = 0,
    /** Questions to YouTube: watch pages, and the lengths of what can be a short. */
    val asks: Int = 0,
    val descriptions: Int = 0,
    val transcripts: Int = 0,
    val labelled: Int = 0,
)

/** Which watch pages were read, and what the last night brought. Neither a word of them nor a title is kept. */
@Serializable
public data class PagesNotebook(
    val notes: Map<String, PageNote> = emptyMap(),
    val lastNight: NightTally = NightTally(),
    val refusedAt: Long = 0,
) {
    public fun isRead(id: MediaItemId): Boolean = notes[id.value].let { it != null && it.outcome != PageOutcome.FAILED }
}

public class PagesNotes(
    file: NotebookFile<PagesNotebook>,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    io: CoroutineContext = Dispatchers.IO,
) {
    private val notebook = Notebook(file, PagesNotebook(), io)

    /** What is known by now: empty until the file is read. */
    public val book: StateFlow<PagesNotebook> get() = notebook.book

    public suspend fun read(): PagesNotebook = notebook.read()

    /** For a report, which cannot wait: null while the file was not read. */
    public fun ifRead(): PagesNotebook? = notebook.ifRead()

    /** The watch page of [id] was read for another reason, so it is not asked for again. */
    public suspend fun readAnyway(id: MediaItemId) {
        if (!read().isRead(id)) note(id, PageOutcome.READ, lengthAsked = false)
    }

    public suspend fun note(id: MediaItemId, outcome: PageOutcome, lengthAsked: Boolean): Unit = notebook.change {
        it.copy(notes = it.notes.noted(id.value, PageNote(outcome, now(), lengthAsked)) { old -> old.at })
    }

    /** Whether [note] is of a failure that may be over by now. */
    public fun mayTryAgain(note: PageNote): Boolean =
        note.outcome == PageOutcome.FAILED && now() - note.at >= 1.days.inWholeMilliseconds

    public suspend fun tonight(): NightTally = tonightIn(read())

    public fun tonightIn(book: PagesNotebook): NightTally =
        night().let { if (book.lastNight.night == it) book.lastNight else NightTally(night = it) }

    public suspend fun count(how: (NightTally) -> NightTally): Unit = notebook.change {
        it.copy(lastNight = how(tonightIn(it)).copy(at = now()))
    }

    /** YouTube says "slow down" or "not a bot": it is left alone for a day, also when the app starts again. */
    public suspend fun refused(says: Boolean): Boolean {
        if (says && !isRefusedIn(read())) notebook.change { it.copy(refusedAt = now()) }
        return says || isRefusedIn(read())
    }

    public fun isRefusedIn(book: PagesNotebook): Boolean =
        book.refusedAt > 0 && now() - book.refusedAt in 0 until 1.days.inWholeMilliseconds

    private fun night(): Long =
        Instant.ofEpochMilli(now()).atZone(zone()).minus(HALF_A_DAY).toLocalDate().toEpochDay()

    private companion object {
        val HALF_A_DAY: Duration = Duration.ofHours(12)
    }
}
