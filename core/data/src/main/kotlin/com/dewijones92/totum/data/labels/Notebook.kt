package com.dewijones92.totum.data.labels

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import java.io.File
import kotlin.coroutines.CoroutineContext

public interface NotebookFile<T> {
    public fun load(): T

    public fun save(book: T)
}

public class NotebookInMemory<T>(private var held: T) : NotebookFile<T> {
    override fun load(): T = held

    override fun save(book: T) {
        held = book
    }
}

public class NotebookOnDisk<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val empty: T,
) : NotebookFile<T> {
    override fun load(): T = runCatching {
        if (file.exists()) AskJson.decodeFromString(serializer, file.readText()) else empty
    }.getOrElse {
        Diag.warn(TAG, "dewidebug labels: ${file.name} could not be read, starting afresh: $it")
        empty
    }

    override fun save(book: T) {
        runCatching { file.writeTextReplacing(AskJson.encodeToString(serializer, book)) }
            .onFailure { Diag.warn(TAG, "dewidebug labels: ${file.name} could not be saved: $it") }
    }
}

/**
 * What was asked about which item. Its file can hold thousands of notes, so it is read and written on [io], and never
 * by looking at [book]. All that needs the notes waits until they are read, so that an early one cannot take the place
 * of those in the file.
 */
public class Notebook<T>(
    private val file: NotebookFile<T>,
    empty: T,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val oneAtATime = Mutex()

    @Volatile
    private var isRead = false
    private val held = MutableStateFlow(empty)

    /** What is known by now: empty until the file is read. */
    public val book: StateFlow<T> = held.asStateFlow()

    /** Reads the file, the first time. */
    public suspend fun read(): T {
        if (!isRead) withContext(io) { oneAtATime.withLock { readOnce() } }
        return held.value
    }

    /** For a report, which cannot wait: null while the file was not read. */
    public fun ifRead(): T? = if (isRead) held.value else null

    public suspend fun change(how: (T) -> T): Unit = withContext(io) {
        oneAtATime.withLock {
            readOnce()
            held.value = how(held.value)
            file.save(held.value)
        }
    }

    private fun readOnce() {
        if (isRead) return
        held.value = file.load()
        isRead = true
    }
}

/** With this note, and without the oldest ones when there are too many. */
internal fun <N> Map<String, N>.noted(id: String, note: N, at: (N) -> Long): Map<String, N> {
    val all = this + (id to note)
    return if (all.size <= KEEP) all else all.entries.sortedBy { at(it.value) }.takeLast(KEEP).associate { it.toPair() }
}

private const val KEEP = 5_000
private const val TAG = "labels"
