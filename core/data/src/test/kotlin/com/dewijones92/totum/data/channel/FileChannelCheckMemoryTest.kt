package com.dewijones92.totum.data.channel

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class FileChannelCheckMemoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `failures and the last wall of server errors come back after a restart`() {
        val file = folder.root.resolve("channel-check.tsv")
        val notes = ChannelCheckNotes(
            failedAt = mapOf("UCa" to Instant.ofEpochMilli(1_000), "UCb" to Instant.ofEpochMilli(2_000)),
            serverErrorsAt = Instant.ofEpochMilli(3_000),
        )

        FileChannelCheckMemory(file).save(notes)

        assertEquals(notes, FileChannelCheckMemory(file).load())
    }

    @Test
    fun `no file, or lines it cannot read, start afresh rather than failing`() {
        val file = folder.root.resolve("channel-check.tsv")
        assertEquals(ChannelCheckNotes(), FileChannelCheckMemory(file).load())

        file.writeText("garbage\nfailed\tUCa\tnot-a-number\nfailed\tUCb\t5000\nserver-errors\tsoon")

        assertEquals(
            ChannelCheckNotes(failedAt = mapOf("UCb" to Instant.ofEpochMilli(5_000))),
            FileChannelCheckMemory(file).load(),
        )
    }
}
