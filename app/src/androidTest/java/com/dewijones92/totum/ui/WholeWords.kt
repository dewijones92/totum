package com.dewijones92.totum.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertTrue

internal fun ComposeTestRule.assertAllItsWordsShow(tag: String) {
    assertWordsShowWhole(tag, hasAnyAncestor(hasTestTag(tag)))
}

/** Every text that [matches] is drawn with no letter cut off. Returns how many there are. */
internal fun ComposeTestRule.assertWordsShowWhole(what: String, matches: SemanticsMatcher): Int {
    val words = onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and matches,
        useUnmergedTree = true,
    ).fetchSemanticsNodes()
    assertTrue("$what has no words", words.isNotEmpty())
    words.forEach { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        val fits = !layout.didOverflowHeight && widest <= layout.size.width + 1
        assertTrue("$what cuts off \"${layout.layoutInput.text}\": widest line $widest in ${layout.size}", fits)
    }
    return words.size
}
