package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeOutboxTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun queued(id: String) = QueuedJob(
        key = id,
        title = "Title $id",
        queuedAtEpochMs = 7,
        request = HomeJobRequest(
            BackupItem(id, "src", "Title $id", contentKind = "STANDARD", playbackType = "VIDEO"),
            audioOnly = false,
            maxHeight = 480,
        ),
    )

    @Test
    fun `jobs and shared links come back in order after a restart`() {
        val file = File(tmp.root, "home/outbox.json")
        val entries = listOf(queued("a"), QueuedShare("share:1", "a magnet", 9, "magnet:?xt=urn:btih:abc"), queued("b"))
        FileOutbox(file).save(entries)

        assertEquals(entries, FileOutbox(file).load())
    }

    @Test
    fun `nothing saved is an empty outbox`() {
        assertTrue(FileOutbox(File(tmp.root, "none.json")).load().isEmpty())
    }

    @Test
    fun `an unreadable file is kept aside and reads as empty, never as a crash`() {
        val file = File(tmp.root, "outbox.json")
        file.writeText("{ not json")

        assertTrue(FileOutbox(file).load().isEmpty())
        val kept = tmp.root.listFiles { f -> f.name.startsWith("outbox.json.unreadable-") }.orEmpty()
        assertEquals(1, kept.size)
        assertEquals("{ not json", kept.single().readText())
    }

    @Test
    fun `a file from a build that knows more is still read`() {
        val file = File(tmp.root, "outbox.json")
        FileOutbox(file).save(listOf(queued("a")))
        file.writeText(file.readText().replace("\"title\"", "\"someFutureField\":1,\"title\""))

        assertEquals(listOf(queued("a")), FileOutbox(file).load())
    }
}
