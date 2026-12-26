package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The five names of the tab bar: whole, on one line and of one size, at every width and size of letters. */
class TheTabNamesStayWholeTest {

    @get:Rule
    val compose = createComposeRule()

    private var width by mutableStateOf(NARROW)
    private var letters by mutableStateOf(1f)
    private var selected by mutableStateOf(TopLevelDestination.Videos)

    @Composable
    private fun TheDock() {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, letters)) {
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
                        modifier = Modifier.requiredWidth(width),
                    )
                }
            }
        }
    }

    private fun shownAt(width: Dp, letters: Float): List<TextLayoutResult> {
        compose.runOnIdle {
            this.width = width
            this.letters = letters
        }
        compose.waitForIdle()
        return NAMES.map { name ->
            val layouts = mutableListOf<TextLayoutResult>()
            val node = compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            layouts.single()
        }
    }

    private val TextLayoutResult.lettersInDp: Float
        get() = with(layoutInput.density) { layoutInput.style.fontSize.toPx().toDp().value }

    @Test
    fun everyNameIsWholeOnOneLineAndAllHaveTheSameSizeAtEveryWidthAndEverySizeOfLetters() {
        compose.setContent { TheDock() }

        for (width in listOf(THIRD_OF_A_PHONE, NARROW, ORDINARY, WIDE, TABLET)) {
            for (letters in listOf(SMALLEST, 1f, 1.3f, 1.5f, LARGEST)) {
                val names = shownAt(width, letters)
                val at = "$width with letters $letters"
                names.forEach {
                    assertEquals("$at: lines of ${it.layoutInput.text}", 1, it.lineCount)
                    assertFalse("$at: ${it.layoutInput.text} is cut", it.hasVisualOverflow)
                }
                assertEquals("$at: one size for all", 1, names.map { it.lettersInDp }.distinct().size)
                val size = names.first().lettersInDp
                if (width >= NARROW && letters >= 1f) assertTrue("$at: $size dp", size >= ORDINARY_LETTERS)
            }
        }
    }

    @Test
    fun theNamesGrowWithTheLettersAsFarAsThereIsRoom() {
        compose.setContent { TheDock() }

        val asked = shownAt(TABLET, LARGEST).first().lettersInDp
        val between = shownAt(WIDE, LARGEST).first().lettersInDp

        assertTrue("a tablet has room for all that was asked for: $asked", asked > ORDINARY_LETTERS * 1.5f)
        assertTrue("a phone for some of it: $between", between > ORDINARY_LETTERS && between < asked)
        assertEquals("nothing changes at the ordinary size", ORDINARY_LETTERS, shownAt(NARROW, 1f).first().lettersInDp)
    }

    @Test
    fun aLongPressShowsTheNameLargeAndChoosesNothing() {
        letters = LARGEST
        compose.setContent { TheDock() }
        compose.waitForIdle()
        TestShots.take("tab-names-narrow-largest-letters")

        compose.onNodeWithText("Library").performTouchInput { down(center) }

        val large = hasText("Library") and hasAnyAncestor(isPopup())
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(large).fetchSemanticsNodes().isNotEmpty() }
        TestShots.take("tab-name-held-largest-letters")
        compose.onNodeWithText("Videos").performTouchInput { up() }
        compose.onNodeWithText("Videos").assertIsSelected()
    }

    private companion object {
        val NAMES = listOf("Videos", "Podcasts", "Music", "Queue", "Library")
        val THIRD_OF_A_PHONE = 280.dp
        val NARROW = 320.dp
        val ORDINARY = 360.dp
        val WIDE = 411.dp
        val TABLET = 800.dp
        const val SMALLEST = 0.85f
        const val LARGEST = 2f
        const val ORDINARY_LETTERS = 12f
        const val WAIT_MS = 5_000L
    }
}
