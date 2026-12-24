package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.data.phone.Added
import com.dewijones92.totum.data.phone.Located
import com.dewijones92.totum.data.phone.PickedFile
import com.dewijones92.totum.data.phone.PickedFileLocator
import com.dewijones92.totum.data.phone.PickedFiles
import com.dewijones92.totum.data.phone.SharedFileOffer
import com.dewijones92.totum.data.playlist.PlaylistAddition
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddedFilesTest {

    private object ReachesEverything : PickedFileLocator {
        override suspend fun locate(file: PickedFile, kind: PhoneMediaKind): Located =
            Located.AtPath("/storage/emulated/0/Music/" + file.displayName)

        override fun canRead(path: String): Boolean = true

        override fun keepAccess(file: PickedFile): Boolean = true
    }

    private val known = mapOf(
        "content://x/1" to PickedFile("content://x/1", "a.mp3", "audio/mpeg", 10),
        "content://x/2" to PickedFile("content://x/2", "b.jpg", "image/jpeg", 10),
    )

    private val describer = object : PickedFileDescribing {
        override fun describe(address: String, mimeType: String?): PickedFile = known.getValue(address)
    }

    private val song = SharedFileOffer("content://x/1", null)
    private val photo = SharedFileOffer("content://x/2", null)

    private fun TestScope.filesOver(operations: Operations) =
        AddedFiles(PickedFiles(ReachesEverything), describer, operations, this, StandardTestDispatcher(testScheduler))

    @Test
    fun `adding files shows an operation, then the sheet's result`() = runTest {
        val operations = Operations(clock = { 0L })
        val ended = mutableListOf<Ended>()
        val collector = launch { operations.ended.collect { ended += it } }
        val added = filesOver(operations)

        added.add(listOf(song, photo), via = "picker", subject = "Adding 2 files")
        advanceUntilIdle()

        val result = added.latest.value!!.results
        assertEquals(listOf(true, false), result.map { it is Added.Item })
        val end = ended.single()
        assertEquals(OperationKind.TASK, end.kind)
        assertEquals("Adding 2 files", end.subject)
        assertEquals(OperationEnd.Done(1, partial = true), end.end)
        assertTrue(operations.running.value.isEmpty())
        collector.cancel()
    }

    @Test
    fun `a pick of nothing shows nothing`() = runTest {
        val operations = Operations(clock = { 0L })
        val added = filesOver(operations)

        added.add(emptyList(), via = "picker", subject = "Adding 0 files")
        advanceUntilIdle()

        assertNull(added.latest.value)
        assertTrue(operations.running.value.isEmpty())
    }

    @Test
    fun `nothing addable ends the operation as nothing, with a sheet saying why`() = runTest {
        val operations = Operations(clock = { 0L })
        val ended = mutableListOf<Ended>()
        val collector = launch { operations.ended.collect { ended += it } }
        val added = filesOver(operations)

        added.add(listOf(photo), via = "share", subject = "Adding 1 file")
        advanceUntilIdle()

        assertTrue(ended.single().end is OperationEnd.NothingBecause)
        assertTrue(added.latest.value!!.results.single() is Added.Refused)
        collector.cancel()
    }

    @Test
    fun `added straight into a playlist, the good files land there and the sheet says where`() = runTest {
        val landed = mutableListOf<String>()
        val added = filesOver(Operations(clock = { 0L }))

        added.add(
            listOf(song, photo),
            via = "playlist-picker",
            subject = "Adding 2 files",
            into = PlaylistLanding("Car rides") { items ->
                landed += items.map { it.item.title }
                PlaylistAddition(PlaylistId("car"), "Car rides", added = items.size, already = 0)
            },
        )
        advanceUntilIdle()

        assertEquals(listOf("a"), landed)
        assertEquals("Car rides", added.latest.value!!.intoPlaylist?.name)
        assertEquals(1, added.latest.value!!.items.size)
    }

    @Test
    fun `nothing addable never touches the playlist`() = runTest {
        var touched = false
        val added = filesOver(Operations(clock = { 0L }))

        added.add(
            listOf(photo),
            via = "playlist-picker",
            subject = "Adding 1 file",
            into = PlaylistLanding("X") {
                touched = true
                PlaylistAddition(PlaylistId("x"), "X", added = it.size, already = 0)
            }
        )
        advanceUntilIdle()

        assertTrue(!touched)
        assertNull(added.latest.value!!.intoPlaylist)
    }

    @Test
    fun `closing the sheet clears it`() = runTest {
        val added = filesOver(Operations(clock = { 0L }))
        added.add(listOf(song), via = "picker", subject = "Adding 1 file")
        advanceUntilIdle()

        added.dismiss()

        assertNull(added.latest.value)
    }
}
