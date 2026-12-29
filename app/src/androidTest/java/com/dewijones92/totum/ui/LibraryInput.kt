package com.dewijones92.totum.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.ui.library.DOWNLOADS_TILE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG

/** Taps something on the Library page, wherever on the page it is. */
internal fun ComposeTestRule.tapInLibrary(tile: SemanticsMatcher) {
    scrollListTo(tile, list = hasTestTag(LIBRARY_LIST_TAG))
    onNode(tile).performScrollTo().assertIsDisplayed().performClick()
    waitForIdle()
}

/** Opens Downloads from the Library page. */
internal fun ComposeTestRule.openDownloadsInLibrary() = tapInLibrary(hasTestTag(DOWNLOADS_TILE_TAG))
