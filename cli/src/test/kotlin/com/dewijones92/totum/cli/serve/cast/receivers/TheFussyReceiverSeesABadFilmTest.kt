package com.dewijones92.totum.cli.serve.cast.receivers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class TheFussyReceiverSeesABadFilmTest {

    @Before
    fun theMediaIsHere() = assumeTrue("no media was made for this", System.getenv("TOTUM_FUSSY_MEDIA") != null)

    private fun wrongWith(file: String): String? {
        val path = File(wanted("TOTUM_FUSSY_MEDIA"), file).path
        return Watched.whatIsWrong(path, Looked.at(path), seconds = 6.0)
    }

    @Test
    fun `a film that stands still, is silent, has no sound or is cut short is told from a good one`() {
        assertEquals(null, wrongWith("h264-aac.mp4"))
        assertEquals("the picture stands still", wrongWith("bad-still.mp4"))
        assertSays("the sound is silent", "bad-silent.mp4")
        assertEquals("there is no sound", wrongWith("bad-no-sound.mp4"))
        assertSays("s of picture, not 6.0s", "bad-half-a-picture.mp4")
        assertSays("s of sound, not 6.0s", "bad-half-a-sound.mp4")
    }

    private fun assertSays(words: String, file: String) {
        val wrong = wrongWith(file).orEmpty()
        assertTrue("$file: $wrong", words in wrong)
    }
}
