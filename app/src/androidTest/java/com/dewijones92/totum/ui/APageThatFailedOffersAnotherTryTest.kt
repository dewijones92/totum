package com.dewijones92.totum.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LoadMoreOnScrollToEnd
import com.dewijones92.totum.ui.common.nextPageFooter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class APageThatFailedOffersAnotherTryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var shown by mutableIntStateOf(3)
    private var failed by mutableStateOf(false)
    private var asked = 0

    @Test
    fun theFailedPageIsAskedForAgainOnlyWhenTapped() {
        composeTestRule.setContent {
            TotumTheme(darkTheme = false) {
                Surface {
                    val listState = rememberLazyListState()
                    val ask: () -> Unit = {
                        asked++
                        failed = asked == 1
                        if (!failed) shown++
                    }
                    LoadMoreOnScrollToEnd(listState, enabled = shown == 3, shownCount = shown, loadMore = ask)
                    LazyColumn(state = listState) {
                        items(shown) { index -> Text("row $index") }
                        nextPageFooter(loading = false, failed = failed, onRetry = ask)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals("a failed page is not asked for in a loop", 1, asked)
        composeTestRule.onNodeWithText(context.getString(R.string.next_page_failed)).assertIsDisplayed()
        TestShots.take("next-page-failed")

        composeTestRule.onNodeWithText(context.getString(R.string.list_retry)).performClick()
        composeTestRule.waitForIdle()

        assertEquals(2, asked)
        composeTestRule.onNodeWithText("row 3").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.next_page_failed)).assertDoesNotExist()
    }
}
