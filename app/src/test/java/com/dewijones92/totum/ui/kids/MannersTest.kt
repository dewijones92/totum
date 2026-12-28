package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Album
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.Feeling
import com.dewijones92.totum.kids.Festival
import com.dewijones92.totum.kids.NightMarket
import com.dewijones92.totum.kids.WordSet
import com.dewijones92.totum.kids.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MannersTest {

    @Test
    fun `every manner ends where the picture rests`() = Manner.entries.forEach { manner ->
        val nearlyThere = poseOf(manner, moved = 0.9999f, seconds = 0f, seed = 0)
        val atRest = poseOf(manner, moved = 1f, seconds = 0f, seed = 0)
        assertEquals("$manner x", atRest.x, nearlyThere.x, CLOSE)
        assertEquals("$manner y", atRest.y, nearlyThere.y, CLOSE)
        assertEquals("$manner tilt", atRest.tilt, nearlyThere.tilt, CLOSE)
        assertEquals("$manner wide", atRest.wide, nearlyThere.wide, CLOSE)
        assertEquals("$manner tall", atRest.tall, nearlyThere.tall, CLOSE)
    }

    @Test
    fun `every picture that a game shows is in the app`() {
        val shown = Words.all.filter { it.set != WordSet.NUMBERS }.flatMap { it.pictures } + CountRound.COUNTED + "🏠"
        val fetched = shown - KidsPictures.OWN.keys - MANGO_DRAWN
        val missing = fetched.filterNot { File("src/main/assets/${KidsPictures.fileOf(it)}").exists() }
        assertTrue("no picture for $missing", missing.isEmpty())
    }

    @Test
    fun `every picture of the story is in the app`() {
        val worlds = Chapter.entries.map { it.look }.flatMap { look ->
            val told = (look.scenes.opens + look.scenes.closes).map { it.drawn }
            told + look.scenes.guests + look.scenes.made + look.drawn + look.land.afloat + look.land.landmark +
                listOfNotNull(look.land.grows)
        }
        val album = Chapter.entries.flatMap(Album::page).map { it.drawn }.filter { it != Album.THE_CAKE }
        val feelings = Feeling.entries.flatMap { listOf(it.drawn, it.helps) } + NightMarket.OTHERS
        val shown = (worlds + album + feelings + Festival.GUESTS.map { it.drawn }).toSet() - KidsPictures.OWN.keys
        val missing = shown.filterNot { File("src/main/assets/${KidsPictures.fileOf(it)}").exists() }
        assertTrue("no picture for $missing", missing.isEmpty())
    }

    private companion object {
        const val CLOSE = 0.01f
    }
}
