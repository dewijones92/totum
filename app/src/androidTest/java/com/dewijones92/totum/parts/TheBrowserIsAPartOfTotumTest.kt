package com.dewijones92.totum.parts

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.browser.BROWSER_TILE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheBrowserIsAPartOfTotumTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val started = mutableListOf<Intent>()
    private val from: Context by lazy {
        object : ContextWrapper(compose.activity) {
            override fun startActivity(intent: Intent) {
                started += intent
            }
        }
    }

    @After
    fun nothingIsAskedForAnyMore() {
        PartRequests.movedOn("the test is over")
        PartRequests.consumed()
    }

    private fun ask(container: FakeAppContainer, way: PartWay) =
        compose.runOnUiThread { PartDoors(container).open(from, TotumPart.BROWSER, way) }

    @Test
    fun anInstalledBrowserOpensInFrontOfTotumByEveryWay() {
        val installed = compose.activity.packageName
        val container = FakeAppContainer(browser = aBrowserCalled(installed))
        PartWay.entries.forEach { way ->
            started.clear()
            assertTrue(way.words, ask(container, way))
            assertEquals(way.words, listOf(installed), started.map { it.component?.packageName })
            assertTrue(way.words, started.single().flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertEquals(way.words, null, PartRequests.requested.value)
        }
        assertTrue("Totum's own page would come up over it", container.leavesTotumsPage(TotumPart.BROWSER))
    }

    @Test
    fun oneThatIsNotInstalledYetLeadsToItsCardAndSaysSo() {
        val container = FakeAppContainer(browser = aBrowserCalled(NOT_INSTALLED))
        assertFalse(container.leavesTotumsPage(TotumPart.BROWSER))
        compose.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        assertTrue(ask(container, PartWay.OWN_ICON))
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.part_browser_get)).assertIsDisplayed()
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(BROWSER_TILE_TAG))
        assertEquals("nothing is started or fetched", emptyList<Intent>(), started)

        compose.onNodeWithTag(BROWSER_TILE_TAG).performTouchInput { longClick() }
        compose.onNodeWithTag(partHomeTag(TotumPart.BROWSER)).assertIsDisplayed()
        TestShots.take("parts-browser-long-press")
    }

    @Test
    fun theKidLockKeepsItShut() {
        val container = FakeAppContainer(browser = aBrowserCalled(compose.activity.packageName))
        container.kidLock.lock("a test", LockedOver.GAMES)
        assertFalse(ask(container, PartWay.OWN_ICON))
        assertEquals(emptyList<Intent>(), started)
        container.kidLock.unlock("a test")
    }

    @Test
    fun aPhoneWithNoBrowserForItsChipHasNoSuchPart() {
        val container = FakeAppContainer()
        assertFalse(ask(container, PartWay.OWN_ICON))
        assertEquals(null, PartRequests.requested.value)
    }

    private companion object {
        const val NOT_INSTALLED = "com.example.not.installed"
    }
}
