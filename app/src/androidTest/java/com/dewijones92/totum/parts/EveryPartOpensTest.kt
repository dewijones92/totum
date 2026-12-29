package com.dewijones92.totum.parts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.R
import com.dewijones92.totum.SharedLink
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.ask.ASK_SCREEN_TAG
import com.dewijones92.totum.ui.common.FILTER_FIELD_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import com.dewijones92.totum.ui.library.PARTS_GRID_TAG
import com.dewijones92.totum.ui.library.partTag
import com.dewijones92.totum.ui.openMore
import com.dewijones92.totum.ui.report.ReportPlace
import com.dewijones92.totum.ui.settings.SETTINGS_RESULT_TAG
import com.dewijones92.totum.ui.settings.SettingsRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EveryPartOpensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val container = FakeAppContainer(
        channelRepository = object : ChannelRepository {
            override suspend fun fetchChannelVideos(channelUrl: HttpUrl) =
                ChannelVideosResult.Success("UCaaaaaaaaaaaaaaaaaaaaaa", A_CHANNEL, emptyList())
        },
    )

    private val everything = EverythingSetUp(ApplicationProvider.getApplicationContext(), container)
    private var shown: AppContainer = container

    @After
    fun nothingIsAskedForAnyMore() {
        PartRequests.movedOn("the test is over")
        PartRequests.consumed()
        everything.tidy()
    }

    private fun showEverything(size: DpSize? = null) {
        compose.runOnUiThread { container.karaoke.setAddress("https://sing.example/list") }
        shown = everything
        show(size)
    }

    private fun show(size: DpSize? = null, letters: Float = 1f) = compose.setContent {
        val shell = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
                TotumTheme(darkTheme = false) { AppShell(shown, askForNotifications = {}) }
            }
        }
        if (size == null) shell() else DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size), shell)
    }

    private fun ask(part: TotumPart, way: PartWay): Boolean =
        compose.runOnUiThread { PartDoors(shown).open(compose.activity, part, way) }.also { compose.waitForIdle() }

    private fun toTheLibrary() = toTheTab(R.string.destination_library)

    private fun toTheTab(name: Int) {
        compose.onNode(hasText(compose.activity.getString(name)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun toTheGrid() {
        toTheLibrary()
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(PARTS_GRID_TAG))
    }

    @Test
    fun everyPageOfAPartOpensFromItsKeyAndOffersItsIcon() {
        showEverything()
        assertEquals(emptyList<TotumPart>(), TotumPart.entries.filterNot(everything::has))
        val pages = TotumPart.entries.filter { it.opens is PartOpens.Page }
        (pages - TotumPart.KIDS_CORNER).forEach { part ->
            assertTrue(part.key, ask(part, PartWay.LINK))
            waitFor(partHomeTag(part))
        }
        assertTrue(ask(TotumPart.ASK, PartWay.LINK))
        waitFor(partHomeTag(TotumPart.ASK))
        assertTrue(ask(TotumPart.KIDS_CORNER, PartWay.LINK))
        waitFor(KIDS_PAGE_TAG)
        compose.openMore()
        compose.onNodeWithTag(partHomeTag(TotumPart.KIDS_CORNER)).assertIsDisplayed()
        compose.onNodeWithTag(PART_HOME_LOCKED_TAG).assertIsDisplayed()
        TestShots.take("parts-kids-corner-offers")
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(LOADS_IN_MS) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size == 1 }

    @Test
    fun askOpensFromItsKeyAndClosesTheChannelPageThatWouldCoverIt() {
        show()
        compose.runOnUiThread {
            val link = SharedLink.Channel(HttpUrl.of("https://www.youtube.com/@walking"), id = null, name = "@walking")
            container.sharedPages.open(link, unnamed = "a channel")
        }
        compose.waitUntil(LOADS_IN_MS) { compose.onAllNodesWithText(A_CHANNEL).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ask(TotumPart.ASK, PartWay.OWN_ICON))
        compose.waitUntil(LOADS_IN_MS) { compose.onAllNodesWithText(A_CHANNEL).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(partHomeTag(TotumPart.ASK)).assertExists()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertIsDisplayed()
    }

    @Test
    fun accountAskedForOverSettingsShowsAccount() {
        val account = partHomeTag(TotumPart.ACCOUNT)
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.ACCOUNT)).performScrollTo().performClick()
        openSettings()
        compose.onAllNodesWithTag(account).assertCountEquals(0)
        val line = compose.activity.getString(TotumPart.ACCOUNT.line)
        compose.onNodeWithTag(FILTER_FIELD_TAG).performTextInput(compose.activity.resources.nameOf(TotumPart.ACCOUNT))
        compose.onNode(hasTestTag(SETTINGS_RESULT_TAG) and hasText(line)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(account).assertCountEquals(1)

        openSettings()
        assertTrue(ask(TotumPart.ACCOUNT, PartWay.OWN_ICON))
        compose.onAllNodesWithTag(account).assertCountEquals(1)
    }

    @Test
    fun accountAskedForFromAnotherTabIsNotTheSettingsLeftOpenThere() {
        val account = partHomeTag(TotumPart.ACCOUNT)
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.ACCOUNT)).performScrollTo().performClick()
        openSettings()
        toTheTab(R.string.destination_queue)
        compose.onAllNodesWithTag(LIBRARY_LIST_TAG).assertCountEquals(0)
        assertTrue(ask(TotumPart.ACCOUNT, PartWay.OWN_ICON))
        compose.onAllNodesWithTag(account).assertCountEquals(1)
    }

    @Test
    fun theSettingsSearchFindsKaraokeAsSoonAsItIsOn() {
        val line = hasTestTag(SETTINGS_RESULT_TAG) and hasText(compose.activity.getString(TotumPart.KARAOKE.line))
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.ACCOUNT)).performScrollTo().performClick()
        openSettings()
        val name = compose.activity.resources.nameOf(TotumPart.KARAOKE)
        compose.onNodeWithTag(FILTER_FIELD_TAG).performTextInput(name)
        compose.onAllNodes(line).assertCountEquals(0)
        compose.runOnUiThread { container.karaoke.setAddress("https://sing.example/list") }
        compose.waitForIdle()
        compose.onAllNodes(line).assertCountEquals(1)
    }

    @Test
    fun backClosesOnePageOfSettingsAtATime() {
        val account = partHomeTag(TotumPart.ACCOUNT)
        show()
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.ACCOUNT)).performScrollTo().performClick()
        openSettings()
        val row = compose.activity.getString(SettingsRow.BEDTIME.label)
        compose.onNodeWithTag(FILTER_FIELD_TAG).performTextInput(compose.activity.resources.nameOf(TotumPart.BEDTIME))
        compose.onNode(hasTestTag(SETTINGS_RESULT_TAG) and hasText(row)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(FILTER_FIELD_TAG).assertCountEquals(0)

        back()
        compose.onNodeWithTag(FILTER_FIELD_TAG).assertExists()
        compose.onAllNodesWithTag(account).assertCountEquals(0)
        back()
        compose.onAllNodesWithTag(account).assertCountEquals(1)
        back()
        compose.onNodeWithTag(LIBRARY_LIST_TAG).assertExists()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun openSettings() {
        compose.onNode(hasText(compose.activity.getString(R.string.settings)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(FILTER_FIELD_TAG).assertExists()
    }

    @Test
    fun noPartIsTwiceInTheLibraryAndTheReportButtonStaysFirst() {
        showEverything(SO_TALL_THAT_ALL_OF_IT_IS_SHOWN)
        toTheLibrary()
        val report = hasTestTag(ReportPlace.LIBRARY.tag)
        compose.onNodeWithTag(LIBRARY_LIST_TAG).onChildAt(0).assert(report or hasAnyDescendant(report))
        TotumPart.entries.forEach { part -> compose.onAllNodes(aWayInto(part)).assertCountEquals(1) }
        TestShots.take("parts-everything-set-up")
    }

    @Test
    fun aPartThatIsNotSetUpIsNotInTheLibrary() {
        val notHere = TotumPart.entries.filterNot(container::has)
        assertTrue("$notHere", TotumPart.KARAOKE in notHere && TotumPart.TREAT in notHere)
        show(SO_TALL_THAT_ALL_OF_IT_IS_SHOWN)
        toTheLibrary()
        compose.onAllNodes(aWayInto(TotumPart.STATS)).assertCountEquals(1)
        notHere.forEach { part -> compose.onAllNodes(aWayInto(part)).assertCountEquals(0) }
    }

    private fun aWayInto(part: TotumPart): SemanticsMatcher {
        val name = compose.activity.resources.nameOf(part)
        val isNamed = SemanticsMatcher("is named $name") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                .any { words -> words.text.dropWhile { !it.isLetterOrDigit() } == name }
        }
        return isNamed and hasClickAction() and hasAnyAncestor(hasTestTag(LIBRARY_LIST_TAG))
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
        back()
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
    fun theGridOnTheSmallestScreen() {
        show(SMALLEST)
        toTheGrid()
        compose.onNodeWithTag(partTag(TotumPart.STARRED)).performScrollTo()
        TestShots.take("parts-grid-smallest")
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
        const val A_CHANNEL = "The Walking Channel"
        const val LOADS_IN_MS = 10_000L
        const val LARGEST = 2f
        val PHONE = DpSize(411.dp, 880.dp)
        val SO_TALL_THAT_ALL_OF_IT_IS_SHOWN = DpSize(411.dp, 2400.dp)
        val SMALLEST = DpSize(320.dp, 640.dp)
        val TABLET_SIDEWAYS = DpSize(1280.dp, 800.dp)
    }
}
