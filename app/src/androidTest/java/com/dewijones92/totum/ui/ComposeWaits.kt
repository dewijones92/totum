package com.dewijones92.totum.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule

fun ComposeTestRule.waitForNode(matcher: SemanticsMatcher, timeoutMs: Long) {
    waitUntil(timeoutMs) { runCatching { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
}

/** For something that slides or fades in, such as a message: it exists a moment before it can be tapped. */
fun ComposeTestRule.waitUntilDisplayed(matcher: SemanticsMatcher, timeoutMs: Long) {
    waitUntil(timeoutMs) { runCatching { onNode(matcher).assertIsDisplayed() }.isSuccess }
}
