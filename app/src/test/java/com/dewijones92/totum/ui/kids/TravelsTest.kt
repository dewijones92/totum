package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Begun
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.InPlace
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Lesson
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Movement
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.resize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TravelsTest {
    private val voice = SilentKidsVoice()
    private val two = Clip(WordId("two"), Language.ENGLISH)
    private val cow = Clip(WordId("cow"), Language.ENGLISH)
    private val settings = KidsSettings(languages = setOf(Language.ENGLISH))
        .leavingOut(two, out = true)
        .leavingOut(cow, out = true)

    private fun travels(recorded: Set<Clip> = emptySet()) = Travels(Voyage(), settings, voice, recorded) {}

    private fun heard() = voice.said.flatten()

    @Test
    fun `a word that was switched off is not said on the journey either, but it is still written`() {
        val travels = travels()
        travels.say("cow")
        travels.turn(Language.ENGLISH)
        travels.voice.say(listOf(cow))
        assertEquals(emptyList<Clip>(), heard())
        assertEquals(cow, travels.clip("cow"))
        travels.say(listOf("cow", "hen"))
        assertEquals(listOf(Clip(WordId("hen"), Language.ENGLISH)), heard())
    }

    @Test
    fun `a sound of Mango's is heard also when its word was switched off`() {
        travels().voice.say(listOf(cow), after = shortArrayOf(1))
        assertEquals(1, voice.before.size)
        assertEquals(emptyList<Clip>(), heard())
    }

    @Test
    fun `counting leaves out the number that was switched off`() {
        val travels = travels()
        (1..3).forEach(travels::count)
        assertEquals(listOf("one", "three").map { Clip(WordId(it), Language.ENGLISH) }, heard())
    }

    @Test
    fun `a word that was switched off is said when the family recorded it`() {
        val travels = travels(recorded = setOf(two, cow))
        travels.say("cow")
        travels.count(2)
        assertEquals(listOf(cow, two), heard())
    }

    private var kept: Voyage? = null

    private fun from(voyage: Voyage) = Travels(voyage, KidsSettings(), voice, emptySet()) { kept = it }

    @Test
    fun `a chapter opens with its scene once, and closes with one`() {
        val travels = from(Voyage(lesson = null))
        travels.arrive(Stop.PATCH, chosen = null)
        val opens = Aside.Opens(Chapter.BIRTHDAY)
        assertEquals(opens, travels.aside)
        travels.told(Aside.Closes(Chapter.BIRTHDAY, was = 0f))
        assertEquals("only the scene that is shown can end", opens, travels.aside)
        travels.told(opens)
        assertNull(travels.aside)
        assertEquals(setOf(Chapter.BIRTHDAY), kept?.told)
        travels.toTheMap()
        travels.arrive(Stop.PATCH, chosen = null)
        assertNull("it is told twice", travels.aside)
        Chapter.BIRTHDAY.stops.forEach { stop ->
            travels.arrive(stop, chosen = null)
            assertNull("a scene in the middle of a chapter", travels.aside)
            travels.finish(Luggage())
        }
        assertEquals(Aside.Closes(Chapter.BIRTHDAY, was = 0.75f), travels.aside)
        assertEquals("the ending is kept before it is told", Stop.DIG, kept?.train)
        assertEquals("the map turns too soon", Chapter.BIRTHDAY, travels.world)
        travels.told(Aside.Closes(Chapter.BIRTHDAY, was = 0.75f))
        assertEquals(Chapter.VALLEY, travels.world)
    }

    @Test
    fun `every world opens and closes, and after the last one the map is back at the first`() {
        val travels = from(Voyage(lesson = null))
        Stop.entries.forEach { stop ->
            travels.arrive(stop, chosen = null)
            assertEquals(stop.beginsItsChapter, travels.aside != null)
            (travels.aside as? Aside.Story)?.let(travels::told)
            travels.finish(Luggage())
            assertEquals(stop.chapter.takeIf { stop.endsItsChapter }, (travels.aside as? Aside.Closes)?.chapter)
            (travels.aside as? Aside.Story)?.let(travels::told)
        }
        assertEquals(1, kept?.ride)
        assertEquals(Chapter.entries.first(), travels.world)
        assertEquals(Chapter.entries.toSet(), Chapter.entries.filter { travels.voyage.coloured(it) == 1f }.toSet())
    }

    @Test
    fun `a world that closes knows how much of its colour was there before`() {
        val all = Stop.entries.toSet()
        val byHand = Voyage().openedAt(Stop.PARTY)
        val nearly = byHand.copy(stickers = all - Stop.PARTY)
        listOf(byHand to 0.2f, nearly to 0.75f, byHand.copy(stickers = all) to 1f).forEach { (voyage, was) ->
            val travels = from(voyage)
            travels.arrive(Stop.PARTY, chosen = null)
            travels.finish(Luggage())
            assertEquals(Aside.Closes(Chapter.BIRTHDAY, was), travels.aside)
        }
    }

    @Test
    fun `a place that was done before ends without a scene`() {
        val travels = from(Voyage(lesson = null, train = Stop.BAKERY, stickers = Stop.entries.toSet()))
        travels.arrive(Stop.PARTY, chosen = null)
        travels.finish(Luggage())
        assertNull(travels.aside)
    }

    @Test
    fun `lessons that are left wait for the next visit and are not in the way of the evening`() {
        val travels = from(Voyage())
        assertEquals(Lesson.FLOWERS, travels.lesson)
        assertFalse(travels.busy)
        travels.learnt(Lesson.FLOWERS)
        assertEquals(Lesson.CLOUDS, travels.lesson)
        travels.toTheMap()
        assertNull(travels.lesson)
        assertEquals("the next visit has no lessons", Lesson.CLOUDS, kept?.lesson)
    }

    @Test
    fun `every place has its tune`() {
        val travels = from(Voyage(lesson = null))
        assertEquals(Tune.MAP, travels.tune)
        travels.arrive(Stop.PATCH, chosen = null)
        assertEquals(Tune.BIRTHDAY, travels.tune)
        travels.dances = true
        travels.told(Aside.Opens(Chapter.BIRTHDAY))
        assertEquals(Tune.PARTY, travels.tune)
        travels.dances = false
        travels.toTheMap()
        assertEquals(Tune.MAP, travels.tune)
    }

    @Test
    fun `an own tune is kept, and only the places that make their own music are without a tune`() {
        val travels = from(Voyage(lesson = null))
        travels.composed(listOf(4, 1, 0))
        assertEquals(listOf(4, 1, 0), kept?.ownTune)
        val quiet = Stop.entries.filter { stop ->
            travels.changes { it.copy(train = stop).toldOf(stop.chapter) }
            travels.arrive(stop, chosen = null)
            travels.tune == null
        }
        assertEquals(Chapter.MEADOW.stops + Stop.FIREWORKS, quiet)
    }

    @Test
    fun `the train sets off on a ride, each one another, and the place opens when it arrives`() {
        val travels = from(Voyage(lesson = null, train = Stop.BAKERY))
        travels.setOff(Language.WELSH)
        assertEquals(Stop.BAKERY, travels.ride?.to)
        assertNull(travels.stop)
        assertEquals(Language.WELSH, travels.language)
        assertEquals(1, kept?.rides)
        assertEquals(Tune.BIRTHDAY, travels.tune)
        travels.arrive(Stop.BAKERY, travels.language)
        assertNull(travels.ride)
        assertEquals(Stop.BAKERY, travels.stop)
    }

    @Test
    fun `a ride that is left counts as no place`() {
        val travels = from(Voyage(lesson = null, train = Stop.BAKERY))
        travels.setOff(chosen = null)
        travels.toTheMap()
        assertNull(travels.ride)
        assertEquals(false, travels.busy)
        assertEquals(Stop.BAKERY, travels.voyage.train)
    }

    @Test
    fun `a touch on the train goes on to the next ride, but the way to the party is flown from the map`() {
        val travels = from(Voyage(lesson = null, train = Stop.PATCH))
        travels.arrive(Stop.PATCH, chosen = null)
        travels.finish(Luggage(), drivesOn = true)
        assertEquals(Stop.BAKERY, travels.ride?.to)
        travels.arrive(Stop.FLIGHT, chosen = null)
        travels.changes { it.copy(train = Stop.FLIGHT) }
        travels.finish(Luggage(), drivesOn = true)
        assertNull(travels.ride)
        assertEquals(Stop.PARTY, travels.voyage.train)
    }

    @Test
    fun `what was made is kept at once, and home counts it as done, once`() {
        var finished = 0
        val grows = Grows { finished++ }
        val travels = Travels(Voyage(lesson = null, train = Stop.DIG), KidsSettings(), voice, emptySet(), grows) {
            kept = it
        }
        travels.arrive(Stop.DIG, chosen = null)
        val before = finished
        travels.makes(Luggage())
        assertEquals(setOf(Stop.DIG), kept?.stickers)
        assertEquals("the place on the screen is still the same", Stop.DIG, travels.stop)
        assertEquals(Stop.DIG, travels.voyage.train)
        travels.composed(listOf(4, 1, 0))
        assertEquals("a tune kept later loses the place", setOf(Stop.DIG), kept?.stickers)
        assertEquals(listOf(4, 1, 0), kept?.melody)
        travels.toTheMap()
        assertNull(travels.stop)
        assertEquals(Stop.BONES, travels.voyage.train)
        assertEquals(before + 1, finished)
    }

    @Test
    fun `how a place went is noted only while it is played, and not under the scene that opens it`() {
        var goes = Progress().resize(Movement.WIPE, Step.THIRD, setOf(Language.ENGLISH))
        val grows = Grows({ goes }, setOf(Language.ENGLISH)) { goes = it(goes) }
        val travels = Travels(Voyage(lesson = null, train = Stop.DIG), KidsSettings(), voice, emptySet(), grows) {}
        travels.happens(InPlace.MISS)
        travels.arrive(Stop.DIG, chosen = null)
        assertEquals(Step.THIRD, travels.size)
        travels.happens(InPlace.MISS)
        assertEquals("a touch on the scene is no miss", Begun(Step.THIRD), goes.begun[Stop.DIG])
        travels.told(Aside.Opens(Chapter.VALLEY))
        travels.happens(InPlace.TOUCH)
        travels.happens(InPlace.HELP)
        assertEquals(Step.SECOND, goes.sizes[Movement.WIPE]?.step)
        travels.toTheMap()
        travels.arrive(Stop.DIG, chosen = null)
        assertEquals("the place that was left is another size now", Step.THIRD, travels.size)
        travels.finish(travels.voyage.luggage)
        assertEquals(emptyMap<Stop, Begun>(), goes.begun)
        travels.arrive(Stop.DIG, chosen = null)
        assertEquals(Step.SECOND, travels.size)
    }
}
