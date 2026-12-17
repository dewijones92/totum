package com.dewijones92.totum.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode

private const val SCROLL_TARGET_TIMEOUT_MS = 5_000L

internal fun ComposeTestRule.scrollListTo(
    target: SemanticsMatcher,
    list: SemanticsMatcher = hasScrollToNodeAction(),
    timeoutMs: Long = SCROLL_TARGET_TIMEOUT_MS,
) {
    var last: Throwable? = null
    val scrolled = runCatching {
        waitUntil(timeoutMs) {
            runCatching { onAllNodes(list).onFirst().performScrollToNode(target) }
                .onFailure { last = it }
                .isSuccess
        }
    }
    if (scrolled.isFailure) {
        throw AssertionError("list never scrolled to the node within ${timeoutMs}ms: ${last?.message}", last)
    }
}

internal fun ComposeTestRule.scrollListToTopUntil(
    shown: SemanticsMatcher,
    list: SemanticsMatcher = hasScrollToIndexAction(),
    timeoutMs: Long = SCROLL_TARGET_TIMEOUT_MS,
) {
    var last: Throwable? = null
    val scrolled = runCatching {
        waitUntil(timeoutMs) {
            runCatching {
                onAllNodes(list).onFirst().performScrollToIndex(0)
                onAllNodes(shown).fetchSemanticsNodes().isNotEmpty()
            }.onFailure { last = it }.getOrDefault(false)
        }
    }
    if (scrolled.isFailure) {
        throw AssertionError(
            "the list's top never showed the node within ${timeoutMs}ms" + (last?.let { ": ${it.message}" } ?: ""),
            last,
        )
    }
}

internal fun ComposeTestRule.scrollListToText(
    text: String,
    list: SemanticsMatcher = hasScrollToNodeAction(),
    timeoutMs: Long = SCROLL_TARGET_TIMEOUT_MS,
) {
    scrollListTo(hasText(text), list, timeoutMs)
}
