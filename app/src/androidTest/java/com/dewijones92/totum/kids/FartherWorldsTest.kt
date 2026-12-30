package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BOW_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_FISH_TAG
import com.dewijones92.totum.ui.kids.KIDS_HEIGHT_TAG
import com.dewijones92.totum.ui.kids.KIDS_HELP_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEPT_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_NIGHT_SKY_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHOW_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_SOUND_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAR_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_STRINGS_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_WATER_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class FartherWorldsTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun assertDone(stop: Stop) = assertTrue("$stop is not done", stop in games.voyage.stickers)

    @Test
    fun theRainbowPiano() = stops.bothWaysUp(Stop.PIANO) {
        stops.music.theSong()
        repeat(2) { stops.music.key(it * 2) }
    }

    @Test
    fun theGuitar() = stops.bothWaysUp(Stop.GUITAR) { repeat(2) { stops.rubOne(KIDS_STRINGS_TAG) } }

    @Test
    fun theEchoingDrums() = stops.bothWaysUp(Stop.ECHO) { stops.music.echoes(beats = 1) }

    @Test
    fun whoSoundsLikeThis() = stops.bothWaysUp(Stop.SOUNDS) { stops.music.sounds(stops.music.heard()) }

    @Test
    fun theHungryWhales() = stops.bothWaysUp(Stop.WHALES) { repeat(4) { games.touch("${KIDS_FISH_TAG}0") } }

    @Test
    fun theWayOfTheBoat() = stops.bothWaysUp(Stop.TRACE) { repeat(2) { stops.rubOne(KIDS_WATER_TAG) } }

    @Test
    fun thePlaneAndTheRings() = stops.bothWaysUp(Stop.RINGS) { stops.rubOne(KIDS_HEIGHT_TAG) }

    @Test
    fun theStarsAreJoined() = stops.bothWaysUp(Stop.STARS) { stops.most(KIDS_STAR_TAG) }

    @Test
    fun theFruitStall() = stops.bothWaysUp(Stop.STALL) { (1..2).forEach(stops.market::serve) }

    @Test
    fun theRowOfLanterns() = stops.bothWaysUp(Stop.LANTERNS) {}

    @Test
    fun paintsAreMixed() = stops.bothWaysUp(Stop.PAINTS) { stops.market.mix() }

    @Test
    fun friendsAreComforted() = stops.bothWaysUp(Stop.FEELINGS) { games.touch("${KIDS_HELP_TAG}0") }

    @Test
    fun overTheRainbow() = stops.bothWaysUp(Stop.RAINBOW) { repeat(4) { stops.rubOne(KIDS_BOW_TAG) } }

    @Test
    fun theFireworks() = stops.bothWaysUp(Stop.FIREWORKS) { repeat(4) { stops.rubOne(KIDS_NIGHT_SKY_TAG) } }

    @Test
    fun anOwnTuneIsKeptAndTheAlbumPlaysIt() {
        games.showTheVoyage(stops.at(Stop.PIANO), widthDp = 1280, heightDp = 800)
        stops.open(Stop.PIANO)
        stops.music.theSong()
        val own = listOf(4, 1, 0, 1, 4)
        own.forEach(stops.music::key)
        games.pass(ENDS_MS)
        assertEquals(own, games.voyage.melody)
        assertDone(Stop.PIANO)
        games.untilItEnds()
        games.touch(KIDS_TO_THE_ALBUM_TAG)
        TestShots.take("kids-album-meadow-tablet")
        games.touch("${KIDS_KEPT_TAG}1")
        games.assertSays("music")
        assertArrayEquals("not the own tune", Instrument.PIANO.song(own), games.voice.before.last())
    }

    @Test
    fun anotherBeatPlaysThePatternAgainAndLosesNothing() {
        games.showTheVoyage(stops.at(Stop.ECHO))
        stops.open(Stop.ECHO)
        stops.music.echoes(beats = 1)
        val pattern = stops.music.heardBeats(beats = 2)
        games.touch("$KIDS_DRUM_TAG${1 - pattern.first()}")
        assertEquals("the same pattern comes again", pattern, stops.music.heardBeats(beats = 2))
        pattern.forEach { games.touch("$KIDS_DRUM_TAG$it") }
        stops.music.echoes(beats = 3)
        games.pass(ENDS_MS)
        assertDone(Stop.ECHO)
    }

    @Test
    fun whoeverOnlyListensHearsThePatternOnceMoreAndCanStillPlayIt() {
        games.showTheVoyage(stops.at(Stop.ECHO))
        stops.open(Stop.ECHO)
        stops.music.echoes(beats = 1)
        val pattern = stops.music.heardBeats(beats = 2)
        val heard = games.voice.before.size
        games.until { games.voice.before.size > heard }
        assertEquals("the same pattern comes again", pattern, stops.music.heardBeats(beats = 2))
        assertEquals("heard once more, not twice", heard + 2, games.voice.before.size)
        pattern.forEach { games.touch("$KIDS_DRUM_TAG$it") }
        stops.music.echoes(beats = 3)
        games.pass(ENDS_MS)
        assertDone(Stop.ECHO)
    }

    @Test
    fun whoeverAsksHalfwayHearsThePatternAgainAndBeginsItAgain() {
        games.showTheVoyage(stops.at(Stop.ECHO))
        stops.open(Stop.ECHO)
        stops.music.echoes(beats = 1)
        val pattern = stops.music.heardBeats(beats = 2)
        games.touch("$KIDS_DRUM_TAG${pattern.first()}")
        games.touch(KIDS_SHOW_AGAIN_TAG)
        assertEquals("the same pattern comes again", pattern, stops.music.heardBeats(beats = 2))
        pattern.forEach { games.touch("$KIDS_DRUM_TAG$it") }
        stops.music.echoes(beats = 3)
        games.pass(ENDS_MS)
        assertDone(Stop.ECHO)
    }

    @Test
    fun anotherInstrumentIsHeardAndTheHiddenSoundComesAgain() {
        games.showTheVoyage(stops.at(Stop.SOUNDS))
        stops.open(Stop.SOUNDS)
        val hidden = stops.music.heard()
        val other = Instrument.entries.first { one ->
            one != hidden && runCatching {
                compose.onNodeWithTag("$KIDS_SOUND_TAG${one.name.lowercase()}").assertIsDisplayed()
            }.isSuccess
        }
        stops.music.sounds(other)
        assertEquals(hidden, stops.music.heard())
        stops.music.sounds(hidden)
        games.assertSays(hidden.word.value)
    }

    @Test
    fun aFingerSailsTheBoatAlongItsWay() {
        games.showTheVoyage(stops.at(Stop.TRACE), widthDp = 1280, heightDp = 800)
        stops.open(Stop.TRACE)
        SeaAndSky.ways(Step.entries.first(), ride = 0).forEach { way ->
            compose.onNodeWithTag(KIDS_WATER_TAG).performTouchInput {
                fun at(dot: Dot) = Offset(width * (0.1f + 0.8f * dot.x), height * (0.22f + 0.68f * dot.y))
                down(at(way.way.first()))
                way.way.forEach { moveTo(at(it)) }
                up()
            }
            compose.waitForIdle()
        }
        games.pass(ENDS_MS)
        assertDone(Stop.TRACE)
    }

    @Test
    fun aFingerSteersThePlaneThroughEveryRing() {
        games.showTheVoyage(stops.at(Stop.RINGS), widthDp = 1280, heightDp = 800)
        stops.open(Stop.RINGS)
        repeat(6) {
            if (!games.stillThere(KIDS_HEIGHT_TAG)) return@repeat
            compose.onNodeWithTag(KIDS_HEIGHT_TAG).performTouchInput {
                down(Offset(center.x, height * 0.1f))
                repeat(17) { moveBy(Offset(0f, height * 0.05f)) }
                up()
            }
            games.pass(ms = 900)
        }
        games.pass(ENDS_MS)
        assertDone(Stop.RINGS)
    }

    @Test
    fun aFingerDrivesTheTrainOverTheRainbow() = overTheRainbow(liftedAt = 1f)

    @Test
    fun aFingerThatIsLiftedALittleEarlyStillDrivesTheTrainOverTheRainbow() = overTheRainbow(liftedAt = 0.95f)

    private fun overTheRainbow(liftedAt: Float) {
        games.showTheVoyage(stops.at(Stop.RAINBOW), widthDp = 1280, heightDp = 800)
        stops.open(Stop.RAINBOW)
        compose.onNodeWithTag(KIDS_BOW_TAG).performTouchInput {
            val middle = Offset(center.x, height * 0.97f)
            val reach = width * 0.36f
            fun at(share: Float) = (PI.toFloat() * (1f + share)).let {
                middle + Offset(cos(it) * reach, sin(it) * reach * 0.7f)
            }
            down(at(0f))
            (1..50).forEach { moveTo(at(liftedAt * it / 50f)) }
            up()
        }
        games.assertSays("rainbow")
        games.pass(ENDS_MS)
        assertDone(Stop.RAINBOW)
    }

    @Test
    fun aPaintThatDoesNotBelongIsNotPouredAndTheColourIsSaidAgain() {
        games.showTheVoyage(stops.at(Stop.PAINTS))
        stops.open(Stop.PAINTS)
        val wanted = stops.market.wanted()
        val other = Paint.entries.first { it !in wanted.from }
        games.touch("$KIDS_POT_TAG${other.ordinal}")
        games.assertSays(wanted.word.value)
        stops.market.mix()
        assertTrue("the mixed colour is not said", games.voice.said.last().any { it.word == wanted.word })
    }

    @Test
    fun theHardestLevelsStillFit() {
        games.progress = Game.entries.fold(Progress()) { all, game ->
            Language.entries.fold(all) { done, language -> done.set(Skill.of(game, language), Step.entries.last()) }
        }
        games.showTheVoyage(Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet() - Stop.FIREWORKS))
        val hard = listOf(Chapter.MARKET, Chapter.SEA, Chapter.MEADOW)
        hard.forEach { chapter ->
            games.touch("${KIDS_WORLD_TAG}${chapter.name.lowercase()}")
            chapter.stops.forEach { stop ->
                stops.open(stop)
                TestShots.take("kids-${stop.name.lowercase()}-hard")
                games.touch(KIDS_HOME_TAG)
            }
        }
    }

    @Test
    fun everyFartherMapOnATabletAndAPhone() {
        val ride = Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet() - Stop.FIREWORKS)
        games.showTheVoyage(ride, widthDp = 1280, heightDp = 800)
        compose.onNodeWithTag("${KIDS_STOP_TAG}rainbow").assertIsDisplayed()
        val chapters = listOf(Chapter.FESTIVAL, Chapter.MARKET, Chapter.SEA, Chapter.MEADOW)
        chapters.forEach { chapter ->
            if (chapter != Chapter.FESTIVAL) games.touch("${KIDS_WORLD_TAG}${chapter.name.lowercase()}")
            TestShots.take("kids-map-${chapter.name.lowercase()}-tablet")
        }
        games.turn(widthDp = 360, heightDp = 800)
        compose.waitForIdle()
        chapters.reversed().forEach { chapter ->
            if (chapter != Chapter.MEADOW) games.touch("${KIDS_WORLD_TAG}${chapter.name.lowercase()}")
            TestShots.take("kids-map-${chapter.name.lowercase()}")
            assertEquals(emptyList<String>(), games.flagsOverPlaces())
        }
    }

    @Test
    fun aLaterRideLooksDifferent() {
        val second = Voyage(ride = 1, train = Stop.BRIDGE, stickers = Stop.entries.toSet())
        games.showTheVoyage(second, widthDp = 1280, heightDp = 800)
        compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()
        TestShots.take("kids-map-harbour-second-ride-tablet")
        stops.open(Stop.TOWER)
        TestShots.take("kids-tower-second-ride-tablet")
        games.touch(KIDS_HOME_TAG)
        games.turn(widthDp = 360, heightDp = 800)
        compose.waitForIdle()
        TestShots.take("kids-map-harbour-second-ride")
    }

    @Test
    fun aColourThatIsBackIsNeverLostWhenItsWorldClosesOnceMore() {
        val second = Voyage(ride = 1, train = Stop.TOWER, stickers = Stop.entries.toSet())
        games.showTheVoyage(second, widthDp = 1280, heightDp = 800)
        stops.open(Stop.TOWER)
        stops.play(Stop.TOWER)
        compose.onNodeWithTag(KIDS_SCENE_TAG).assertIsDisplayed()
        TestShots.take("kids-story-closes-harbour-second-ride-tablet")
        assertEquals(1f, games.voyage.coloured(Chapter.HARBOUR))
        assertEquals(1f, games.voyage.starred[Chapter.HARBOUR.ordinal])
    }
}
