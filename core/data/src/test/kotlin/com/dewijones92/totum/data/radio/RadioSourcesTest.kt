package com.dewijones92.totum.data.radio

import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioChips
import com.dewijones92.totum.innertube.music.RadioMood
import com.dewijones92.totum.innertube.music.RadioSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioSourcesTest {

    private val seed = RadioSeed.forSong("seed")
    private val discover = RadioSeed("seed", "PL-discover", "d")
    private val deepCuts = RadioSeed("seed", "PL-deep", null)
    private val sleep = RadioMood("Sleep", RadioSeed(null, "PL-sleep", "s"))
    private val chips = RadioChips(all = seed, discover = discover, deepCuts = deepCuts, moods = listOf(sleep))

    private fun batch(next: String?, chips: RadioChips = RadioChips.NONE) = RadioBatch(emptyList(), next, chips)

    private fun RadioSources.answering(turn: RadioTurn, next: String?): RadioSources =
        answered(turn, (turn as RadioTurn.Ask).source, batch(next))

    private fun started(next: String? = "t1", turn: Int = 0): RadioSources {
        val fresh = RadioSources.from(seed, turn)
        return fresh.answered(fresh.main(), fresh.all, batch(next, chips))
    }

    private fun kindsAsked(from: RadioSources, variety: RadioVariety, times: Int): List<RadioSourceKind> {
        var sources = from
        return (1..times).map {
            val turn = sources.next(variety) as RadioTurn.Ask
            sources = sources.answering(turn, "more")
            turn.kind
        }
    }

    @Test
    fun `familiar only ever asks for all, and carries on from its last song when that runs out`() {
        assertNull(started().second(RadioVariety.FAMILIAR))
        assertEquals(List(5) { RadioSourceKind.ALL }, kindsAsked(started(), RadioVariety.FAMILIAR, 5))
        assertTrue(started(next = null).next(RadioVariety.FAMILIAR) is RadioTurn.CarryOn)
    }

    @Test
    fun `balanced is half all and shares the rest between discover and deep cuts`() {
        val kinds = kindsAsked(started(), RadioVariety.BALANCED, 8)

        assertEquals(4, kinds.count { it == RadioSourceKind.ALL })
        assertEquals(2, kinds.count { it == RadioSourceKind.DISCOVER })
        assertEquals(2, kinds.count { it == RadioSourceKind.DEEP_CUTS })
    }

    @Test
    fun `adventurous is mostly discover and deep cuts`() {
        val kinds = kindsAsked(started(), RadioVariety.ADVENTUROUS, 10)

        assertEquals(2, kinds.count { it == RadioSourceKind.ALL })
        assertEquals(4, kinds.count { it == RadioSourceKind.DISCOVER })
        assertEquals(4, kinds.count { it == RadioSourceKind.DEEP_CUTS })
    }

    @Test
    fun `the second source of a start depends on where the station began`() {
        assertEquals(RadioSourceKind.DISCOVER, started(turn = 0).second(RadioVariety.BALANCED)?.kind)
        assertEquals(RadioSourceKind.DEEP_CUTS, started(turn = 2).second(RadioVariety.BALANCED)?.kind)
    }

    @Test
    fun `a source that ran dry gives its turn to the other, then to a song further out`() {
        val noDiscover = started(turn = 1).let { it.copy(discover = it.discover?.copy(page = RadioPage.Dry)) }
        val neither = noDiscover.copy(deepCuts = noDiscover.deepCuts?.copy(page = RadioPage.Dry), turn = 1)

        val turn = noDiscover.copy(turn = 1).next(RadioVariety.BALANCED) as RadioTurn.Ask
        assertEquals(RadioSourceKind.DEEP_CUTS, turn.kind)
        assertTrue(neither.next(RadioVariety.BALANCED) is RadioTurn.FurtherOut)
    }

    @Test
    fun `a chosen mood is the only source until it is taken off again`() {
        val tuned = started().tunedTo("Sleep")

        assertEquals(sleep.seed, (tuned.next(RadioVariety.ADVENTUROUS) as RadioTurn.Ask).source.seed)
        assertNull(tuned.second(RadioVariety.ADVENTUROUS))
        assertNull(tuned.tunedTo(null).mood)
        assertNull("a mood YouTube does not offer", started().tunedTo("Polka").mood)
    }

    @Test
    fun `everything about the sources survives being written down`() {
        val before = started(turn = 3).tunedTo("Sleep").let {
            it.copy(
                discover = it.discover?.copy(page = RadioPage.Next("d2")),
                deepCuts = it.deepCuts?.copy(page = RadioPage.Dry),
            )
        }

        val lines = RadioSourcesLines.write(before)

        assertEquals(RadioSourcesLines.COUNT, lines.size)
        assertEquals(before, RadioSourcesLines.read(before.all, lines))
    }

    @Test
    fun `lines that are missing or damaged leave a station with its main source`() {
        val all = RadioSource(seed, RadioPage.Next("t1"))

        assertEquals(RadioSources(all), RadioSourcesLines.read(all, emptyList()))
        val damaged = RadioSourcesLines.write(started().tunedTo("Sleep")).dropLast(1) + "Sleep"
        val read = RadioSourcesLines.read(all, damaged)
        assertNull(read.mood)
        assertEquals(listOf(sleep), read.moods)
    }
}
