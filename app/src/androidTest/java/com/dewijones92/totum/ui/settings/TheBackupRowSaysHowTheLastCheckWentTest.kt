package com.dewijones92.totum.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.drive.BackupLocation
import com.dewijones92.totum.backup.drive.DriveBackup
import com.dewijones92.totum.backup.drive.InMemoryBackupLocationStore
import com.dewijones92.totum.backup.drive.LocalBackupFolder
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.jobs.BackupCheckWorker
import com.dewijones92.totum.jobs.InMemoryLastRunStore
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalNow
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class TheBackupRowSaysHowTheLastCheckWentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val now = Instant.parse("2026-12-01T12:00:00Z")
    private var clock = now.toEpochMilli()
    private val runs = LastRuns(InMemoryLastRunStore()) { clock }

    private val folder = LocalBackupFolder(
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "backup-row-check-test"),
    )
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

    private fun daysAgo(days: Long, record: LastRuns.() -> Unit) {
        clock = now.toEpochMilli() - days * MS_PER_DAY
        runs.record()
    }

    private fun showTheRow() {
        val drive = DriveBackup(
            service,
            InMemoryBackupLocationStore(BackupLocation(ON_DRIVE, isFolder = false)),
            open = { folder },
            phoneCopies = folder,
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalNow provides now) { TotumTheme { DriveBackupRow(drive, lastRuns = runs) } }
        }
    }

    @Test
    fun aGoodCheckSaysWhenItWas() {
        daysAgo(2) { succeeded(BackupCheckWorker.JOB_NAME) }
        showTheRow()

        composeTestRule.onNodeWithText("✅ Backup checked 2 days ago").assertExists()
    }

    @Test
    fun aFailedCheckSaysWhyAndWhenTheLastGoodOneWas() {
        daysAgo(8) { succeeded(BackupCheckWorker.JOB_NAME) }
        daysAgo(1) { failed(BackupCheckWorker.JOB_NAME, "the file is empty") }
        showTheRow()

        composeTestRule
            .onNodeWithText("❌ Backup could not be read: the file is empty (last good check 8 days ago)")
            .assertExists()
    }

    @Test
    fun aCheckThatHasNeverWorkedClaimsNoGoodOne() {
        daysAgo(1) { failed(BackupCheckWorker.JOB_NAME, "the file is empty") }
        showTheRow()

        composeTestRule.onNodeWithText("❌ Backup could not be read: the file is empty").assertExists()
    }

    @Test
    fun aBackupNeverCheckedClaimsNothing() {
        showTheRow()

        composeTestRule.onNodeWithText("Backup checked", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("could not be read", substring = true).assertDoesNotExist()
    }

    private companion object {
        const val ON_DRIVE = "content://com.google.android.apps.docs.storage/document/x"
        const val MS_PER_DAY = 86_400_000L
    }
}
