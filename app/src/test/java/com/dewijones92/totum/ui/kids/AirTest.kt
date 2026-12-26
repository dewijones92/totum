package com.dewijones92.totum.ui.kids

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.dewijones92.totum.theme.KidsInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AirTest {
    private val everyAir = listOf(false, true).flatMap { night -> Weather.entries.map { Air(night, it) } }

    private fun contrast(one: Color, other: Color): Float {
        val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun `the name of the language is easy to read in every place and weather`() = Place.entries.forEach { place ->
        everyAir.forEach { air ->
            val land = landOf(place, air)
            (land.sky + land.far + land.mid + land.near + land.leaf + land.cloud).forEach { behind ->
                val seen = contrast(KidsInk, KIDS_PAPER.compositeOver(behind))
                assertTrue("only $seen to one in $place, $air", seen >= EASY_TO_READ)
            }
        }
    }

    @Test
    fun `now and then one passes, and the next time another`() {
        fun seen(first: Int) = (0 until MINUTES * 60).mapNotNull { passing(Place.MEADOW, first, it.toFloat())?.drawn }
        assertNull("nobody passes as the games open", passing(Place.MEADOW, first = 0, seconds = 4f))
        assertEquals(whoPasses(Place.MEADOW), seen(first = 0).distinct())
        assertEquals(whoPasses(Place.MEADOW)[1], seen(first = 1).first())
        assertTrue("somebody is always about", seen(first = 0).size < MINUTES * 60 / 2)
    }

    @Test
    fun `whoever passes has a picture in the app`() {
        val missing = Place.entries.flatMap(::whoPasses)
            .filterNot { File("src/main/assets/${KidsPictures.fileOf(it)}").exists() }
        assertTrue("no picture for $missing", missing.isEmpty())
    }

    private companion object {
        const val EASY_TO_READ = 7f
        const val MINUTES = 5
    }
}
