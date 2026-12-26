package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

/** The phone's own setting is changed here, because what a long press shows is a window of its own and reads that. */
class AHeldTabNameIsShownLargeTest {

    @get:Rule(order = 0)
    val largestLetters = object : ExternalResource() {
        override fun before() = PhoneInHand.letters(LARGEST)
        override fun after() = PhoneInHand.letters(1f)
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var selected by mutableStateOf(TopLevelDestination.Videos)

    private fun SemanticsNodeInteraction.lettersInPx(): Float {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return with(layouts.single().layoutInput) { with(density) { style.fontSize.toPx() } }
    }

    @Test
    fun aLongPressShowsTheNameLargeAndChoosesNothing() {
        compose.setContent {
            TotumTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Dock(
                        state = null,
                        starting = null,
                        selected = selected,
                        onSelect = { selected = it },
                        onTogglePlayPause = {},
                        onExpand = {},
                        onSkipNext = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        TestShots.take("tab-names-narrow-largest-letters")
        val inTheBar = compose.onNodeWithText("Library", useUnmergedTree = true).lettersInPx()

        compose.onNodeWithText("Library").performTouchInput { down(center) }

        val large = hasText("Library") and hasAnyAncestor(isPopup())
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(large).fetchSemanticsNodes().isNotEmpty() }
        TestShots.take("tab-name-held-largest-letters")
        val held = compose.onNode(large).lettersInPx()
        assertTrue("held $held px, in the bar $inTheBar px", held > inTheBar * CLEARLY_LARGER)

        compose.onNodeWithText("Videos").performTouchInput { up() }
        compose.onNodeWithText("Videos").assertIsSelected()
    }

    private companion object {
        const val LARGEST = 2f
        const val CLEARLY_LARGER = 1.5f
        const val WAIT_MS = 5_000L
    }
}
