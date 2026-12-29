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

/**
 * The time picker's typed fields, hours and then minutes. A button stands over the one not being typed in.
 *
 * Each step ends when the keyboard has come or gone and the page stands still, so whatever is tapped next is hit.
 */
internal class TypedTime(private val compose: ComposeTestRule, private val keyboard: KeyboardOnTheScreen) {

    private val inTheFields = hasAnyAncestor(hasTestTag("time-input"))
    private val hours get() = compose.onAllNodes(hasSetTextAction() and inTheFields)[0]
    private val minutes get() = compose.onAllNodes(hasSetTextAction() and inTheFields)[1]

    fun typeInstead() {
        switch()
        keyboard.waitUntilUp(compose)
    }

    fun backToTheDial() {
        switch()
        keyboard.waitUntilGone(compose)
    }

    fun typeHours(number: String) = hours.typeInto(number)

    fun typeMinutes(number: String) = minutes.typeInto(number)

    fun otherField() {
        compose.onNode(isSelectable() and inTheFields).performClick()
        keyboard.waitUntilUp(compose)
    }

    /** OK in the dialog, which takes the keyboard with it. */
    fun take() {
        compose.onNodeWithTag("time-picker-ok").performClick()
        keyboard.waitUntilGone(compose)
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
    }

    private fun SemanticsNodeInteraction.typeInto(number: String) {
        performTextReplacement(number)
        keyboard.waitUntilUp(compose)
    }
}
