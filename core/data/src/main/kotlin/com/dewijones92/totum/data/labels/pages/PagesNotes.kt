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

/** How one question ended the last time, and how often it failed in a row. */
@Serializable
public data class PageAnswer(val outcome: PageOutcome, val at: Long, val failures: Int = 0)

/** The two questions about a video, each with its own waits. Null: never asked. */
@Serializable
public data class PageNote(val page: PageAnswer? = null, val length: PageAnswer? = null) {
    internal val at: Long get() = maxOf(page?.at ?: 0, length?.at ?: 0)
    internal val failed: Boolean get() = listOf(page, length).any { it?.outcome == PageOutcome.FAILED }
}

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
) {
    public fun isRead(id: MediaItemId): Boolean =
        notes[id.value]?.page.let { it != null && it.outcome != PageOutcome.FAILED }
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
        if (!read().isRead(id)) notebook.change { it.with(id, page = PageOutcome.READ, length = null) }
    }

    /** Whether it was never asked, or failed so long ago that it is worth another try. */
    public fun isDue(answer: PageAnswer?): Boolean {
        if (answer == null) return true
        val wait = WAITS[(answer.failures - 1).coerceIn(WAITS.indices)]
        return answer.outcome == PageOutcome.FAILED && now() - answer.at >= wait.inWholeMilliseconds
    }

    /** Written before the questions, so that the limit of a night holds when the app is killed during one. */
    public suspend fun asking(questions: Int): Unit = count { it.copy(asks = it.asks + questions) }

    /**
     * How an item ended, in one write with what it adds to the night: the file can be some 350 KB. Null: not asked, so
     * what is known of it stays.
     */
    public suspend fun ended(
        id: MediaItemId,
        page: PageOutcome?,
        length: PageOutcome?,
        adds: (NightTally) -> NightTally,
    ): Unit = notebook.change { it.with(id, page, length).adding(adds) }

    public suspend fun tonight(): NightTally = tonightIn(read())

    public fun tonightIn(book: PagesNotebook): NightTally =
        night().let { if (book.lastNight.night == it) book.lastNight else NightTally(night = it) }

    public suspend fun count(how: (NightTally) -> NightTally): Unit = notebook.change { it.adding(how) }

    private fun PagesNotebook.adding(how: (NightTally) -> NightTally): PagesNotebook =
        copy(lastNight = how(tonightIn(this)).copy(at = now()))

    private fun PagesNotebook.with(id: MediaItemId, page: PageOutcome?, length: PageOutcome?): PagesNotebook {
        val old = notes[id.value]
        val note = PageNote(old?.page.then(page), old?.length.then(length))
        return copy(notes = notes.noted(id.value, note) { it.at })
    }

    private fun PageAnswer?.then(outcome: PageOutcome?): PageAnswer? = when (outcome) {
        null -> this
        PageOutcome.FAILED -> PageAnswer(outcome, now(), failures = (this?.failures ?: 0) + 1)
        PageOutcome.READ, PageOutcome.NO_WORDS -> PageAnswer(outcome, now())
    }

    private fun night(): Long =
        Instant.ofEpochMilli(now()).atZone(zone()).minus(HALF_A_DAY).toLocalDate().toEpochDay()

    private companion object {
        val HALF_A_DAY: Duration = Duration.ofHours(12)

        /** After the first failure, the second, and each one from the third on. */
        val WAITS = listOf(1.days, 7.days, 30.days)
    }
}
