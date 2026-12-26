package com.dewijones92.totum.kids

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.dewijones92.totum.ui.kids.KIDS_GROUP_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.PageGroup

internal fun ComposeContentTestRule.scrollThePageTo(tag: String) {
    onNodeWithTag(KIDS_PAGE_TAG)
        .performScrollToNode(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag))
}

internal fun ComposeContentTestRule.openThePageAt(group: PageGroup) {
    scrollThePageTo("$KIDS_GROUP_TAG${group.name}")
    onNodeWithTag("$KIDS_GROUP_TAG${group.name}").performClick()
    waitForIdle()
}

internal fun ComposeContentTestRule.touchInACard(card: String, tag: String) {
    scrollThePageTo(card)
    onNodeWithTag(tag).performScrollTo().performClick()
    waitForIdle()
}
