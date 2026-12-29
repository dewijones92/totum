package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext

/** The notes as the next start of the app would read them; a change made to these is on the disk at once. */
internal fun notesIn(folder: File) =
    DownloadNotes(notesFile(folder), CoroutineScope(Dispatchers.Unconfined), EmptyCoroutineContext)

private fun notesFile(folder: File) = File(folder, "download-notes.txt")

/** Nobody waits for the notes to be written, except who acts on the strength of one (ADR 346). */
@OptIn(ExperimentalCoroutinesApi::class)
class TheNotesAreWrittenBesideTheCallerTest {

    @get:Rule val temp = TemporaryFolder()

    private val id = MediaItemId("a")
    private val talk =
        MediaItem(id, SourceId("s"), "Made up", publishedAt = null, duration = null).asPlayable()
    private val neverFinishes = DownloadStrategy { _, _, _ ->
        flow {
            emit(DownloadState.Downloading(0, 1_000))
            awaitCancellation()
        }
    }

    /** Keeps what the notes on the disk say at the moment a record is made and at the moment it goes. */
    private inner class SeesTheDisk(private val inner: DownloadStore = InMemoryDownloadStore()) :
        DownloadStore by inner {
        val atPut = mutableListOf<DownloadNotes>()
        val atRemove = mutableListOf<DownloadNotes>()

        override suspend fun put(item: PlayableItem, state: DownloadState, audioOnly: Boolean) {
            atPut += notesIn(temp.root)
            inner.put(item, state, audioOnly)
        }

        override suspend fun remove(id: MediaItemId) {
            atRemove += notesIn(temp.root)
            inner.remove(id)
        }
    }

    private fun TestScope.appScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

    /** A disk that writes only when the test's other work lets it, as a slow one would. */
    private fun TestScope.manager(store: DownloadStore, app: CoroutineScope) =
        DefaultDownloadManager(temp.root, store, neverFinishes, app, disk = StandardTestDispatcher(testScheduler))

    @Test
    fun `two changes in a row are known at once, and end in the file in the right order`() = runTest {
        val notes = DownloadNotes(notesFile(temp.root), this, StandardTestDispatcher(testScheduler))

        notes.origin(id, DownloadOrigin.AUTOMATIC)
        notes.origin(id, DownloadOrigin.WIFI_ONLY)

        assertEquals(DownloadOrigin.WIFI_ONLY, notes.originOf(id))
        assertFalse("nobody waited for the disk", notesFile(temp.root).exists())
        runCurrent()
        assertEquals(DownloadOrigin.WIFI_ONLY, notesIn(temp.root).originOf(id))
    }

    @Test
    fun `many changes from real threads end in the file as they are in memory`() = runTest {
        val app = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val notes = DownloadNotes(notesFile(temp.root), app, Dispatchers.IO)
        val all = (1..300).map { MediaItemId("item-$it") }

        all.map { one ->
            app.launch {
                notes.cancelledNow(one)
                notes.origin(one, DownloadOrigin.AUTOMATIC)
                notes.askedAgain(listOf(one))
                notes.cancelledNow(one)
            }
        }.forEach { it.join() }
        notes.onDisk.caughtUp()

        assertEquals(all.toSet(), notesIn(temp.root).cancelledIds())
        app.cancel()
    }

    @Test
    fun `changes that wait together are one write, of the newest`() = runTest {
        var newest = 0
        var asked = 0
        val onDisk = NotesOnDisk(notesFile(temp.root), this, StandardTestDispatcher(testScheduler)) {
            asked++
            "$newest"
        }

        repeat(50) {
            newest++
            onDisk.changed()
        }
        runCurrent()

        assertEquals("50", notesFile(temp.root).readText())
        assertEquals(1, asked)
    }

    @Test
    fun `a cancel followed at once by a new start of the app is still a cancel`() = runTest {
        val store = SeesTheDisk()
        val before = appScope()
        val manager = manager(store, before)
        manager.download(talk)
        runCurrent()

        manager.cancel(id)
        before.cancel()

        assertEquals("the record goes only after the note", setOf(id), store.atRemove.single().cancelledIds())
        val after = appScope()
        assertEquals(setOf(id), manager(store, after).cancelledByUser.value)
        after.cancel()
    }

    @Test
    fun `that a film is not wanted is on the disk before there is a record to go on from`() = runTest {
        val store = SeesTheDisk()
        val app = appScope()

        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager(store, app).download(talk, audioOnly = true) }

        assertTrue(store.atPut.first().stopsAtAFilm(id))
        assertEquals(DownloadOrigin.AUTOMATIC, store.atPut.first().originOf(id))
        app.cancel()
    }

    @Test
    fun `a disk that takes nothing holds nobody up, and what was told is still known`() = runTest {
        val notAFolder = temp.newFile("not-a-folder")
        val notes = DownloadNotes(notesFile(notAFolder), this, StandardTestDispatcher(testScheduler))

        notes.cancelledNow(id)
        notes.onDisk.caughtUp()

        assertEquals(setOf(id), notes.cancelledIds())
    }
}
