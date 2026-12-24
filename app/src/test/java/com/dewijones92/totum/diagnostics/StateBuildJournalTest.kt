package com.dewijones92.totum.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StateBuildJournalTest {

    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, DiagnosticsStore.STATE_BUILDS_NAME) }

    private fun appStarts() = StateBuildJournal(file, now = { 1_793_000_000_000L })

    private fun appEndsDuringABuild(vararg reports: String) = appStarts().run {
        begin(reports.toList(), "java heap 62 MB, native heap 64 MB")
        reached("backup", "java heap 161 MB, native heap 391 MB")
    }

    @Test
    fun `a build the app did not live through is handed out once, with the reports it was for`() {
        appEndsDuringABuild("a.json", "b.json")

        assertEquals(listOf("a.json", "b.json"), appStarts().takeUnfinished())
        assertEquals(emptyList<String>(), appStarts().takeUnfinished())
    }

    @Test
    fun `one that nobody asked about yet is not forgotten by another start`() {
        appEndsDuringABuild("a.json")
        appStarts()

        assertEquals(listOf("a.json"), appStarts().takeUnfinished())
    }

    @Test
    fun `a build that was stopped, failed or finished is not unfinished`() {
        appStarts().run {
            begin(listOf("a.json"), "")
            stopped("memory was low")
        }
        assertEquals(emptyList<String>(), appStarts().takeUnfinished())
        appStarts().run {
            begin(listOf("a.json"), "")
            finished("built")
        }
        assertEquals(emptyList<String>(), appStarts().takeUnfinished())
    }

    @Test
    fun `a report that went without its state is named in the next report`() {
        appStarts().wentWithout("a.json")

        assertTrue("a.json" in appStarts().diagnostics().getValue("stateDump.sentWithout"))
    }

    @Test
    fun `the next report says where the unfinished build had got to and what memory it held`() {
        appEndsDuringABuild("a.json")

        val said = appStarts().diagnostics().getValue("stateDump.lastUnfinished")

        assertTrue(said, "\"backup\"" in said)
        assertTrue(said, "native heap 391 MB" in said)
        assertTrue(said, "2026-10-26" in said)
    }

    @Test
    fun `the last few builds are kept across starts, also the ones that failed`() {
        appStarts().run {
            stopped("the phone ran low")
            finished("built in 900ms")
            notBegun("for want of room")
        }
        val journal = appStarts()

        assertTrue("built in 900ms" in journal.diagnostics().getValue("stateDump.last"))
        assertTrue("the phone ran low" in journal.diagnostics().getValue("stateDump.earlier"))
        assertEquals(3, journal.earlier().size)
        repeat(20) { journal.stopped("again") }
        assertEquals(6, journal.earlier().size)
    }

    @Test
    fun `notes that cannot be read are started afresh`() {
        file.writeText("half a no")

        val journal = appStarts()

        assertEquals(emptyList<String>(), journal.takeUnfinished())
        assertEquals("▫️ none", journal.diagnostics()["stateDump.lastUnfinished"])
    }

    @Test
    fun `the notes are never taken for a report to send`() {
        appEndsDuringABuild("a.json")

        assertTrue(file.exists())
        assertEquals(emptyList<File>(), DiagnosticsStore.pendingIn(folder.root))
    }
}
