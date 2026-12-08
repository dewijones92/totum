package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LastHeardTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun job(id: String, state: HomeJobState = HomeJobState.DONE) = HomeJob(
        id,
        BackupItem(id, "src", "Title $id", contentKind = "STANDARD", playbackType = "VIDEO"),
        state,
        audioOnly = false,
        bytes = 5,
        totalBytes = 10,
    )

    @Test
    fun `a saved list comes back with the time it was heard`() {
        val file = File(tmp.root, "home/last-heard.json")
        FileLastHeard(file).save(LastHeardJobs(1_000, listOf(job("a"), job("b", HomeJobState.DOWNLOADING))))

        val back = FileLastHeard(file).load()

        assertEquals(1_000L, back?.atEpochMs)
        assertEquals(
            listOf("a" to HomeJobState.DONE, "b" to HomeJobState.DOWNLOADING),
            back?.jobs?.map { it.id to it.state }
        )
    }

    @Test
    fun `nothing saved reads as nothing heard`() {
        assertNull(FileLastHeard(File(tmp.root, "none.json")).load())
    }

    @Test
    fun `a file that cannot be read is kept aside and reads as nothing heard`() {
        val file = File(tmp.root, "last-heard.json")
        file.writeText("{ this is not a saved list")

        assertNull(FileLastHeard(file).load())

        val kept = tmp.root.listFiles { f -> f.name.startsWith("last-heard.json.unreadable-") }.orEmpty()
        assertEquals(1, kept.size)
        assertEquals("{ this is not a saved list", kept.single().readText())
    }

    @Test
    fun `a saved list with a field a later version added still reads`() {
        val file = File(tmp.root, "last-heard.json")
        FileLastHeard(file).save(LastHeardJobs(7, listOf(job("a"))))
        file.writeText(file.readText().replaceFirst("\"atEpochMs\"", "\"extra\":1,\"atEpochMs\""))

        assertEquals(7L, FileLastHeard(file).load()?.atEpochMs)
    }

    @Test
    fun `only a live or last-heard state knows when home was heard`() {
        assertEquals(5L, HomeHeard.Live(5).heardAtEpochMs)
        assertEquals(6L, HomeHeard.LastHeard(6, fromDisk = true).heardAtEpochMs)
        assertNull(HomeHeard.Never.heardAtEpochMs)
        assertTrue(HomeHeard.Live(5).isLive)
        assertTrue(HomeView(emptyList(), HomeHeard.LastHeard(6, fromDisk = false)).stale)
    }
}
