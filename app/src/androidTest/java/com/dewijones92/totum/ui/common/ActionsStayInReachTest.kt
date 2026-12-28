package com.dewijones92.totum.ui.common

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** ADR 326, one contract for every page: deep in a long list, a small scroll up brings back what acts on all of it. */
@RunWith(Parameterized::class)
class ActionsStayInReachTest(private val name: String, private val largest: Boolean) {

    @get:Rule
    val compose = createComposeRule()

    private val screen = LongListOnScreen(compose)
    private val page = PagesWithListActions.make(name)
    private val shot = "actions-in-reach-$name" + if (largest) "-largest-letters" else ""

    private fun actions() = compose.onNodeWithTag(page.actions)

    private fun show() {
        compose.setContent {
            OnThisScreen {
                TotumTheme {
                    WithHeadersThatSlide {
                        ProvidePlayStates(page.container, onOpenSource = {}) { page.content(page.container) }
                    }
                }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(page.actions).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        page.makeLong(compose, screen::list)
    }

    @Test
    fun aSmallScrollUpBringsTheActionsOfTheWholeListBack() {
        show()
        if (!largest) actions().assertIsDisplayed()

        screen.swipeToRow(DEEP)
        assertTrue("$name is deep in its list, at row ${screen.firstRow()}", screen.firstRow() >= DEEP)
        actions().assertIsNotDisplayed()

        val room = screen.list().fetchSemanticsNode().size.height
        val taken = actions().fetchSemanticsNode().size.height
        val held = !leavesNoRoom(taken, room)
        Log.i("dewidebug", "actions-in-reach $name largest=$largest: $taken px in a list of $room px, held=$held")
        assertTrue("on an ordinary screen the actions leave room for rows: $taken of $room px", held || largest)

        val most = if (largest) MOST_SCROLLS_LARGEST else MOST_SCROLLS
        var scrolls = 0
        while (held && !screen.theWholeOf(page.actions) && scrolls < most) {
            screen.scrollUpALittle()
            scrolls++
        }
        TestShots.take(shot)
        assertTrue("$name is still deep in its list, at row ${screen.firstRow()}", screen.firstRow() >= STILL_DEEP)
        if (held) {
            assertTrue("the actions of $name are whole after $scrolls small scroll(s)", screen.theWholeOf(page.actions))
        }

        repeat(most) { screen.swipeOn() }
        actions().assertIsNotDisplayed()
    }

    @Composable
    private fun OnThisScreen(content: @Composable () -> Unit) =
        if (largest) OnASmallScreenWithLargeLetters(content) else content()

    companion object {
        private const val DEEP = 20
        private const val STILL_DEEP = 4
        private const val MOST_SCROLLS = 3
        private const val MOST_SCROLLS_LARGEST = 8
        private const val WAIT_MS = 15_000L

        /** The episode picker is a dialog, which has a window of its own that the small screen does not reach. */
        @JvmStatic
        @Parameterized.Parameters(name = "{0} largest={1}")
        fun every() = PagesWithListActions.names.map { arrayOf<Any>(it, false) } +
            (PagesWithListActions.names - PagesWithListActions.EPISODE_PICKER).map { arrayOf<Any>(it, true) }
    }
}
