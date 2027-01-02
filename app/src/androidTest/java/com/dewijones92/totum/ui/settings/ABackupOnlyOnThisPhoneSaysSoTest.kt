package com.dewijones92.totum.ui.settings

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
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Rule
import org.junit.Test
import java.io.File

class ABackupOnlyOnThisPhoneSaysSoTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val folder = LocalBackupFolder(
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "backup-only-here-test"),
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

    private fun backupTo(uri: String, isFolder: Boolean) = DriveBackup(
        service,
        InMemoryBackupLocationStore(BackupLocation(uri, isFolder)),
        open = { folder },
        phoneCopies = folder,
    )

    @Test
    fun aFolderOnThePhoneWarnsAndOffersDrive() {
        val drive = backupTo("content://com.android.externalstorage.documents/tree/primary%3ATotum", isFolder = true)
        composeTestRule.setContent { TotumTheme { DriveBackupRow(drive) } }

        composeTestRule.onNodeWithText(PHONE_PLACE).assertExists()
        composeTestRule.onNodeWithText(WARNING).assertExists()
        composeTestRule.onNodeWithText(PHONE_HINT).assertExists()
        composeTestRule.onNodeWithText(ONE_FILE).assertExists()
        TestShots.take("backup-only-on-this-phone")
    }

    @Test
    fun aFileOnDriveDoesNotWarn() {
        val drive = backupTo("content://com.google.android.apps.docs.storage/document/x", isFolder = false)
        composeTestRule.setContent { TotumTheme { DriveBackupRow(drive) } }

        composeTestRule.onNodeWithText(DRIVE_PLACE).assertExists()
        composeTestRule.onNodeWithText(WARNING).assertDoesNotExist()
        composeTestRule.onNodeWithText(PHONE_HINT).assertDoesNotExist()
        composeTestRule.onNodeWithText(ONE_FILE).assertDoesNotExist()
    }

    private companion object {
        const val DRIVE_PLACE = "☁️ Saving to Google Drive"
        const val PHONE_PLACE = "📱 Saving to This phone"
        const val WARNING = "⚠️ This backup is only on this phone"
        const val PHONE_HINT =
            "ℹ️ Saved on phone storage only — it won't appear in Google Drive " +
                "unless you choose a Drive file or folder."
        const val ONE_FILE = "Use one Drive file"
    }
}
