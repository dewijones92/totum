package com.dewijones92.totum.parts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.library.KIDS_CORNER_TILE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import com.dewijones92.totum.ui.library.PARTS_GRID_TAG
import com.dewijones92.totum.ui.library.partTag
import com.dewijones92.totum.ui.report.ReportPlace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EveryPartOpensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val container = FakeAppContainer()

    private val pages = TotumPart.entries.filter { it.opens is PartOpens.Page && container.has(it) }

    @After
    fun nothingIsAskedForAnyMore() {
        PartRequests.movedOn("the test is over")
        PartRequests.consumed()
    }

    private fun show(size: DpSize? = null, letters: Float = 1f) = compose.setContent {
        val shell = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
                TotumTheme(darkTheme = false) { AppShell(container, askForNotifications = {}) }
            }
        }
        if (size == null) shell() else DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size), shell)
    }

    private fun ask(part: TotumPart, way: PartWay): Boolean =
        compose.runOnUiThread { PartDoors(container).open(compose.activity, part, way) }.also { compose.waitForIdle() }

    private fun toTheLibrary() {
        compose.onNode(hasText(compose.activity.getString(R.string.destination_library)) and hasClickAction())
            .performClick()
        compose.waitForIdle()
    }

    private fun toTheGrid() {
        toTheLibrary()
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(PARTS_GRID_TAG))
    }

    @Test
    fun everyPageOfAPartOpensFromItsKeyAndOffersItsIcon() {
        show()
        assertTrue("only ${pages.size} pages are here", pages.size >= MANY)
        pages.forEach { part ->
            assertTrue(part.key, ask(part, PartWay.LINK))
            val itsOwn = if (part == TotumPart.KIDS_CORNER) KIDS_PAGE_TAG else partHomeTag(part)
            compose.waitUntil(LOADS_IN_MS) { compose.onAllNodesWithTag(itsOwn).fetchSemanticsNodes().size == 1 }
        }
    }

    @Test
    fun askOpensFromItsKey() {
        show()
        assertTrue(ask(TotumPart.ASK, PartWay.OWN_ICON))
        compose.onNodeWithTag(partHomeTag(TotumPart.ASK)).assertExists()
    }

    @Test
    fun noPartIsTwiceInTheLibraryAndTheReportButtonStaysFirst() {
        show()
        toTheLibrary()
        val report = hasTestTag(ReportPlace.LIBRARY.tag)
        compose.onNodeWithTag(LIBRARY_LIST_TAG).onChildAt(0).assert(report or hasAnyDescendant(report))
        toTheGrid()
        TotumPart.entries.filter { it.place == PartPlace.GRID }.forEach { part ->
            compose.onAllNodesWithTag(partTag(part)).assertCountEquals(if (container.has(part)) 1 else 0)
        }
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(KIDS_CORNER_TILE_TAG))
        compose.onNodeWithTag(KIDS_CORNER_TILE_TAG).assertExists()
    }

    @Test
    fun aLongPressOffersTheHomeScreen() {
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.STATS)).performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithTag(partHomeTag(TotumPart.STATS)).assertIsDisplayed()
        TestShots.take("parts-long-press")
    }

    @Test
    fun aPageInsideTotumGoesBackToTheLibrary() {
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.STATS)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(PARTS_GRID_TAG).assertCountEquals(0)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(compose.activity.isFinishing)
        compose.onNodeWithTag(LIBRARY_LIST_TAG).assertExists()
    }

    @Test
    fun theKidLockKeepsAPartShutAndALinkNeverLocks() {
        show()
        container.kidLock.lock("a test", LockedOver.GAMES)
        assertFalse(ask(TotumPart.STATS, PartWay.OWN_ICON))
        assertEquals(null, PartRequests.requested.value)
        container.kidLock.unlock("a test")

        compose.runOnUiThread {
            PartDoors(container).open(compose.activity, "kids-corner", PartWay.LINK, lockAsItOpens = true)
        }
        assertFalse(container.kidLock.locked.value)
        compose.runOnUiThread {
            PartDoors(container).open(compose.activity, "kids-corner", PartWay.OWN_ICON, lockAsItOpens = true)
        }
        assertTrue(container.kidLock.locked.value)
        container.kidLock.unlock("a test")
    }

    @Test
    fun theGridOnAPhone() {
        show(PHONE)
        toTheGrid()
        TestShots.take("parts-grid-phone")
    }

    @Test
    fun theGridOnATabletOnItsSide() {
        show(TABLET_SIDEWAYS)
        toTheGrid()
        TestShots.take("parts-grid-tablet-sideways")
    }

    @Test
    fun theGridWithTheLargestLetters() {
        show(PHONE, letters = LARGEST)
        toTheGrid()
        TestShots.take("parts-grid-largest-letters")
    }

    private companion object {
        const val MANY = 10
        const val LOADS_IN_MS = 10_000L
        const val LARGEST = 2f
        val PHONE = DpSize(411.dp, 880.dp)
        val TABLET_SIDEWAYS = DpSize(1280.dp, 800.dp)
    }
}
