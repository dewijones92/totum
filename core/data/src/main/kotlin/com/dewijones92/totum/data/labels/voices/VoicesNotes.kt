package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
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

    /** The same for something new: automatic captions can come hours after the video. */
    NO_TRANSCRIPT_YET(1.days),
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
    val refusedAt: Long = 0,
)

public interface VoicesNotesFile {
    public fun load(): VoicesNotebook

    public fun save(book: VoicesNotebook)
}

public class InMemoryVoicesNotes(private var held: VoicesNotebook = VoicesNotebook()) : VoicesNotesFile {
    override fun load(): VoicesNotebook = held

    override fun save(book: VoicesNotebook) {
        held = book
    }
}

public class VoicesNotesOnDisk(private val file: File) : VoicesNotesFile {
    override fun load(): VoicesNotebook = runCatching {
        if (file.exists()) AskJson.decodeFromString(VoicesNotebook.serializer(), file.readText()) else VoicesNotebook()
    }.getOrElse {
        Diag.warn(TAG, "dewidebug labels: the notes of what was asked could not be read, starting afresh: $it")
        VoicesNotebook()
    }

    override fun save(book: VoicesNotebook) {
        runCatching { file.writeTextReplacing(AskJson.encodeToString(VoicesNotebook.serializer(), book)) }
            .onFailure { Diag.warn(TAG, "dewidebug labels: the notes of what was asked could not be saved: $it") }
    }
}

/**
 * Its file can hold thousands of notes, so it is read and written on [io], and never by looking at [book]. All that
 * needs the notes waits until they are read, so that an early one cannot take the place of those in the file.
 */
public class VoicesNotes(
    private val file: VoicesNotesFile,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val oneAtATime = Mutex()

    @Volatile
    private var isRead = false
    private val held = MutableStateFlow(VoicesNotebook())

    /** What is known by now: empty until the file is read. */
    public val book: StateFlow<VoicesNotebook> get() = held.asStateFlow()

    /** Reads the file, the first time. */
    public suspend fun read() {
        if (!isRead) withContext(io) { oneAtATime.withLock { readOnce() } }
    }

    /** Whether [id] was never asked, was asked an older question, or had something in the way that can be over now. */
    public suspend fun isDue(id: MediaItemId): Boolean {
        read()
        val note = held.value.notes[id.value] ?: return true
        val since = (now() - note.at).milliseconds
        if (note.version < VoicesQuestion.VERSION) return since >= 1.days
        return note.outcome.again?.let { since >= it } == true
    }

    public suspend fun today(): VoicesNotebook {
        read()
        return held.value.on(day())
    }

    /** For a report, which cannot wait: null while the file was not read. */
    public fun ifRead(): VoicesNotebook? = if (isRead) held.value.on(day()) else null

    public suspend fun note(
        id: MediaItemId,
        outcome: VoicesOutcome,
        version: Int = VoicesQuestion.VERSION,
        from: WordsFrom? = null,
    ): VoicesNote {
        val note = VoicesNote(outcome, version, now(), from)
        change {
            val all = it.notes + (id.value to note)
            it.copy(notes = if (all.size <= KEEP) all else all.latest())
        }
        return note
    }

    public suspend fun countTranscript(): Unit = change { it.copy(transcripts = it.transcripts + 1) }

    public suspend fun countPiece(): Unit = change { it.copy(pieces = it.pieces + 1) }

    /** YouTube said "slow down" or "not a bot" at [at]. Written at once, so that an app that is killed keeps it. */
    public suspend fun refused(at: Long) {
        read()
        if (at > held.value.refusedAt) change { it.copy(refusedAt = at) }
    }

    /** YouTube is left alone for a day after it refused. A moment to come, of a clock set back since, becomes now. */
    public suspend fun restsFromYouTube(): Boolean {
        read()
        val at = held.value.refusedAt
        if (at > now()) change { it.copy(refusedAt = now()) }
        return at > 0 && now() - at < 1.days.inWholeMilliseconds
    }

    private suspend fun change(how: (VoicesNotebook) -> VoicesNotebook) = withContext(io) {
        oneAtATime.withLock {
            readOnce()
            held.value = how(held.value.on(day()))
            file.save(held.value)
        }
    }

    private fun readOnce() {
        if (isRead) return
        held.value = file.load()
        isRead = true
    }

    private fun day(): Long = now().milliseconds.inWholeDays

    private fun VoicesNotebook.on(today: Long) =
        if (day == today) this else copy(day = today, transcripts = 0, pieces = 0)

    private fun Map<String, VoicesNote>.latest(): Map<String, VoicesNote> =
        entries.sortedBy { it.value.at }.takeLast(KEEP).associate { it.toPair() }

    private companion object {
        const val KEEP = 5_000
    }
}

private const val TAG = "labels"
