package com.dewijones92.totum.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.ui.common.MORE_ACTION_TAG

/** Opens "More" in the title row, when there is one. A lone action has its own icon there instead. */
internal fun ComposeTestRule.openMore() {
    if (onAllNodesWithTag(MORE_ACTION_TAG).fetchSemanticsNodes().isEmpty()) return
    onNodeWithTag(MORE_ACTION_TAG).performClick()
    waitForIdle()
}

/** Picks what is tagged [tag] from "More" in the title row. */
internal fun ComposeTestRule.pickInMore(tag: String) {
    val inAMenu = onAllNodesWithTag(MORE_ACTION_TAG).fetchSemanticsNodes().isNotEmpty()
    openMore()
    val item = onNodeWithTag(tag)
    if (inAMenu) item.performScrollTo()
    item.performClick()
    waitForIdle()
}
