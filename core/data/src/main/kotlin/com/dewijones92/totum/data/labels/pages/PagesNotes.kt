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

    /** Tried again, after a longer wait each time: a page that is gone stays gone. */
    FAILED,
}

@Serializable
public data class PageNote(
    val outcome: PageOutcome,
    val at: Long,
    val lengthAsked: Boolean = false,
    /** How often it failed in a row. */
    val failures: Int = 0,
)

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
        if (!read().isRead(id)) notebook.change { it.with(id, PageOutcome.READ, lengthAsked = false) }
    }

    /** Whether the page was never asked for, or failed so long ago that it is worth another try. */
    public fun isDueIn(book: PagesNotebook, id: MediaItemId): Boolean {
        val note = book.notes[id.value] ?: return true
        val wait = WAITS[(note.failures - 1).coerceIn(WAITS.indices)]
        return note.outcome == PageOutcome.FAILED && now() - note.at >= wait.inWholeMilliseconds
    }

    /** Written before the questions, so that the limit of a night holds when the app is killed during one. */
    public suspend fun asking(questions: Int): Unit = count { it.copy(asks = it.asks + questions) }

    /** How an item ended, in one write with what it adds to the night: the file can be some 350 KB. */
    public suspend fun ended(
        id: MediaItemId,
        outcome: PageOutcome,
        lengthAsked: Boolean,
        adds: (NightTally) -> NightTally,
    ): Unit = notebook.change { it.with(id, outcome, lengthAsked).adding(adds) }

    public suspend fun tonight(): NightTally = tonightIn(read())

    public fun tonightIn(book: PagesNotebook): NightTally =
        night().let { if (book.lastNight.night == it) book.lastNight else NightTally(night = it) }

    public suspend fun count(how: (NightTally) -> NightTally): Unit = notebook.change { it.adding(how) }

    private fun PagesNotebook.adding(how: (NightTally) -> NightTally): PagesNotebook =
        copy(lastNight = how(tonightIn(this)).copy(at = now()))

    private fun PagesNotebook.with(id: MediaItemId, outcome: PageOutcome, lengthAsked: Boolean): PagesNotebook {
        val failures = if (outcome == PageOutcome.FAILED) (notes[id.value]?.failures ?: 0) + 1 else 0
        return copy(notes = notes.noted(id.value, PageNote(outcome, now(), lengthAsked, failures)) { it.at })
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

        /** After the first failure, the second, and each one from the third on. */
        val WAITS = listOf(1.days, 7.days, 30.days)
    }
}
