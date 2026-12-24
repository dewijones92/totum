package com.dewijones92.totum.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.search.fake.InMemorySearchHistoryStore
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.channel.CHANNEL_SEARCH_TAG
import com.dewijones92.totum.ui.channel.ChannelContent
import com.dewijones92.totum.ui.channel.ChannelViewModel
import com.dewijones92.totum.ui.common.LocalRecentSearches
import com.dewijones92.totum.ui.common.RECENT_SEARCH_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChannelSearchBoxTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val searches = InMemorySearchHistoryStore(listOf("night trains"))
    private var state by mutableStateOf(
        ChannelViewModel.UiState(title = "A channel", tab = ChannelViewModel.Tab.SEARCH),
    )

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalRecentSearches provides { searches }) {
            TotumTheme {
                ChannelContent(
                    state = state,
                    onBack = {},
                    onOpenGroups = {},
                    onToggleSubscribed = {},
                    onSelectTab = {},
                    onSearch = { state = state.copy(searchQuery = it) },
                    onPlay = {},
                    onDownload = {},
                    onDeleteDownload = {},
                    onAddToPlaylist = {},
                    onOpenPlaylist = {},
                    onLoadMore = {},
                    sourceKey = "A",
                )
            }
        }
    }

    @Test
    fun aRecentSearchFillsTheBoxAndTheCrossEmptiesIt() {
        show()
        val clear = context.getString(R.string.filter_clear)
        compose.onAllNodesWithContentDescription(clear).assertCountEquals(0)
        TestShots.take("channel-search-box")

        compose.onNodeWithTag(RECENT_SEARCH_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(CHANNEL_SEARCH_TAG).assertTextContains("night trains")

        compose.onNodeWithContentDescription(clear).performClick()
        compose.waitForIdle()
        assertEquals("", state.searchQuery)
        compose.onNodeWithTag(RECENT_SEARCH_TAG).assertExists()
    }
}
