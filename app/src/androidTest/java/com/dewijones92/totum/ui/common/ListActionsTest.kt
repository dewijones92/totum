package com.dewijones92.totum.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.typeInListFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What `listActions` promises whatever page it is on (ADR 326). [ActionsStayInReachTest] checks the pages. */
class ListActionsTest {

    @get:Rule
    val compose = createComposeRule()

    private val screen = LongListOnScreen(compose)
    private var rowsTapped = 0
    private var buttonTaps = 0

    private fun showAList(slides: Boolean = true, actionsDp: Int = ACTIONS_DP) {
        compose.setContent {
            TotumTheme {
                WithHeadersThatSlide(slides) {
                    val list = rememberLazyListState()
                    val reach = rememberActionsInReach(list)
                    LazyColumn(Modifier.fillMaxSize(), list) {
                        item { Box(Modifier.fillMaxWidth().height(COVER_DP.dp).testTag(COVER)) }
                        listActions(reach) {
                            Box(Modifier.fillMaxWidth().height(actionsDp.dp)) {
                                Text("Play all", Modifier.align(Alignment.CenterStart).clickable { buttonTaps++ })
                            }
                        }
                        items((1..ROWS).toList()) { row ->
                            Text("Row $row", Modifier.fillMaxWidth().height(ROW_DP.dp).clickable { rowsTapped++ })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun deepAndALittleBack() {
        screen.swipeToRow(DEEP)
        assertFalse("the actions went with the list", screen.theWholeOf(LIST_ACTIONS_TAG))
        screen.scrollUpALittle()
        assertTrue("still deep in the list", screen.firstRow() > 2)
    }

    @Test
    fun theActionsComeBackAtTheTopAndWhatStandsAboveThemDoesNot() {
        showAList()
        val atRest = compose.onNodeWithTag(LIST_ACTIONS_TAG).fetchSemanticsNode()
        val coverEnds = screen.top + COVER_DP * compose.density.density
        assertEquals("at rest they are below the cover", coverEnds, atRest.top, 2f)

        deepAndALittleBack()

        assertTrue("the actions are whole", screen.theWholeOf(LIST_ACTIONS_TAG))
        assertEquals("at the top", screen.top, compose.onNodeWithTag(LIST_ACTIONS_TAG).fetchSemanticsNode().top, 2f)
        assertTrue("the cover did not come back", screen.nothingOf(COVER))
    }

    @Test
    fun aTapOnThemWorksAndNeverReachesTheRowUnderThem() {
        showAList()
        deepAndALittleBack()

        compose.onNodeWithTag(LIST_ACTIONS_TAG).performClick()
        compose.onNodeWithText("Play all").performClick()
        compose.waitForIdle()

        assertEquals("rows tapped through the actions", 0, rowsTapped)
        assertEquals(1, buttonTaps)
    }

    @Test
    fun whereHeadersStayFixedTheActionsAreOnlyAnItemOfTheList() {
        showAList(slides = false)
        screen.swipeToRow(DEEP)
        screen.scrollUpALittle()

        compose.onAllNodesWithTag(LIST_ACTIONS_TAG).assertCountEquals(0)
    }

    @Test
    fun actionsThatWouldFillTheListScrollAwayAsTheyAlwaysDid() {
        showAList(actionsDp = TALL_DP)
        deepAndALittleBack()

        assertFalse("the rows are not covered", screen.theWholeOf(LIST_ACTIONS_TAG))
        val actions = compose.onNodeWithTag(LIST_ACTIONS_TAG).fetchSemanticsNode()
        assertEquals("nothing of them shows", 0f, actions.boundsInRoot.height, 2f)
    }

    @Test
    fun theFilterOpensInReachDeepInAPlaylist() {
        val page = PagesWithListActions.make(PagesWithListActions.PLAYLIST)
        compose.setContent {
            TotumTheme {
                WithHeadersThatSlide {
                    ProvidePlayStates(page.container, onOpenSource = {}) { page.content(page.container) }
                }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(page.actions).fetchSemanticsNodes().isNotEmpty() }
        screen.swipeToRow(DEEP)
        screen.scrollUpALittle()

        compose.typeInListFilter("Row 117") { compose.waitForIdle() }

        compose.onNodeWithTag(FILTER_FIELD_TAG).assertIsDisplayed()
    }

    private companion object {
        const val COVER = "cover"
        const val COVER_DP = 200
        const val ACTIONS_DP = 96
        const val TALL_DP = 2_000
        const val ROW_DP = 56
        const val ROWS = 200
        const val DEEP = 12
        const val WAIT_MS = 15_000L
    }
}
