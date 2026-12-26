package com.dewijones92.totum.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.UNLOCK_CORNER_TAG
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.EVERY
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FLAG_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_PICTURE_TAG
import com.dewijones92.totum.ui.kids.KIDS_READING_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORD_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.KidsCornerStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class KidsWordsAndFlagsTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val zhuyin = KidsSettings(reading = Reading.ZHUYIN)
    private val six = listOf("bike", "dragon", "dinosaur", "helicopter", "tomato", "dog").map(games::picture)

    private fun tagsOf(kind: String) = compose.onAllNodes(startingWith(kind), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.TestTag].removePrefix(kind) }

    private fun startingWith(kind: String) = SemanticsMatcher("is a $kind") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(kind) == true
    }

    private fun touch(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun saying(id: String, language: Language) {
        compose.runOnIdle { games.voice.saying.value = Clip(WordId(id), language) }
        compose.waitForIdle()
    }

    @Test
    fun aFlagIsChosenAndTheNextGameIsInItsLanguage() {
        games.show(first = null)
        assertEquals(listOf("zh", "cy", "en", EVERY), tagsOf(KIDS_FLAG_TAG))
        compose.onNodeWithTag("$KIDS_FLAG_TAG$EVERY").assertIsSelected()
        touch("${KIDS_FLAG_TAG}cy")
        compose.onNodeWithTag("${KIDS_FLAG_TAG}cy").assertIsSelected()
        assertEquals(listOf(Clip(Words.greeting.id, Language.WELSH)), games.voice.said.last())
        games.assertBigEnough(count = 4, games.flags())
        games.assertBigEnough(count = 4)
        TestShots.take("kids-flag-chosen")
        games.tap(0)
        val words = tagsOf(KIDS_WORD_TAG)
        assertEquals(6, words.size)
        assertTrue("$words", words.all { it.startsWith("cy/") })
    }

    @Test
    fun sidewaysTheFlagsStandBesideTheGames() {
        games.show(first = null, widthDp = 800, heightDp = 360)
        games.assertBigEnough(count = 4, games.flags())
        games.assertBigEnough(count = 4)
    }

    @Test
    fun withOneLanguageThereAreNoFlagsToChooseFrom() {
        games.show(first = null, settings = KidsSettings(languages = setOf(Language.WELSH)))
        assertEquals(emptyList<String>(), tagsOf(KIDS_FLAG_TAG))
        games.assertBigEnough(count = 4)
    }

    @Test
    fun theSignOfTheRoundGoesOnInTheNextLanguageWithTheSamePictures() {
        games.show(ListenRound(Language.ENGLISH, six))
        games.tap(0)
        Language.entries.forEach { language ->
            touch(KIDS_LANGUAGE_TAG)
            assertEquals(listOf(Clip(WordId("bike"), language)), games.voice.said.last())
            assertEquals(six.map { "${language.code}/${it.word.id.value}" }, tagsOf(KIDS_WORD_TAG))
            saying("bike", language)
            TestShots.take("kids-words-${language.code}")
        }
    }

    @Test
    fun sidewaysAndNotPinnedATapOnTheSignChangesTheLanguageAndAHoldOnlyUnlocks() {
        val lock = lockedSideways()
        val before = language()
        val corner = compose.onNodeWithTag(UNLOCK_CORNER_TAG)

        corner.performTouchInput { click(center) }
        compose.waitForIdle()
        val after = language()
        assertNotEquals("the tap did not reach the sign", before, after)
        assertTrue("a tap unlocked", lock.locked.value)

        corner.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(3_500)
        compose.waitForIdle()
        assertFalse("the hold did not unlock", lock.locked.value)
        corner.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals("the hold changed the language too", after, language())
    }

    @Test
    fun aHandThatRestsOnThePicturesDoesNotKeepAGrownUpIn() {
        val lock = lockedSideways()
        val corner = compose.onNodeWithTag(UNLOCK_CORNER_TAG)
        corner.performTouchInput { down(1, Offset(width * 5f, height * 2.5f)) }
        compose.mainClock.advanceTimeBy(500)
        corner.performTouchInput { down(2, center) }
        compose.mainClock.advanceTimeBy(3_500)
        compose.waitForIdle()
        assertFalse("the hold did not unlock", lock.locked.value)
        corner.performTouchInput {
            up(2)
            up(1)
        }
    }

    private fun language() = tagsOf(KIDS_WORD_TAG).first().substringBefore('/')

    private fun lockedSideways(): KidLock {
        val container = FakeAppContainer()
        compose.setContent {
            val pxPerDp = LocalWindowInfo.current.containerSize.width / 800f
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp)) {
                TotumTheme(darkTheme = false) {
                    Box(Modifier.size(800.dp, 360.dp)) { KidsCornerStage(container.kidsCorner, container.kidLock) }
                }
            }
        }
        compose.runOnIdle { container.kidsCorner.start("test") }
        games.tap(0)
        assertTrue("the games are not locked", container.kidLock.locked.value)
        return container.kidLock
    }

    @Test
    fun wordsMakeNoCardSmaller() {
        games.show(games.listening, settings = KidsSettings(written = false))
        val plain = games.cards()
        assertEquals(emptyList<String>(), tagsOf(KIDS_WORD_TAG))
        compose.runOnIdle { games.settings = KidsSettings() }
        compose.waitForIdle()
        assertEquals(6, tagsOf(KIDS_WORD_TAG).size)
        assertEquals(plain, games.cards())
    }

    private fun boundsOf(tag: String) =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun theLongestWordsNeverCoverThePictureNotEvenWhileTheyGrow() {
        games.show(ListenRound(Language.ENGLISH, six), letters = 2f)
        repeat(Language.entries.size) {
            touch(KIDS_LANGUAGE_TAG)
            val language = Language.entries.first { it.code == tagsOf(KIDS_WORD_TAG).first().substringBefore('/') }
            six.forEachIndexed { spot, picture ->
                val clip = picture.word.clip(language)
                fun covers() = boundsOf("$KIDS_PICTURE_TAG$spot").bottom - boundsOf("$KIDS_WORD_TAG${clip.key}").top
                assertTrue("${clip.key} covers ${covers()} px", covers() <= 1f)
                saying(clip.word.value, language)
                assertTrue("${clip.key} covers ${covers()} px while it is said", covers() <= 1f)
            }
            saying("bike", language)
            TestShots.take("kids-longest-words-${language.code}")
        }
    }

    @Test
    fun onATabletEachSmallFlagGoesStraightToItsLanguage() {
        games.show(ListenRound(Language.MANDARIN, six), widthDp = 1280, heightDp = 800)
        assertEquals(listOf("cy", "en"), tagsOf(KIDS_FLAG_TAG))
        games.assertBigEnough(count = 2, games.flags())
        touch("${KIDS_FLAG_TAG}en")
        assertEquals(six.map { "en/${it.word.id.value}" }, tagsOf(KIDS_WORD_TAG))
        assertEquals(listOf("zh", "cy"), tagsOf(KIDS_FLAG_TAG))
    }

    @Test
    fun theSmallFlagsAreBigEnoughOnAScreenBetweenAPhoneAndATablet() {
        games.show(ListenRound(Language.MANDARIN, six), widthDp = 840, heightDp = 700)
        games.assertBigEnough(count = 2, games.flags())
        games.assertBigEnough(count = 6)
        assertEquals("both are of one size", 1, games.flags().map { it.roundToInt() }.toSet().size)
        TestShots.take("kids-between-phone-and-tablet")
    }

    @Test
    fun onAPhoneTheLargeFlagIsTheOnlyOne() {
        games.show(ListenRound(Language.MANDARIN, six))
        assertEquals(emptyList<String>(), tagsOf(KIDS_FLAG_TAG))
    }

    @Test
    fun aPairCardShowsItsWordOnlyFaceUp() {
        val pairs = listOf("dog", "train", "dog", "train").map(games::picture)
        games.show(PairsRound(Language.WELSH, pairs))
        assertEquals(emptyList<String>(), tagsOf(KIDS_WORD_TAG))
        games.tap(1)
        assertEquals(listOf("cy/train"), tagsOf(KIDS_WORD_TAG))
    }

    @Test
    fun onALargeTabletHeldSideways() {
        games.show(first = null, widthDp = 1280, heightDp = 800)
        games.assertBigEnough(count = 4, games.flags())
        TestShots.take("kids-tablet-first-screen")
    }

    @Test
    fun onALargeTabletSixPicturesAreNoSmallerThanTheyWere() {
        games.show(ListenRound(Language.MANDARIN, six), widthDp = 1280, heightDp = 800)
        games.cards().forEach { assertTrue("$it dp", it >= 259f) }
        saying("bike", Language.MANDARIN)
        TestShots.take("kids-tablet-listen")
    }

    private fun everyReading(picture: String) = Reading.entries.forEach { reading ->
        compose.runOnIdle { games.settings = KidsSettings(reading = reading) }
        saying("bike", Language.MANDARIN)
        TestShots.take("$picture-${reading.name.lowercase()}")
    }

    @Test
    fun everyWayToReadMandarinOnATablet() {
        games.show(ListenRound(Language.MANDARIN, six), widthDp = 1280, heightDp = 800)
        everyReading("kids-reading-tablet")
    }

    @Test
    fun everyWayToReadMandarinInTheLargestLetters() {
        games.show(ListenRound(Language.MANDARIN, six), letters = 2f)
        everyReading("kids-reading-largest-letters")
    }

    @Test
    fun theFlagsInTheLargestLetters() {
        games.show(first = null, letters = 2f)
        games.assertBigEnough(count = 4, games.flags())
        TestShots.take("kids-flags-largest-letters")
    }

    @Test
    fun onALargeTabletTheDragonAsks() {
        val asked = Question(games.picture("bike"), listOf("dog", "helicopter", "egg").map(games::picture), place = 2)
        val round = FindRound(Language.MANDARIN, listOf(asked), offered = FindRound.MOST)
        games.show(round, widthDp = 1280, heightDp = 800, settings = zhuyin)
        saying("bike", Language.MANDARIN)
        TestShots.take("kids-tablet-find")
    }

    @Test
    fun theDragonsWordDoesNotGiveTheAnswerAway() {
        val asked = Question(games.picture("bike"), listOf(games.picture("dog")), place = 1)
        games.show(FindRound(Language.WELSH, listOf(asked)))
        saying("bike", Language.WELSH)
        assertEquals("the word beside the dragon is lit", KidsSun, paperOf("bike", within = KIDS_AGAIN_TAG))
        assertEquals("its card is not", KidsLight, paperOf("bike", within = "${KIDS_CARD_TAG}1"))
        saying("dog", Language.WELSH)
        assertEquals("a card that was touched says its word", KidsSun, paperOf("dog", within = "${KIDS_CARD_TAG}0"))
    }

    @Test
    fun theRightCardLightsUpOnceItIsTouched() = games.withAnimations(on = true) {
        val bike = Question(games.picture("bike"), listOf(games.picture("dog")), place = 1)
        val egg = Question(games.picture("egg"), listOf(games.picture("cat")), place = 1)
        games.show(FindRound(Language.WELSH, listOf(bike, egg)))
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_CARD_TAG}1").performClick()
        compose.mainClock.advanceTimeBy(100)
        saying("bike", Language.WELSH)
        compose.mainClock.advanceTimeBy(400)
        assertEquals("it says its word", KidsSun, paperOf("bike", within = "${KIDS_CARD_TAG}1"))
    }

    private fun paperOf(id: String, within: String): Color {
        val tag = hasTestTag("${KIDS_WORD_TAG}cy/$id") and hasAnyAncestor(hasTestTag(within))
        val picture = compose.onNode(tag, useUnmergedTree = true).captureToImage().toPixelMap()
        val row = (0 until picture.width).map { picture[it, picture.height / 12] }
        return listOf(KidsSun, KidsLight).maxBy { paper -> row.count { it.isNearly(paper) } }
    }

    private fun Color.isNearly(other: Color) =
        maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue)) < 0.02f

    @Test
    fun onALargeTabletTheyCount() {
        val round = CountRound(Language.MANDARIN, "🦆", Words.numbers.take(7), counted = listOf(0, 1, 2, 3))
        games.show(round, widthDp = 1280, heightDp = 800)
        TestShots.take("kids-tablet-count")
    }

    @Test
    fun theGrownUpChoosesWhatStandsBeneathTheCharacters() {
        val container = FakeAppContainer()
        compose.setContent { TotumTheme(darkTheme = false) { KidsCornerScreen(container, onBack = {}) } }
        val chip = "$KIDS_READING_TAG${Reading.ZHUYIN.name}"
        compose.onNodeWithTag(KIDS_PAGE_TAG)
            .performScrollToNode(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, chip))
        touch(chip)
        compose.onNodeWithTag(chip).assertIsSelected()
        assertEquals(Reading.ZHUYIN, container.kidsCorner.settings.value.reading)
        TestShots.take("kids-written-choices")
    }
}
