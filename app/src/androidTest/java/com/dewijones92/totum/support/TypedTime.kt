package com.dewijones92.totum.support

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement

/** The time picker's typed fields, hours and then minutes. A button stands over the one not being typed in. */
internal class TypedTime(private val compose: ComposeTestRule) {

    private val inTheFields = hasAnyAncestor(hasTestTag("time-input"))
    private val hours get() = compose.onAllNodes(hasSetTextAction() and inTheFields)[0]
    private val minutes get() = compose.onAllNodes(hasSetTextAction() and inTheFields)[1]

    fun typeInstead() = switch()

    fun backToTheDial() = switch()

    fun typeHours(number: String) = hours.typeInto(number)

    fun typeMinutes(number: String) = minutes.typeInto(number)

    fun otherField() {
        compose.onNode(isSelectable() and inTheFields).performClick()
        compose.waitForIdle()
    }

    fun assertTheHoursSay(number: String) {
        hours.assertTextContains(number)
    }

    fun assertTheDialSays(number: String) {
        val onTheDial = hasAnyAncestor(hasTestTag("time-picker"))
        compose.onNode(hasText(number) and onTheDial, useUnmergedTree = true).assertExists()
    }

    private fun switch() {
        val mode = compose.onNodeWithTag("time-picker-mode")
        runCatching { mode.performScrollTo() }
        mode.performClick()
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.typeInto(number: String) {
        performTextReplacement(number)
        compose.waitForIdle()
    }
}
