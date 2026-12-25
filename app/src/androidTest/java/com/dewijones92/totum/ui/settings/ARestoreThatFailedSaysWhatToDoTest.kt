package com.dewijones92.totum.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.backup.drive.BackupLocation
import com.dewijones92.totum.backup.drive.LaunchStep
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ARestoreThatFailedSaysWhatToDoTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val pressed = mutableListOf<String>()
    private val folder = BackupLocation("content://com.google.android.apps.docs.storage/tree/a", isFolder = true)

    private fun show(trouble: LaunchStep.Trouble) = composeTestRule.setContent {
        TotumTheme {
            LaunchTroubleDialog(
                trouble = trouble,
                pickers = DriveLocationPickers(
                    folder = { pressed += "folder" },
                    file = { pressed += "new file" },
                    existingFile = { pressed += "existing file" },
                ),
                onTryAgain = { pressed += "again $it" },
                onStartFresh = { pressed += "fresh $it" },
                onNotNow = { pressed += "not now" },
            )
        }
    }

    @Test
    fun itSaysWhyAndOffersEveryWayOut() {
        show(LaunchStep.RestoreFailed(folder, "totum-backup-latest.json could not be opened: no network"))

        composeTestRule.onNodeWithText("could not be opened: no network", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("The backup already there is kept", substring = true).assertExists()
        TestShots.take("backup-restore-failed")
        listOf("🔄 Try again", "Choose another folder", "Choose another backup file", "🌱 Start fresh", "Not now")
            .forEach { composeTestRule.onNodeWithText(it).performClick() }

        assertEquals(listOf("again $folder", "folder", "existing file", "fresh $folder", "not now"), pressed)
    }

    @Test
    fun aFileThatHoldsABackupAsksForAnotherPlace() {
        show(LaunchStep.NeedsAnotherPlace("a file on Google Drive"))

        composeTestRule.onNodeWithText("already a backup in a file on Google Drive", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("🌱 Start fresh").assertDoesNotExist()
        TestShots.take("backup-needs-another-place")
        composeTestRule.onNodeWithText("Use a new Drive file").performClick()

        assertEquals(listOf("new file"), pressed)
    }
}
