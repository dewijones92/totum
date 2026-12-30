package com.dewijones92.totum.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** A text in which [sentence], a regular expression, is found. */
internal fun says(sentence: String) = SemanticsMatcher("says $sentence") { node ->
    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex(sentence).containsMatchIn(it.text) }
}

/** Scrolls to [sentence] as a person does, and wants every line of it on the screen and none of it cut off. */
internal fun ComposeTestRule.isReadWhole(sentence: String) {
    val node = onNode(says(sentence), useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
    assertEquals("not all of $sentence is on the screen", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
    val laidOut = mutableListOf<TextLayoutResult>()
    val asks = node.config[SemanticsActions.GetTextLayoutResult].action
    assertTrue("$sentence was not laid out", asks?.invoke(laidOut) == true)
    assertFalse("$sentence is cut off", laidOut.single().hasVisualOverflow)
}
