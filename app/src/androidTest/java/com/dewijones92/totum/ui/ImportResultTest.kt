package com.dewijones92.totum.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.importexport.ImportSummary
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.importexport.ImportExportViewModel
import com.dewijones92.totum.ui.importexport.ImportResult
import org.junit.Rule
import org.junit.Test

class ImportResultTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun aStoppedImportSaysWhatWasAlreadyAdded() {
        val summary = ImportSummary(podcastsAdded = 12, channelsAdded = 3)
        compose.setContent {
            TotumTheme { Surface { ImportResult(ImportExportViewModel.State.Imported(summary, stopped = true)) } }
        }

        val stopped = context.getString(R.string.import_export_result_stopped)
        val added = context.getString(R.string.import_export_result_added, 12, 3)
        compose.onNodeWithText("$stopped\n$added").assertIsDisplayed()
        TestShots.take("import-stopped-part-way")
    }
}
