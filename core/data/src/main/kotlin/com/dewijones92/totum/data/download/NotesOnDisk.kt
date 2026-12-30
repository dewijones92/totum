package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * Keeps [file] as new as [text], without holding up whoever made the change (ADR 346).
 *
 * Every change is written straight away on [disk]. Only one write runs at a time, and each takes the newest text, so
 * changes that wait together become one write and an older text never lands on a newer one.
 */
internal class NotesOnDisk(
    private val file: File,
    private val scope: CoroutineScope,
    private val disk: CoroutineContext,
    private val text: () -> String,
) {
    private val oneWriter = Mutex()
    private val changes = AtomicLong()

    @Volatile
    private var written = 0L

    fun changed() {
        changes.incrementAndGet()
        scope.launch(disk) { write() }
    }

    /** Returns when every change made before this call is on the disk, or could not be written, which is logged. */
    suspend fun caughtUp() {
        if (written < changes.get()) withContext(disk) { write() }
    }

    private suspend fun write() = oneWriter.withLock {
        // Counted before the text is taken: a change in between is in the text, and at worst it is written twice.
        val upTo = changes.get()
        if (written < upTo) {
            runCatching { file.writeTextReplacing(text()) }
                .onSuccess { written = upTo }
                .onFailure { Diag.warn("download", "download notes not saved: $it") }
        }
    }
}
