package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_LESSON_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EveryWordIsHeardToItsEndTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)
    private val longestWords = KidsSettings(languages = setOf(Language.MANDARIN))

    private fun show(from: Voyage, settings: KidsSettings = longestWords, fromTheVeryStart: Boolean = false) =
        games.showTheVoyage(from, settings = settings, fromTheVeryStart = fromTheVeryStart)

    private fun aVoiceThatTakesItsTime(recordedMs: Map<String, Long> = emptyMap()) =
        TimedKidsVoice(games.voice, recordedMs).also { games.timed = it }

    private fun assertAllHeard(voice: TimedKidsVoice) {
        games.untilItIsQuiet()
        assertEquals("the games spoke over themselves", emptyList<String>(), voice.cut)
        assertEquals(games.voice.said.flatten(), voice.heard)
    }

    private fun untilTheSceneIsOver() = games.until { !games.stillThere(KIDS_SCENE_TAG) }

    @Test
    fun theNameOfTheRightInstrumentIsHeardBeforeTheNextHiddenSound() {
        val voice = aVoiceThatTakesItsTime()
        show(stops.at(Stop.SOUNDS))
        stops.open(Stop.SOUNDS)
        val chosen = List(3) { stops.music.heard().also(stops.music::sounds) }
        games.untilItEnds()
        assertAllHeard(voice)
        val named = listOf(WordId("music")) + chosen.map { it.word }
        assertEquals(named, voice.heard.map { it.word }.take(named.size))
    }

    @Test
    fun everyWordOfTheWholeJourneyIsHeardWhenTheChildTakesItsTime() {
        val voice = aVoiceThatTakesItsTime()
        show(Voyage(lesson = null), fromTheVeryStart = true)
        Stop.entries.forEach { stop ->
            stops.open(stop)
            untilTheSceneIsOver()
            stops.play(stop)
            assertTrue("$stop is not done", stop in games.voyage.stickers)
            untilTheSceneIsOver()
            assertEquals("the games spoke over themselves at $stop", emptyList<String>(), voice.cut)
        }
        assertAllHeard(voice)
    }

    @Test
    fun aChildThatDoesNotWaitCutsNoWordOff() {
        val voice = aVoiceThatTakesItsTime()
        games.hurried = true
        show(Voyage(lesson = null), fromTheVeryStart = true)
        Stop.entries.forEach { stop ->
            stops.open(stop)
            untilTheSceneIsOver()
            stops.play(stop)
            assertTrue("$stop is not done", stop in games.voyage.stickers)
            untilTheSceneIsOver()
            val words = voice.cut.filterNot { it.startsWith("a sound of") }
            assertEquals("a word was cut off at $stop", emptyList<String>(), words)
        }
    }

    @Test
    fun everyWordOfTheFirstStepsIsHeard() {
        val voice = aVoiceThatTakesItsTime()
        show(Voyage(), fromTheVeryStart = true)
        Lesson.entries.forEach { lesson ->
            assertEquals(lesson, games.voyage.lesson)
            repeat(lesson.things) { stops.rubOne("$KIDS_LESSON_TAG$it") }
            games.until { games.voyage.lesson != lesson }
        }
        assertNull(games.voyage.lesson)
        assertAllHeard(voice)
    }

    @Test
    fun aBeatThatIsAskedForAgainWaitsForTheWord() {
        val voice = aVoiceThatTakesItsTime(recordedMs = mapOf("drum" to 2_500L))
        show(stops.at(Stop.ECHO), KidsSettings(languages = setOf(Language.WELSH, Language.ENGLISH)))
        stops.open(Stop.ECHO)
        val beat = stops.music.heardBeats(beats = 1)
        listOf(KIDS_AGAIN_TAG, KIDS_LANGUAGE_TAG).forEachIndexed { nth, asks ->
            games.touch(asks)
            assertEquals("the same beat comes again", beat, stops.music.heardBeats(beats = 1))
            assertEquals("it does not come again after $asks", nth + 2, games.voice.before.size)
        }
        assertAllHeard(voice)
    }
}
