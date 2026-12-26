package com.dewijones92.totum.ui.kids

import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Friend
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.MOST_FRIENDS
import com.dewijones92.totum.kids.Picture
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaltTest {
    private val drawn = listOf("dinosaur", "cat", "egg")
        .map { Words[WordId(it)] }
        .map { Picture(it, it.pictures.first()) }
    private val round = ListenRound(Language.WELSH, drawn, heard = listOf(0, 1, 2))
    private val everybody = drawn.map { Friend(it.drawn, Clip(it.word.id, Language.WELSH)) }

    @Test
    fun `the train keeps its load on the way and is empty once everybody got off`() = runTest {
        val halt = Halt()
        halt.depart(round, everybody, room = 6, moves = true)
        val trip = checkNotNull(halt.travelling)
        assertEquals(drawn.map { it.drawn }, halt.aboard)
        assertEquals(Place.VALLEY, halt.place)
        trip.way.snapTo(Trip.INSIDE)
        assertEquals("inside the hill the meadow comes", Place.MEADOW, halt.place)
        assertEquals(drawn.map { it.drawn }, halt.aboard)
        trip.hopped.snapTo(0.1f)
        assertEquals(listOf(null, null, null), halt.aboard)
        trip.skip()
        assertNull(halt.travelling)
        assertEquals(everybody, halt.friends)
    }

    @Test
    fun `whoever finds no room stays aboard`() {
        val halt = Halt()
        halt.depart(round, everybody, room = 2, moves = false)
        assertNull("with animations off nobody travels", halt.travelling)
        assertEquals(everybody.take(2), halt.friends)
        assertEquals(listOf(null, null, drawn[2].drawn), halt.aboard)
        assertEquals(Place.MEADOW, halt.place)
    }

    @Test
    fun `where the meadow stands when the train arrives is where it stands without a journey`() = runTest {
        val halt = Halt()
        halt.depart(round, everybody, room = 6, moves = true)
        val trip = checkNotNull(halt.trip)
        trip.way.snapTo(Trip.WAY)
        assertEquals(0f, trip.travelled(trip.scene + 1), 0f)
        trip.skip()
        assertEquals(0f, trip.travelled(trip.scene + 1), 0f)
    }

    @Test
    fun `the whole journey is over within eight seconds of the last touch`() {
        assertTrue(STANDS_MS + Trip.ROLLS_MS + Trip.HOPS_MS <= 8_000)
    }

    @Test
    fun `the meadow never holds so many that one is hard to touch`() {
        assertEquals(4, roomFor(320.dp))
        assertEquals(5, roomFor(360.dp))
        assertEquals(MOST_FRIENDS, roomFor(1200.dp))
        assertEquals("never none", 1, roomFor(40.dp))
    }

    @Test
    fun `of several alike one gets off`() =
        assertEquals(listOf(null, "🦆"), stillAboard(listOf("🦆", "🦆"), leaving = listOf("🦆")))
}
