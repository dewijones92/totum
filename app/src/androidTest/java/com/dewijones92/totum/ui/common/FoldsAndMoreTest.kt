package com.dewijones92.totum.ui.common

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.openMore
import com.dewijones92.totum.ui.pickInMore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FoldsAndMoreTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val picked = mutableListOf<String>()

    @Before
    @After
    fun leaveNothingBehind() {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun folds() = Folds(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun item(name: String, choices: List<MoreItem> = emptyList(), whyNot: String? = null) =
        MoreItem(name, Icons.Filled.Shuffle, tag = name, choices = choices, whyNot = whyNot) { picked += name }

    private fun showMore(vararg items: MoreItem) {
        compose.setContent { TotumTheme { MoreAction(items.toList()) } }
        compose.waitForIdle()
    }

    @Test
    fun everyFoldStartsClosedAndStaysAsItWasLeft() {
        assertEquals(emptySet<Fold>(), folds().open.value)

        folds().set(Fold.MODES, true)
        folds().set(Fold.UPDATE, true)
        folds().set(Fold.UPDATE, false)

        assertEquals(setOf(Fold.MODES), folds().open.value)
    }

    @Test
    fun aScreenReaderCanOpenAndCloseAFold() {
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalFolds provides folds()) {
                    FoldAway(Fold.MODES, line = { Text("The line", it) }) { Text("The rest") }
                }
            }
        }
        val line = compose.onNodeWithTag(foldTag(Fold.MODES))
        compose.onNodeWithText("The rest").assertDoesNotExist()

        line.performSemanticsAction(SemanticsActions.Expand)
        compose.onNodeWithText("The rest").assertIsDisplayed()

        line.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
        line.performSemanticsAction(SemanticsActions.Collapse)
        compose.onNodeWithText("The rest").assertDoesNotExist()
    }

    @Test
    fun oneActionHasItsOwnIconAndNoMenu() {
        showMore(item("only"))

        compose.onNodeWithTag(MORE_ACTION_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("only").performClick()
        assertEquals(listOf("only"), picked)
    }

    @Test
    fun severalActionsAreOneTapAwayWithTheirNamesAndTheMenuGoesOncePicked() {
        showMore(item("one"), item("two"))
        compose.onNodeWithText("two").assertDoesNotExist()

        compose.pickInMore("two")

        assertEquals(listOf("two"), picked)
        compose.onNodeWithText("one").assertDoesNotExist()
    }

    @Test
    fun anActionWithChoicesShowsThemInTheSameMenuAndStartsAfreshNextTime() {
        showMore(item("one"), item("send", choices = listOf(item("to a"), item("to b"))))

        compose.pickInMore("send")
        compose.onNodeWithText("one").assertDoesNotExist()
        compose.onNodeWithText("to b").performClick()
        compose.waitForIdle()
        assertEquals(listOf("to b"), picked)

        compose.openMore()
        compose.onNodeWithText("one").assertIsDisplayed()
    }

    @Test
    fun anActionThatCannotBeDoneNowSaysWhy() {
        showMore(item("one"), item("two", whyNot = "Nothing to do it to"))

        compose.openMore()

        compose.onNodeWithTag("two").assertIsNotEnabled()
        compose.onNodeWithText("Nothing to do it to", substring = true).assertIsDisplayed()
    }

    private companion object {
        const val PREFS = "folds-test"
    }
}
