package com.dewijones92.totum.kids

import android.provider.Settings
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.TopLayers
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_CHECK_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_LEAVE_OUT_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_START_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.KidsGames
import com.dewijones92.totum.ui.kids.RESTS_AFTER_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

class KidsGamesTest {

    @get:Rule
    val compose = createComposeRule()

    private val voice = SilentKidsVoice()
    private var pxPerDp = 1f
    private var view: View? = null

    private fun show(
        first: Round?,
        widthDp: Int = 360,
        heightDp: Int = 800,
        letters: Float = 1f,
        dark: Boolean = false,
    ) = compose.setContent {
        view = LocalView.current
        pxPerDp = LocalWindowInfo.current.containerSize.width / widthDp.toFloat()
        CompositionLocalProvider(LocalDensity provides Density(pxPerDp, letters)) {
            TotumTheme(darkTheme = dark) {
                Surface(Modifier.size(widthDp.dp, heightDp.dp)) {
                    KidsGames(Rounds(KidsSettings(), Random(1)), voice, first)
                }
            }
        }
    }

    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }

    private fun clip(id: String) = Clip(WordId(id), Language.WELSH)

    private fun tap(spot: Int) {
        compose.onNodeWithTag("$KIDS_CARD_TAG$spot").performClick()
        compose.waitForIdle()
    }

    private fun cards(): List<Int> = compose.onAllNodes(
        SemanticsMatcher("is a card") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(KIDS_CARD_TAG) == true
        },
    ).fetchSemanticsNodes().map { minOf(it.size.width, it.size.height) }

    private fun assertBigEnough(count: Int) {
        assertEquals(count, cards().size)
        cards().forEach { assertTrue("a card is only ${it / pxPerDp} dp", it / pxPerDp >= SMALLEST_CARD_DP) }
    }

    private val listening = ListenRound(
        Language.WELSH,
        listOf("dog", "train", "dinosaur", "duck", "cat", "tractor").map(::picture),
    )

    private val finding = FindRound(
        Language.WELSH,
        listOf(
            Question(picture("train"), listOf("dog", "egg", "cat").map(::picture), place = 0),
            Question(picture("dinosaur"), listOf("dog", "egg", "cat").map(::picture), place = 1),
        ),
    )

    @Test
    fun theChooserShowsTheFourGames() {
        show(first = null)
        assertBigEnough(count = 4)
        TestShots.take("kids-chooser")
        tap(0)
        compose.onNodeWithTag(KIDS_LANGUAGE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(KIDS_HOME_TAG).performClick()
        assertBigEnough(count = 4)
    }

    @Test
    fun atNightTheChooserShowsTheSameGames() {
        show(first = null, dark = true)
        assertBigEnough(count = 4)
        TestShots.take("kids-chooser-night")
    }

    @Test
    fun atNightThePairsShow() {
        show(PairsRound(Language.WELSH, listOf("bear", "train", "bear", "train").map(::picture)), dark = true)
        tap(0)
        TestShots.take("kids-pairs-night")
    }

    @Test
    fun touchingAPictureSaysItsWordAndPutsItAboard() {
        show(listening)
        assertBigEnough(count = 6)
        tap(0)
        tap(2)
        assertEquals(listOf(listOf(clip("dog")), listOf(clip("dinosaur"))), voice.said)
        TestShots.take("kids-listen")
    }

    @Test
    fun aWrongTapIsAnsweredWithItsWordAndTheOneAskedForAgain() {
        show(finding)
        tap(1)
        assertEquals(listOf(clip("dog"), clip("train")), voice.said.last())
        TestShots.take("kids-find")
        compose.onNodeWithTag(KIDS_AGAIN_TAG).performClick()
        assertEquals(listOf(clip("train")), voice.said.last())
        tap(0)
        assertEquals(listOf(clip("train"), clip("dinosaur")), voice.said.last())
    }

    @Test
    fun countingShowsAndSaysEachNumber() {
        show(CountRound(Language.WELSH, "🦕", Words.numbers.take(5)))
        listOf(4, 0, 2).forEach(::tap)
        assertEquals(listOf("one", "two", "three").map { listOf(clip(it)) }, voice.said)
        TestShots.take("kids-count")
    }

    @Test
    fun countingToTenStillHasBigEnoughCards() {
        show(CountRound(Language.WELSH, "🦆", Words.numbers), heightDp = 640)
        assertBigEnough(count = 10)
    }

    @Test
    fun pairsTurnOverAndStay() {
        show(PairsRound(Language.WELSH, listOf("dog", "train", "dog", "train").map(::picture)))
        tap(0)
        tap(2)
        tap(1)
        TestShots.take("kids-pairs")
        tap(3)
        compose.waitUntil(ROUND_ENDS_MS) { cards().size == Game.entries.size }
    }

    @Test
    fun aFinishedRoundRollsAwayToTheChooser() {
        compose.mainClock.autoAdvance = false
        show(finding.copy(questions = finding.questions.take(1)))
        compose.mainClock.advanceTimeByFrame()
        tap(0)
        compose.mainClock.advanceTimeBy(1_000)
        TestShots.take("kids-round-over")
        compose.mainClock.advanceTimeBy(ROUND_ENDS_MS)
        assertEquals(Game.entries.size, cards().size)
    }

    @Test
    fun sidewaysEveryPictureStillShows() {
        show(listening, widthDp = 800, heightDp = 360)
        assertBigEnough(count = 6)
        TestShots.take("kids-listen-sideways")
    }

    @Test
    fun theLargestLettersChangeNothingTheChildUses() {
        show(listening, letters = 2f)
        assertBigEnough(count = 6)
        TestShots.take("kids-listen-largest-letters")
    }

    @Test
    fun onAShortPhoneWithTheLargestLettersThePicturesStayBigEnough() {
        show(finding, heightDp = 640, letters = 2f)
        assertBigEnough(count = 2)
        compose.onNodeWithTag(KIDS_AGAIN_TAG).assertIsDisplayed()
        TestShots.take("kids-find-short-phone")
    }

    @Test
    fun sidewaysTheChooserShowsTheFourGames() {
        show(first = null, widthDp = 800, heightDp = 360)
        assertBigEnough(count = 4)
        TestShots.take("kids-chooser-sideways")
    }

    @Test
    fun sixPicturesFromTheOtherSetsShow() {
        val others = listOf("rocket", "butterfly", "banana", "red", "eye", "whale").map(::picture)
        show(ListenRound(Language.MANDARIN, others))
        assertBigEnough(count = 6)
        TestShots.take("kids-listen-more")
    }

    @Test
    fun sidewaysTheDragonStandsBesideThePictures() {
        show(finding, widthDp = 800, heightDp = 360)
        assertBigEnough(count = 2)
        compose.onNodeWithTag(KIDS_AGAIN_TAG).assertIsDisplayed()
        TestShots.take("kids-find-sideways")
    }

    @Test
    fun onATabletThePicturesAreBigger() {
        show(listening, widthDp = 900, heightDp = 1200)
        cards().forEach { assertTrue("${it / pxPerDp} dp", it / pxPerDp > 200) }
    }

    @Test
    fun leftAloneItLetsTheScreenSleepUntilTheNextTouch() {
        compose.mainClock.autoAdvance = false
        show(first = null)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(true, view?.keepScreenOn)
        compose.mainClock.advanceTimeBy(RESTS_AFTER_MS + 1_000)
        assertEquals("nobody touched it for two minutes", false, view?.keepScreenOn)
        tap(0)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(true, view?.keepScreenOn)
    }

    @Test
    fun leftAloneNothingMovesNotEvenThePageUnderTheGames() = withAnimationsOn {
        val container = FakeAppContainer()
        compose.mainClock.autoAdvance = false
        compose.setContent {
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
        val looks = List(LOOKS) { changesWithin(STILL_FOR_MS) }
        val moving = looks.map { it.distinct().take(NAMED) }
        assertTrue("something still moves and keeps the phone busy: $moving", looks.count { it.isNotEmpty() } <= 1)
    }

    private fun withAnimationsOn(check: () -> Unit) {
        val settings = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        fun scale() = Settings.Global.getFloat(settings, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        fun change(to: Float) {
            PhoneInHand.shell("settings put global ${Settings.Global.ANIMATOR_DURATION_SCALE} $to")
            compose.waitUntil(SETTINGS_WITHIN_MS) { scale() == to }
        }
        val before = scale()
        change(to = 1f)
        try {
            check()
        } finally {
            compose.mainClock.autoAdvance = true
            change(to = before)
        }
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
        val page = compose.onNodeWithTag(KIDS_PAGE_TAG)
        page.performScrollToNode(tagged("${KIDS_CHECK_TAG}zh"))
        page.performScrollToNode(tagged("${KIDS_LEAVE_OUT_TAG}cy/dog"))
        TestShots.take("kids-voice-check")
        compose.onNodeWithContentDescription("Play ci").performClick()
        assertEquals(listOf(listOf(clip("dog"))), (container.kidsCorner.voice as SilentKidsVoice).said)
        compose.onNodeWithTag("${KIDS_LEAVE_OUT_TAG}cy/dog").performClick()
        compose.waitForIdle()
        assertTrue(container.kidsCorner.settings.value.leavesOut(clip("dog")))
    }

    private fun tagged(tag: String) = SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)

    private companion object {
        const val SMALLEST_CARD_DP = 64
        const val ROUND_ENDS_MS = 8_000L
        const val SETTINGS_WITHIN_MS = 5_000L
        const val A_SECOND_MS = 1_000L
        const val STILL_FOR_MS = 5_000L
        const val LOOKS = 4
        const val NAMED = 5
    }
}
