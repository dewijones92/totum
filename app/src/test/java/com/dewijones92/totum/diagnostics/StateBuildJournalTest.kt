package com.dewijones92.totum.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `after two builds the app did not live through, the report goes without its state`() {
        appEndsDuringABuild("a.json")
        assertNull(appStarts().giveUpOn("a.json"))
        appEndsDuringABuild("a.json")

        val journal = appStarts()
        val why = journal.giveUpOn("a.json")

        assertNotNull(why)
        assertTrue(why, "the app ended 2 times" in why!!)
        assertTrue("a.json" in appStarts().diagnostics().getValue("stateDump.sentWithout"))
    }

    @Test
    fun `each report counts only the builds that were for it`() {
        appEndsDuringABuild("a.json")
        appEndsDuringABuild("a.json", "b.json")

        val journal = appStarts()

        assertNull(journal.giveUpOn("b.json"))
        assertNotNull(journal.giveUpOn("a.json"))
        assertNull(journal.giveUpOn("a.json"))
    }

    @Test
    fun `a build that was stopped or failed does not count, and one that finished starts the count again`() {
        appEndsDuringABuild("a.json")
        appStarts().run {
            begin(listOf("a.json"), "")
            stopped("memory was low")
        }
        assertNull(appStarts().giveUpOn("a.json"))
        appStarts().run {
            begin(listOf("a.json"), "")
            finished("built")
        }
        appEndsDuringABuild("a.json")

        assertNull(appStarts().giveUpOn("a.json"))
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
    fun `notes that cannot be read are started afresh`() {
        file.writeText("half a no")

        val journal = appStarts()

        assertNull(journal.giveUpOn("a.json"))
        assertEquals("▫️ none", journal.diagnostics()["stateDump.lastUnfinished"])
    }

    @Test
    fun `the notes are never taken for a report to send`() {
        appEndsDuringABuild("a.json")

        assertTrue(file.exists())
        assertEquals(emptyList<File>(), DiagnosticsStore.pendingIn(folder.root))
    }
}
