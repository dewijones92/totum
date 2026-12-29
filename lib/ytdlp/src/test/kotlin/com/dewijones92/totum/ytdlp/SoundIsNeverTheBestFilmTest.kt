package com.dewijones92.totum.ytdlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundIsNeverTheBestFilmTest {

    @Test
    fun `the sound by itself is asked for and nothing else`() {
        assertEquals("ba", SoundSelector.byItself(null))
        assertEquals("ba[language^=en]/ba", SoundSelector.byItself("en"))
    }

    @Test
    fun `where a film must do, every step is a low one and the last is the smallest there is`() {
        listOf(null, "en").forEach { language ->
            val steps = SoundSelector.inTheSmallestFilm(language).split('/')

            assertEquals("w", steps.last())
            steps.dropLast(1).forEach { assertTrue(it, Regex("""b\[height<=(144|240|360|480)].*""").matches(it)) }
        }
    }
}
