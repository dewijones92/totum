package com.dewijones92.totum.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_ABOUT_THE_WORD_TAG
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_YES_TAG
import com.dewijones92.totum.ui.kids.KIDS_CHAPTER_TAG
import com.dewijones92.totum.ui.kids.KIDS_EMPTY_THE_LIST_TAG
import com.dewijones92.totum.ui.kids.KIDS_LESSONS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_LEVEL_TAG
import com.dewijones92.totum.ui.kids.KIDS_MUSIC_TAG
import com.dewijones92.totum.ui.kids.KIDS_OPEN_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_WORD_TAG
import com.dewijones92.totum.ui.kids.KIDS_PRACTISE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SIZE_TAG
import com.dewijones92.totum.ui.kids.KIDS_VISIT_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.PageGroup
import com.dewijones92.totum.ui.kids.tagOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HowItIsGoingOnThePageTest {
    @get:Rule
    val compose = createComposeRule()

    private val container = FakeAppContainer()
    private val corner get() = container.kidsCorner
    private val find = Skill.of(Game.FIND, Language.WELSH)
    private val duck = Clip(WordId("duck"), Language.WELSH)
    private val level = "$KIDS_LEVEL_TAG${find.key}"

    private fun show(widthDp: Int = 360, heightDp: Int = 640, letters: Float = 1f) {
        corner.change("test") { it.with(Language.MANDARIN, on = false).with(Language.ENGLISH, on = false) }
        corner.byHand("test") { it.set(find, Step.SECOND).played(aRound(), aFewWords(), day = 1) }
        compose.setContent {
            val pxPerDp = LocalWindowInfo.current.containerSize.width / widthDp.toFloat()
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp, letters)) {
                TotumTheme(darkTheme = false) {
                    Surface(Modifier.size(widthDp.dp, heightDp.dp)) {
                        Box { KidsCornerScreen(container, onBack = {}) }
                    }
                }
            }
        }
    }

    private fun aRound() = ListenRound(Language.WELSH, emptyList())

    private fun aFewWords() = Effort(
        answers = listOf("dog", "duck", "duck", "train").mapIndexed { nth, id ->
            Answer(Clip(WordId(id), Language.WELSH), firstTry = nth % 3 == 0)
        },
        heard = setOf(Clip(WordId("cat"), Language.WELSH)),
    )

    private fun step() = corner.progress.value.level(find).step

    @Test
    fun aLevelIsSetAndHeldByHand() {
        show()
        compose.openThePageAt(PageGroup.GOING)
        compose.touchInACard(level, "$level-up")
        assertEquals(Step.THIRD, step())
        TestShots.take("kids-page-levels")
        assertFalse(corner.progress.value.level(find).held)
        compose.touchInACard(level, "$level-hold")
        assertTrue(corner.progress.value.level(find).held)
        repeat(2) { compose.touchInACard(level, "$level-down") }
        assertEquals(Step.FIRST, step())
        compose.onNodeWithTag("$level-down").assertIsNotEnabled()
    }

    private fun setsASize(picture: String) {
        val carry = "${KIDS_SIZE_TAG}drag"
        fun size() = corner.progress.value.size(Movement.DRAG, corner.settings.value.languages)
        compose.openThePageAt(PageGroup.GOING)
        compose.scrollThePageTo(carry)
        compose.onNodeWithTag(carry).performScrollTo().assertTextContains("a castle of 3 floors", substring = true)
        repeat(2) { compose.touchInACard(carry, "$carry-up") }
        assertEquals(Step.FOURTH, size().step)
        compose.touchInACard(carry, "$carry-hold")
        assertTrue(size().held)
        compose.onNodeWithTag(carry).performScrollTo().assertTextContains("a castle of 4 floors", substring = true)
        compose.onNodeWithText("📌 Stays as you set it").assertExists()
        compose.onNodeWithTag("${KIDS_SIZE_TAG}wipe").performScrollTo()
        compose.onNodeWithTag("$carry-hold").assertIsDisplayed().assertIsSelected()
        TestShots.take(picture, withoutToasts = true)
        corner.follows { goes -> goes.entering(Stop.TOWER, corner.settings.value.languages) }
        repeat(3) {
            corner.follows { it.during(Stop.TOWER, InPlace.MISS, corner.settings.value.languages) }
        }
        compose.waitForIdle()
        assertEquals("a hold does not win", Step.FOURTH, size().step)
    }

    @Test
    fun aSizeOfTheStoryIsSetAndHeldByHand() {
        show()
        setsASize("kids-page-sizes")
    }

    @Test
    fun everyKindOfMovementHasItsRow() {
        show()
        compose.openThePageAt(PageGroup.GOING)
        Movement.entries.forEach { movement ->
            val row = "$KIDS_SIZE_TAG${movement.name.lowercase()}"
            compose.scrollThePageTo(row)
            listOf(row, "$row-down", "$row-up", "$row-hold").forEach {
                compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test
    fun withTheLargestLettersASizeIsSetToo() {
        show(letters = 2f)
        setsASize("kids-page-sizes-large")
    }

    @Test
    fun aGrownUpOpensAnyPlaceShowsTheFirstStepsAgainAndSwitchesTheMusicOff() {
        show()
        corner.keep(Voyage(lesson = null))
        compose.openThePageAt(PageGroup.STORY)
        compose.touchInACard("$KIDS_CHAPTER_TAG${Chapter.VALLEY.name}", "$KIDS_OPEN_STOP_TAG${Stop.BONES.name}")
        assertEquals("a world opens for a grown-up", Stop.BONES, corner.voyage().train)
        val chapter = "$KIDS_CHAPTER_TAG${Chapter.BIRTHDAY.name}"
        compose.scrollThePageTo(chapter)
        TestShots.take("kids-page-story")
        compose.touchInACard(chapter, "$KIDS_OPEN_STOP_TAG${Stop.PARTY.name}")
        assertEquals(Stop.PARTY, corner.voyage().train)
        compose.touchInACard(KIDS_LESSONS_AGAIN_TAG, KIDS_LESSONS_AGAIN_TAG)
        assertEquals(Lesson.FLOWERS, corner.voyage().lesson)
        assertEquals("the train stays", Stop.PARTY, corner.voyage().train)
        compose.scrollThePageTo(KIDS_MUSIC_TAG)
        assertTrue(corner.settings.value.music)
        compose.onNodeWithTag(KIDS_MUSIC_TAG).performScrollTo()
        compose.onNode(isToggleable() and hasAnyAncestor(hasTestTag(KIDS_MUSIC_TAG)), useUnmergedTree = true)
            .performClick()
        compose.waitForIdle()
        assertFalse(corner.settings.value.music)
    }

    @Test
    fun aWordIsHeardAndPractisedAndTheListIsEmptied() {
        show()
        compose.openThePageAt(PageGroup.GOING)
        assertEquals("the page speaks by itself", emptyList<List<Clip>>(), (corner.voice as SilentKidsVoice).said)
        val word = "$KIDS_PAGE_WORD_TAG${duck.key}"
        compose.touchInACard(word, word)
        assertEquals(listOf(listOf(duck)), (corner.voice as SilentKidsVoice).said)
        compose.onNodeWithTag(KIDS_ABOUT_THE_WORD_TAG).assertExists()
        assertFalse(corner.progress.value.practises(duck))
        compose.onNodeWithTag(KIDS_PRACTISE_TAG).performScrollTo().assertIsDisplayed()
        TestShots.take("kids-page-words")
        compose.onNodeWithTag(KIDS_PRACTISE_TAG).performClick()
        compose.waitForIdle()
        assertTrue(corner.progress.value.practises(duck))
        compose.touchInACard(word, KIDS_EMPTY_THE_LIST_TAG)
        assertFalse(corner.progress.value.practises(duck))
    }

    @Test
    fun aGameStartsAgainOnlyAfterItWasAsked() {
        show()
        compose.openThePageAt(PageGroup.AGAIN)
        val again = tagOf(StartAgain.OfGame(Game.FIND))
        compose.touchInACard(again, again)
        assertEquals("nothing goes before the answer", Step.SECOND, step())
        TestShots.take("kids-page-start-again")
        compose.onNodeWithTag(KIDS_AGAIN_YES_TAG).performClick()
        compose.waitForIdle()
        assertEquals(Step.FIRST, step())
        assertTrue("the words stay", corner.progress.value.word(duck).heard)
    }

    @Test
    fun theLengthOfAVisitIsChosen() {
        show()
        compose.openThePageAt(PageGroup.VISITS)
        val twenty = "$KIDS_VISIT_TAG${VisitLength.MIDDLE.name}"
        assertEquals("without a choice a visit has no end", VisitLength.NO_LIMIT, corner.settings.value.visit)
        compose.touchInACard(twenty, twenty)
        compose.onNodeWithTag(twenty).assertIsSelected()
        assertEquals(VisitLength.MIDDLE, corner.settings.value.visit)
    }

    @Test
    fun withTheLargestLettersEverythingIsStillThere() {
        show(letters = 2f)
        compose.openThePageAt(PageGroup.GOING)
        compose.touchInACard(level, "$level-up")
        assertEquals(Step.THIRD, step())
        TestShots.take("kids-page-levels-large")
    }

    @Test
    fun onATabletTheGroupsAreClosedAtFirst() {
        show(widthDp = 1280, heightDp = 800)
        compose.onNodeWithTag(level).assertDoesNotExist()
        compose.openThePageAt(PageGroup.GOING)
        compose.scrollThePageTo(level)
        compose.onNodeWithTag(level).assertIsDisplayed()
        TestShots.take("kids-page-tablet")
    }
}
