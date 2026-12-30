package com.dewijones92.totum.kids

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.TopLayers
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_CHECK_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_LEAVE_OUT_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_START_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.PageGroup
import com.dewijones92.totum.ui.kids.RESTS_AFTER_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class KidsGamesTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    @Test
    fun theChooserShowsTheFourGames() {
        games.show(first = null)
        games.assertBigEnough(count = 4)
        TestShots.take("kids-chooser")
        games.tap(0)
        compose.onNodeWithTag(KIDS_LANGUAGE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(KIDS_HOME_TAG).performClick()
        games.assertBigEnough(count = 4)
    }

    @Test
    fun atNightTheChooserShowsTheSameGames() {
        games.show(first = null, dark = true)
        games.assertBigEnough(count = 4)
        TestShots.take("kids-chooser-night")
    }

    @Test
    fun atNightThePairsShow() {
        val pairs = listOf("bear", "train", "bear", "train").map(games::picture)
        games.show(PairsRound(Language.WELSH, pairs), dark = true)
        games.tap(0)
        TestShots.take("kids-pairs-night")
    }

    @Test
    fun touchingAPictureSaysItsWordAndPutsItAboard() {
        games.show(games.listening)
        games.assertBigEnough(count = 6)
        games.tap(0)
        games.tap(2)
        assertEquals(listOf(listOf(games.clip("dog")), listOf(games.clip("dinosaur"))), games.voice.said)
        TestShots.take("kids-listen")
    }

    @Test
    fun aWrongTapIsAnsweredWithItsWordAndTheOneAskedForAgain() {
        games.show(games.finding)
        games.tap(1)
        assertEquals(listOf(games.clip("dog"), games.clip("train")), games.voice.said.last())
        TestShots.take("kids-find")
        compose.onNodeWithTag(KIDS_AGAIN_TAG).performClick()
        assertEquals(listOf(games.clip("train")), games.voice.said.last())
        games.tap(0)
        assertEquals(listOf(games.clip("train"), games.clip("dinosaur")), games.voice.said.last())
    }

    @Test
    fun countingShowsAndSaysEachNumber() {
        games.show(CountRound(Language.WELSH, "🦕", Words.numbers.take(5)))
        listOf(4, 0, 2).forEach(games::tap)
        assertEquals(listOf("one", "two", "three").map { listOf(games.clip(it)) }, games.voice.said)
        TestShots.take("kids-count")
    }

    @Test
    fun countingToTenStillHasBigEnoughCards() {
        games.show(CountRound(Language.WELSH, "🦆", Words.numbers), heightDp = 640)
        games.assertBigEnough(count = 10)
    }

    @Test
    fun pairsTurnOverAndStay() {
        games.show(PairsRound(Language.WELSH, listOf("dog", "train", "dog", "train").map(games::picture)))
        games.tap(0)
        games.tap(2)
        games.tap(1)
        TestShots.take("kids-pairs")
        games.tap(3)
        compose.waitUntil(KidsGamesShown.ROUND_ENDS_MS) { games.cards().size == Game.entries.size }
    }

    @Test
    fun aFinishedRoundRollsAwayToTheChooser() {
        compose.mainClock.autoAdvance = false
        games.show(games.finding.copy(questions = games.finding.questions.take(1)))
        compose.mainClock.advanceTimeByFrame()
        games.tap(0)
        compose.mainClock.advanceTimeBy(1_000)
        TestShots.take("kids-round-over")
        compose.mainClock.advanceTimeBy(KidsGamesShown.ROUND_ENDS_MS)
        assertEquals(Game.entries.size, games.cards().size)
    }

    @Test
    fun sidewaysEveryPictureStillShows() {
        games.show(games.listening, widthDp = 800, heightDp = 360)
        games.assertBigEnough(count = 6)
        TestShots.take("kids-listen-sideways")
    }

    @Test
    fun theLargestLettersChangeNothingTheChildUses() {
        games.show(games.listening, letters = 2f)
        games.assertBigEnough(count = 6)
        TestShots.take("kids-listen-largest-letters")
    }

    @Test
    fun onAShortPhoneWithTheLargestLettersThePicturesStayBigEnough() {
        games.show(games.finding, heightDp = 640, letters = 2f)
        games.assertBigEnough(count = 2)
        compose.onNodeWithTag(KIDS_AGAIN_TAG).assertIsDisplayed()
        TestShots.take("kids-find-short-phone")
    }

    @Test
    fun sidewaysTheChooserShowsTheFourGames() {
        games.show(first = null, widthDp = 800, heightDp = 360)
        games.assertBigEnough(count = 4)
        TestShots.take("kids-chooser-sideways")
    }

    @Test
    fun sixPicturesFromTheOtherSetsShow() {
        val others = listOf("rocket", "butterfly", "banana", "red", "eye", "whale").map(games::picture)
        games.show(ListenRound(Language.MANDARIN, others))
        games.assertBigEnough(count = 6)
        TestShots.take("kids-listen-more")
    }

    @Test
    fun sidewaysMangoStandsBesideThePictures() {
        games.show(games.finding, widthDp = 800, heightDp = 360)
        games.assertBigEnough(count = 2)
        compose.onNodeWithTag(KIDS_AGAIN_TAG).assertIsDisplayed()
        TestShots.take("kids-find-sideways")
    }

    @Test
    fun onATabletThePicturesAreBigger() {
        games.show(games.listening, widthDp = 900, heightDp = 1200)
        games.cards().forEach { assertTrue("$it dp", it > 200) }
    }

    @Test
    fun leftAloneItLetsTheScreenSleepUntilTheNextTouch() {
        compose.mainClock.autoAdvance = false
        games.show(first = null)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(true, games.view?.keepScreenOn)
        compose.mainClock.advanceTimeBy(RESTS_AFTER_MS + 1_000)
        assertEquals("nobody touched it for two minutes", false, games.view?.keepScreenOn)
        games.tap(0)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(true, games.view?.keepScreenOn)
    }

    @Test
    fun leftAloneNothingMovesNotEvenThePageUnderTheGames() = games.withAnimations(on = true) {
        val container = FakeAppContainer()
        container.kidsCorner.pastTheLessons()
        compose.mainClock.autoAdvance = false
        var page: View? = null
        compose.setContent {
            page = LocalView.current
            TotumTheme(darkTheme = false) {
                Box {
                    KidsCornerScreen(container, onBack = {})
                    TopLayers(container, still = false) {}
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("the banner of the grown-up's page moves", changesWithin(A_SECOND_MS).isNotEmpty())
        compose.runOnIdle { container.kidsCorner.start("test") }
        compose.mainClock.advanceTimeBy(3_000)
        assertTrue("the games move", changesWithin(A_SECOND_MS).isNotEmpty())
        compose.mainClock.advanceTimeBy(RESTS_AFTER_MS)
        val focus = mutableListOf(page?.hasWindowFocus())
        val looks = List(LOOKS) { changesWithin(STILL_FOR_MS).also { focus += page?.hasWindowFocus() } }
        val moving = looks.map { it.distinct().take(NAMED) }
        val told = "something still moves and keeps the phone busy: $moving; the window has the focus: $focus; " +
            "the screen is on: ${PhoneInHand.screenOn}; ${PhoneInHand.inFront()}"
        assertTrue(told, looks.count { it.isNotEmpty() } <= 1)
    }

    private fun changesWithin(ms: Long): List<String> {
        val changes = CopyOnWriteArrayList<String>()
        val watch = Snapshot.registerApplyObserver { changed, _ -> changes += changed.map(Any::toString) }
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
        watch.dispose()
        return changes
    }

    @Test
    fun startingFromTheGrownUpsPageLocksToTheGamesOverTheApp() {
        val container = FakeAppContainer()
        compose.setContent {
            TotumTheme(darkTheme = false) {
                Box {
                    KidsCornerScreen(container, onBack = {}, modifier = Modifier.testTag("page"))
                    TopLayers(container, still = false) {}
                }
            }
        }
        TestShots.take("kids-grown-ups-page")
        compose.onNodeWithTag(KIDS_START_TAG).performClick()
        assertEquals(LockedOver.GAMES, container.kidLock.over.value)
        compose.onNodeWithTag(KIDS_STAGE_TAG).assertIsDisplayed()
        container.kidLock.unlock("test")
        compose.onNodeWithTag(KIDS_STAGE_TAG).assertDoesNotExist()
    }

    @Test
    fun aGrownUpCanHearAWordAndLeaveItOut() {
        val container = FakeAppContainer()
        compose.setContent {
            TotumTheme(darkTheme = false) { KidsCornerScreen(container, onBack = {}) }
        }
        compose.openThePageAt(PageGroup.WORDS)
        val page = compose.onNodeWithTag(KIDS_PAGE_TAG)
        page.performScrollToNode(tagged("${KIDS_CHECK_TAG}zh"))
        page.performScrollToNode(tagged("${KIDS_LEAVE_OUT_TAG}cy/dog"))
        TestShots.take("kids-voice-check")
        compose.onNodeWithContentDescription("Play ci").performClick()
        assertEquals(listOf(listOf(games.clip("dog"))), (container.kidsCorner.voice as SilentKidsVoice).said)
        compose.onNodeWithTag("${KIDS_LEAVE_OUT_TAG}cy/dog").performClick()
        compose.waitForIdle()
        assertTrue(container.kidsCorner.settings.value.leavesOut(games.clip("dog")))
    }

    private fun tagged(tag: String) = SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)

    private companion object {
        const val A_SECOND_MS = 1_000L
        const val STILL_FOR_MS = 5_000L
        const val LOOKS = 4
        const val NAMED = 5
    }
}
