package com.dewijones92.totum.workapps

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.search.fake.InMemorySearchHistoryStore
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.LocalRecentSearches
import com.dewijones92.totum.ui.common.RECENT_SEARCH_TAG
import com.dewijones92.totum.ui.waitForNode
import org.junit.Rule
import org.junit.Test

class WorkAppsPickerSearchTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val searches = InMemorySearchHistoryStore(listOf("zzz no such app"))

    @Test
    fun aRecentSearchFiltersTheAppsAgain() {
        compose.setContent {
            CompositionLocalProvider(LocalRecentSearches provides { searches }) {
                TotumTheme { AppPickerDialog(chosen = emptySet(), onPick = {}, onDismiss = {}) }
            }
        }
        compose.waitForNode(hasTestTag(RECENT_SEARCH_TAG), WAIT_MS)
        TestShots.take("work-apps-search-box")

        compose.onNodeWithTag(RECENT_SEARCH_TAG).performClick()

        compose.waitForNode(hasText(context.getString(R.string.work_apps_picker_none)), WAIT_MS)
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
