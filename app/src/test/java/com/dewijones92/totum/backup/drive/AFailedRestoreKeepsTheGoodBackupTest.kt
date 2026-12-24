package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class AFailedRestoreKeepsTheGoodBackupTest {

    @get:Rule val temp = TemporaryFolder()

    private var settingsRestore: () -> Unit = {}
    private val service = BackupService(
        subscriptions = InMemorySubscriptionStore(),
        playlists = InMemoryLocalPlaylistStore(),
        queueStore = InMemoryQueueStore(),
        progress = InMemoryPlaybackProgressStore(),
        settings = object : BackupService.BackupSettings {
            override fun export() = mapOf("phone" to "the new, nearly empty one")
            override fun restore(values: Map<String, String>) = settingsRestore()
        },
        appVersion = "test",
    )

    private class Drive(val dir: File, private val single: Boolean) : BackupFolder {
        private val local = LocalBackupFolder(dir)
        override val where = "a folder on Google Drive"
        var listFails: Exception? = null
        var readFails: Exception? = null
        var keepFails: Exception? = null
        val writes = mutableListOf<String>()

        override suspend fun list(): List<BackupCopy> {
            listFails?.let { throw it }
            return if (single) listOf(BackupCopy(DriveBackup.LATEST, 1)) else local.list()
        }

        override suspend fun read(name: String): String? {
            readFails?.let { throw it }
            return local.read(name)?.takeIf { it.isNotBlank() }
        }

        override suspend fun write(name: String, text: String) {
            writes += name
            local.write(name, text)
        }

        override suspend fun delete(name: String) = local.delete(name)

        override suspend fun keep(name: String, under: String): Kept {
            keepFails?.let { throw it }
            if (single) return if (read(name) == null) Kept.SAFE else Kept.NO_ROOM
            return local.keep(name, under)
        }
    }

    private val folder by lazy { Drive(temp.newFolder(), single = false) }
    private val file by lazy { Drive(temp.newFolder(), single = true) }
    private val phone by lazy { LocalBackupFolder(temp.newFolder()) }
    private val locations = InMemoryBackupLocationStore()
    private val folderPlace = BackupLocation("content://com.google.android.apps.docs.storage/tree/a", isFolder = true)
    private val filePlace =
        BackupLocation("content://com.google.android.apps.docs.storage/document/b", isFolder = false)
    private var day = LocalDate.of(2026, 12, 24)
    private val drive by lazy {
        DriveBackup(service, locations, { if (it.isFolder) folder else file }, phone, today = { day })
    }
    private val prompt by lazy { LaunchBackup(drive, Operations(), "Backing up", "Restoring") }

    private fun put(where: Drive, name: String, text: String, modifiedAtMs: Long = 1_000) {
        File(where.dir, name).apply {
            writeText(text)
            setLastModified(modifiedAtMs)
        }
    }

    private fun Drive.names() = dir.list().orEmpty().sorted()
    private fun Drive.text(name: String) = File(dir, name).readText()

    private suspend fun goodText(): String =
        BackupCodec.encode(service.create(includeQueue = false).copy(settings = mapOf("phone" to "the old, full one")))

    private suspend fun nothingChanged(where: Drive, good: String) {
        assertEquals(emptyList<String>(), where.writes)
        assertEquals(good, where.text(DriveBackup.LATEST))
        assertNull("a failed restore set the place up", locations.current)
        assertFalse("the next change would back up", drive.backUpNow("a change after the failed restore"))
        assertEquals(good, where.text(DriveBackup.LATEST))
    }

    @Test
    fun `a file that cannot be opened is told, not set up and not written over`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)
        folder.readFails = IOException("no network")

        val step = prompt.restore(folderPlace)

        step as LaunchStep.RestoreFailed
        assertTrue(step.why, "could not be opened" in step.why && "no network" in step.why)
        nothingChanged(folder, good)
    }

    @Test
    fun `a folder that cannot be listed is not taken for an empty one`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)
        folder.listFails = IOException("no network")

        val step = prompt.restore(folderPlace)

        step as LaunchStep.RestoreFailed
        assertTrue(step.why, "could not be listed" in step.why)
        nothingChanged(folder, good)
    }

    @Test
    fun `an empty file, a file that is no backup and one from a newer Totum are each told`() = runTest {
        val newer = BackupCodec.encode(service.create(includeQueue = false).copy(version = Backup.CURRENT_VERSION + 1))
        val files = listOf("" to "is empty", "{ cut off" to "not a readable backup", newer to "newer Totum")
        files.forEach { (text, why) ->
            put(file, DriveBackup.LATEST, text)

            val step = prompt.restore(filePlace)

            step as LaunchStep.RestoreFailed
            assertTrue(step.why, why in step.why)
            nothingChanged(file, text)
        }
    }

    @Test
    fun `a restore that stops part way is told and leaves the place alone`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)
        settingsRestore = { error("a setting would not go in") }

        val step = prompt.restore(folderPlace)

        step as LaunchStep.RestoreFailed
        assertTrue(step.why, "stopped part way" in step.why)
        nothingChanged(folder, good)
    }

    @Test
    fun `try again restores once the place answers, and backs up there from then on`() = runTest {
        put(folder, DriveBackup.LATEST, goodText())
        folder.readFails = IOException("no network")
        val failed = prompt.restore(folderPlace) as LaunchStep.RestoreFailed
        folder.readFails = null

        assertTrue(prompt.restore(failed.location) is LaunchStep.Restored)

        assertEquals(folderPlace, locations.current)
        assertTrue(drive.backUpNow("a change"))
        assertEquals("a restored backup needs no second copy", 2, folder.names().size)
    }

    @Test
    fun `a folder that was read and holds nothing gets the first backup`() = runTest {
        assertEquals(LaunchStep.Finished, prompt.restore(folderPlace))

        assertEquals(listOf("totum-backup-2026-12-24.json", DriveBackup.LATEST), folder.names())
        assertEquals(folderPlace, locations.current)
    }

    @Test
    fun `starting fresh keeps every backup already there, for good`() = runTest {
        put(folder, DriveBackup.LATEST, "cut off")
        put(folder, "totum-backup-2026-12-23.json", "yesterday's good one")
        put(folder, "totum-backup-2026-12-24.json", "today's good one")
        prompt.restore(folderPlace) as LaunchStep.RestoreFailed

        assertEquals(LaunchStep.Finished, prompt.startFresh(folderPlace))
        repeat(10) {
            day = day.plusDays(1)
            assertTrue(drive.backUpNow("another day"))
        }

        assertEquals("cut off", folder.text("totum-backup-kept-2026-12-24-latest.json"))
        assertEquals("yesterday's good one", folder.text("totum-backup-kept-2026-12-23.json"))
        assertEquals("today's good one", folder.text("totum-backup-kept-2026-12-24.json"))
        assertTrue(folder.text(DriveBackup.LATEST), "nearly empty one" in folder.text(DriveBackup.LATEST))
        assertEquals("three kept, the latest and seven dailies", 11, folder.names().size)
    }

    @Test
    fun `starting fresh keeps what is there even in a folder this phone used before`() = runTest {
        drive.chose(folderPlace)
        assertTrue(drive.backUpNow("a change"))
        drive.turnOff()
        put(folder, DriveBackup.LATEST, "cut off")
        prompt.restore(folderPlace) as LaunchStep.RestoreFailed

        assertEquals(LaunchStep.Finished, prompt.startFresh(folderPlace))

        assertEquals("cut off", folder.text("totum-backup-kept-2026-12-24-latest.json"))
    }

    @Test
    fun `a file restored from Settings is this phone's own from then on`() = runTest {
        put(file, DriveBackup.LATEST, goodText())
        file.readFails = IOException("no network")
        drive.chose(filePlace)
        assertFalse(drive.backUpNow("location chosen in Settings"))
        file.readFails = null

        val (copy, from) = drive.copies().usable.single()
        assertTrue(drive.restore(copy, from) is RestoreResult.Restored)

        assertTrue(drive.backUpNow("a change after the restore"))
    }

    @Test
    fun `a folder whose latest was restored from Settings needs no kept copies, an older day's does`() = runTest {
        val good = goodText()
        listOf(DriveBackup.LATEST to 0, "totum-backup-2026-12-23.json" to 2).forEach { (restored, kept) ->
            val shared = Drive(temp.newFolder(), single = false)
            put(shared, DriveBackup.LATEST, good, modifiedAtMs = 2_000)
            put(shared, "totum-backup-2026-12-23.json", good)
            val phoneInUse = DriveBackup(service, InMemoryBackupLocationStore(), { shared }, phone, today = { day })
            phoneInUse.chose(folderPlace)

            val (copy, from) = phoneInUse.copies().usable.single { it.first.name == restored }
            assertTrue(phoneInUse.restore(copy, from) is RestoreResult.Restored)
            assertTrue(phoneInUse.backUpNow("a change after the restore"))

            assertEquals(restored, kept, shared.names().count { it.startsWith("totum-backup-kept-") })
        }
    }

    @Test
    fun `a kept backup is offered in Settings, after the current ones`() = runTest {
        put(folder, DriveBackup.LATEST, goodText(), modifiedAtMs = 9_000_000_000_000)
        prompt.startFresh(folderPlace)

        val offered = drive.copies().usable.map { it.first.name }

        assertEquals("totum-backup-kept-2026-12-24-latest.json", offered.last())
        assertEquals(3, offered.size)
    }

    @Test
    fun `when the old backup cannot be kept nothing is written, now or later`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)
        folder.keepFails = IOException("no network")

        val step = prompt.startFresh(folderPlace)
        assertTrue("the person is told: $step", step is LaunchStep.BackupFailed)
        drive.backUpNow("a change")

        assertEquals(emptyList<String>(), folder.writes)
        assertEquals(good, folder.text(DriveBackup.LATEST))
        assertTrue(drive.status.value is DriveBackupStatus.Failed)

        folder.keepFails = null
        assertTrue(drive.backUpNow("a change with the network back"))
        assertEquals(good, folder.text("totum-backup-kept-2026-12-24-latest.json"))
    }

    @Test
    fun `a kept name already in use is never written over`() = runTest {
        put(folder, "totum-backup-kept-2026-12-24-latest.json", "kept this morning")
        put(folder, DriveBackup.LATEST, "found this evening")

        prompt.startFresh(folderPlace)

        assertEquals("kept this morning", folder.text("totum-backup-kept-2026-12-24-latest.json"))
        assertEquals("found this evening", folder.text("totum-backup-kept-2026-12-24-latest-2.json"))
    }

    @Test
    fun `one file that holds a backup is refused, and another place is asked for`() = runTest {
        val good = goodText()
        put(file, DriveBackup.LATEST, good)
        file.readFails = IOException("no network")

        val step = prompt.startFresh(filePlace)

        assertTrue(step is LaunchStep.NeedsAnotherPlace)
        file.readFails = null
        nothingChanged(file, good)
    }

    @Test
    fun `choosing in Settings a file that holds another backup is refused too`() = runTest {
        val good = goodText()
        put(file, DriveBackup.LATEST, good)

        drive.chose(filePlace)
        val end = drive.backUpEnd("location chosen in Settings")

        assertEquals(OperationEnd.Failed("a folder on Google Drive already holds a backup"), end)
        assertTrue(drive.status.value is DriveBackupStatus.Refused)
        nothingChanged(file, good)
    }

    @Test
    fun `choosing in Settings a folder another phone uses keeps what was there`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)

        drive.chose(folderPlace)
        assertTrue(drive.backUpNow("location chosen in Settings"))

        assertEquals(good, folder.text("totum-backup-kept-2026-12-24-latest.json"))
    }

    @Test
    fun `a new, empty file is used, and turning backups off and on again does not lose it`() = runTest {
        put(file, DriveBackup.LATEST, "")
        drive.chose(filePlace)
        assertTrue(drive.backUpNow("location chosen in Settings"))

        drive.turnOff()
        drive.chose(filePlace)

        assertTrue(drive.backUpNow("chosen again"))
    }

    @Test
    fun `a phone already backing up before this rule carries on as it was`() = runTest {
        put(file, DriveBackup.LATEST, goodText())
        val already = DriveBackup(service, InMemoryBackupLocationStore(filePlace), { file }, phone, today = { day })

        assertTrue(already.backUpNow("a change"))
    }

    @Test
    fun `cancelling a restore is not a failure and sets nothing up`() = runTest {
        val good = goodText()
        put(folder, DriveBackup.LATEST, good)
        val reached = CompletableDeferred<Unit>()
        val slow = object : BackupFolder by folder {
            override suspend fun listWhole(): List<BackupCopy> {
                reached.complete(Unit)
                return CompletableDeferred<List<BackupCopy>>().await()
            }
        }
        val waiting = LaunchBackup(DriveBackup(service, locations, { slow }, phone), Operations(), "", "")
        var step: LaunchStep? = null
        val job = launch { step = waiting.restore(folderPlace) }
        reached.await()

        job.cancelAndJoin()

        assertNull(step)
        nothingChanged(folder, good)
    }
}
