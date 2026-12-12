package com.dewijones92.totum.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode

internal fun ComposeTestRule.scrollListTo(target: SemanticsMatcher, list: SemanticsMatcher = hasScrollToNodeAction()) {
    onAllNodes(list).onFirst().performScrollToNode(target)
}

internal fun ComposeTestRule.scrollListToText(text: String, list: SemanticsMatcher = hasScrollToNodeAction()) {
    scrollListTo(hasText(text), list)
}
