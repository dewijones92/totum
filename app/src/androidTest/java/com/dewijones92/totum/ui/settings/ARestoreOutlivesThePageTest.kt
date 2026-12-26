package com.dewijones92.totum.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.drive.BackupCopy
import com.dewijones92.totum.backup.drive.BackupFolder
import com.dewijones92.totum.backup.drive.BackupLocation
import com.dewijones92.totum.backup.drive.DRIVE_RESTORE_KEY
import com.dewijones92.totum.backup.drive.DriveBackup
import com.dewijones92.totum.backup.drive.InMemoryBackupLocationStore
import com.dewijones92.totum.backup.drive.LocalBackupFolder
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class ARestoreOutlivesThePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gate = CompletableDeferred<Unit>()
    private val onThePhone = LocalBackupFolder(File(context.cacheDir, "restore-outlives-test"))
    private val slow = object : BackupFolder by onThePhone {
        override suspend fun list() = listOf(BackupCopy(COPY, modifiedAtMs = 0))
        override suspend fun read(name: String): String? {
            gate.await()
            return null
        }
    }
    private val service = BackupService(
        subscriptions = InMemorySubscriptionStore(),
        playlists = InMemoryLocalPlaylistStore(),
        queueStore = InMemoryQueueStore(),
        progress = InMemoryPlaybackProgressStore(),
        settings = object : BackupService.BackupSettings {
            override fun export() = emptyMap<String, String>()
            override fun restore(values: Map<String, String>) = Unit
        },
        appVersion = "test",
    )
    private val place = BackupLocation("content://com.google.android.apps.docs.storage/tree/a", isFolder = true)

    @Test
    fun aRestoreGoesOnAfterThePageIsLeftAndSaysHowItEnded() {
        val drive = DriveBackup(
            service,
            InMemoryBackupLocationStore(place),
            open = { slow },
            phoneCopies = onThePhone,
        )
        val container = FakeAppContainer()
        val told = mutableListOf<String>()
        var onPage by mutableStateOf(true)
        compose.setContent {
            TotumTheme {
                if (onPage) {
                    DriveBackupRow(
                        drive,
                        container.operations,
                        outlivesThePage = container.applicationScope,
                        tell = { told += it.words },
                    )
                }
            }
        }

        compose.onNodeWithText(context.getString(R.string.drive_backup_restore)).performClick()
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText(COPY, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(COPY, substring = true).performClick()
        compose.waitUntil(WAIT_MS) { container.operations.isRunning(DRIVE_RESTORE_KEY) }
        onPage = false
        compose.waitForIdle()
        assertTrue("half a restore is worse than none", container.operations.isRunning(DRIVE_RESTORE_KEY))

        gate.complete(Unit)

        compose.waitUntil(WAIT_MS) { told.isNotEmpty() }
        assertEquals(
            listOf(context.getString(R.string.drive_backup_restore_failed_why, "$COPY is empty or missing")),
            told,
        )
    }

    private companion object {
        const val COPY = "totum-backup-latest.json"
        const val WAIT_MS = 10_000L
    }
}
