package com.dewijones92.totum.whatsnew

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.WhatsNewLists
import com.dewijones92.totum.data.update.newsListFrom
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.BUILD_INFO_TAG
import com.dewijones92.totum.ui.common.WHATS_NEW_ALL_TAG
import com.dewijones92.totum.ui.common.WHATS_NEW_CARD_TAG
import com.dewijones92.totum.ui.common.WhatsNewCardHost
import com.dewijones92.totum.ui.whatsnew.WHATS_NEW_LIST_TAG
import com.dewijones92.totum.ui.whatsnew.WHATS_NEW_UNNOTICED_TAG
import com.dewijones92.totum.ui.whatsnew.WhatsNewContent
import com.dewijones92.totum.update.LastSeenVersion
import com.dewijones92.totum.update.WhatsNew
import com.dewijones92.totum.update.WhatsNewPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class WhatsNewIsToldInPlainWordsTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val seen = object : LastSeenVersion {
        override var value: String? = "0.1.20"
    }

    private fun afterAnUpdate(): WhatsNew {
        val file = File(compose.activity.cacheDir, "whats-new-${System.nanoTime()}.json")
        val lists = WhatsNewLists(HttpTextFetcher { FetchResult.Success(LIST) }, file)
        val noNotes = ReleaseSource { ReleaseLookup.Unavailable("not asked") }
        val whatsNew = WhatsNew("0.1.30", noNotes, lists, seen, zone = { ZoneOffset.UTC }) { false }
        runBlocking { whatsNew.load() }
        return whatsNew
    }

    private fun show(size: DpSize? = null, letters: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        val screen = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
                TotumTheme(darkTheme = false, content = content)
            }
        }
        when (size) {
            null -> screen()
            else -> DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size), screen)
        }
    }

    private fun showPage(size: DpSize? = null, letters: Float = 1f, trouble: String? = null) = show(size, letters) {
        val changes = checkNotNull(newsListFrom(LIST)).changes
        WhatsNewContent(
            WhatsNewPage(changes, trouble = trouble),
            onBack = {},
            onTryAgain = {},
            zone = ZoneOffset.UTC,
            today = LocalDate.of(2026, 12, 30),
        )
    }

    private fun text(id: Int) = compose.activity.getString(id)

    @Test
    fun theCardSaysHowItIsNowAndATapTellsTheRest() {
        val whatsNew = afterAnUpdate()
        show { WhatsNewCardHost(whatsNew, KidLock()) {} }
        compose.onNodeWithText("✨ A bell for the oven").assertIsDisplayed()
        compose.onNodeWithText(NOW).assertIsDisplayed()
        compose.onAllNodesWithText(BEFORE).assertCountEquals(0)
        TestShots.take("whats-new-card")

        compose.onNodeWithText("✨ A bell for the oven").performClick()
        compose.onNodeWithText(BEFORE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1. Open the kitchen.\n2. Tap the bell.").performScrollTo().assertIsDisplayed()
        TestShots.take("whats-new-card-opened")

        compose.onNodeWithText(text(R.string.whats_new_dismiss)).performClick()
        compose.onAllNodesWithTag(WHATS_NEW_CARD_TAG).assertCountEquals(0)
        assertEquals("0.1.30", seen.value)
    }

    @Test
    fun allChangesOpensThePageAndPutsTheCardAway() {
        val whatsNew = afterAnUpdate()
        var opened = 0
        show { WhatsNewCardHost(whatsNew, KidLock()) { opened++ } }
        compose.onNodeWithTag(WHATS_NEW_ALL_TAG).performClick()
        compose.onAllNodesWithTag(WHATS_NEW_CARD_TAG).assertCountEquals(0)
        assertEquals(1 to "0.1.30", opened to seen.value)
    }

    @Test
    fun theCardAndTheVersionInTheLibraryOpenTheSamePage() {
        val updated = afterAnUpdate()
        val container = object : AppContainer by FakeAppContainer() {
            override val whatsNew = updated
        }
        show { AppShell(container, askForNotifications = {}) }
        compose.onNodeWithTag(WHATS_NEW_ALL_TAG).performClick()
        waitForThePage()
        compose.onNodeWithText("✨ A bell for the oven").assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag(BUILD_INFO_TAG).performClick()
        waitForThePage()
    }

    private fun waitForThePage() =
        compose.waitUntil(LOADS_IN_MS) { compose.onAllNodesWithTag(WHATS_NEW_LIST_TAG).fetchSemanticsNodes().size == 1 }

    @Test
    fun theCardWaitsWhileTheKidLockIsOn() {
        val whatsNew = afterAnUpdate()
        val lock = KidLock().apply { lock("a test") }
        show { WhatsNewCardHost(whatsNew, lock) {} }
        compose.onAllNodesWithTag(WHATS_NEW_CARD_TAG).assertCountEquals(0)
        assertEquals("0.1.20", seen.value)
        lock.unlock("a test")
        compose.waitForIdle()
        compose.onNodeWithTag(WHATS_NEW_CARD_TAG).assertIsDisplayed()
    }

    @Test
    fun thePageIsByDayAndTheUnnoticedOnesOpenAtTheEnd() {
        showPage()
        compose.onNodeWithText(text(R.string.whats_new_today)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.whats_new_yesterday)).assertExists()
        TestShots.take("whats-new-page")
        val list = compose.onNodeWithTag(WHATS_NEW_LIST_TAG)
        list.performScrollToNode(hasTestTag(WHATS_NEW_UNNOTICED_TAG))
        compose.onAllNodesWithText(UNNOTICED).assertCountEquals(0)
        compose.onNodeWithTag(WHATS_NEW_UNNOTICED_TAG).performClick()
        list.performScrollToNode(hasText(UNNOTICED))
        compose.onNodeWithText(UNNOTICED).assertIsDisplayed()
    }

    @Test
    fun offlineThePageSaysThatItIsTheOlderListAndStillShowsIt() {
        showPage(SMALLEST, trouble = "no network")
        compose.onNodeWithText(text(R.string.whats_new_older)).assertIsDisplayed()
        compose.onNodeWithTag(WHATS_NEW_LIST_TAG).performScrollToNode(hasText("✨ A bell for the oven"))
        TestShots.take("whats-new-page-offline")
    }

    @Test
    fun withTheLargestLettersOnTheSmallestScreenNothingIsCutOff() {
        showPage(SMALLEST, letters = 2f)
        compose.onNodeWithText("✨ A bell for the oven").performClick()
        compose.onNodeWithTag(WHATS_NEW_LIST_TAG).performScrollToNode(hasText(NOW))
        TestShots.take("whats-new-page-largest-letters")
    }

    @Test
    fun theCardWithTheLargestLetters() {
        val whatsNew = afterAnUpdate()
        show(letters = 2f) { WhatsNewCardHost(whatsNew, KidLock()) {} }
        compose.onNodeWithTag(WHATS_NEW_ALL_TAG).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.whats_new_dismiss)).assertIsDisplayed()
        TestShots.take("whats-new-card-largest-letters")
    }

    private companion object {
        const val LOADS_IN_MS = 10_000L
        val SMALLEST = DpSize(320.dp, 640.dp)
        const val NOW = "A bell rings when the bread is ready, also when you are in another room."
        const val BEFORE = "You had to look at the clock yourself."
        const val UNNOTICED = "🔧 Tidier notes for the baker"
        const val LIST = """{"format":1,"version":"0.1.30","changes":[
            {"number":9,"in":"0.1.30","merged":"2026-12-30T09:00:00Z","kind":"feat","title":"A bell for the oven",
             "noticeable":true,"now":"$NOW","before":"$BEFORE","why":"So that no loaf is burnt again.",
             "steps":["Open the kitchen.","Tap the bell."],"tryThis":"Set it to one minute and walk away."},
            {"number":8,"in":"0.1.30","merged":"2026-12-30T10:00:00Z","kind":"fix","title":"The scales start at zero",
             "noticeable":true,"now":"The scales show nothing until something lies on them.",
             "before":"They began at two grams.","why":"A recipe needs the right weight.","steps":[]},
            {"number":7,"in":"0.1.28","merged":"2026-12-29T10:00:00Z","kind":"fix","title":"fix(jam): the lid opens",
             "noticeable":true},
            {"number":6,"in":"0.1.27","merged":"2026-12-29T09:00:00Z","kind":"chore",
             "title":"chore: Tidier notes for the baker","noticeable":false}]}"""
    }
}
