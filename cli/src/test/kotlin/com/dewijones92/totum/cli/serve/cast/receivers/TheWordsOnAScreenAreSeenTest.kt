package com.dewijones92.totum.cli.serve.cast.receivers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Graphics2D
import java.awt.image.BufferedImage

class TheWordsOnAScreenAreSeenTest {

    private fun words(draw: Graphics2D.() -> Unit): Double {
        val image = BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB)
        val pen = image.createGraphics()
        pen.color = Color(0, 170, 0)
        pen.fillRect(0, 0, 640, 720)
        pen.draw()
        pen.dispose()
        return Shot(image).wordsIn(WHERE_WORDS_ARE)
    }

    private fun Graphics2D.aWord(colour: Color) {
        color = Color.BLACK
        fillRect(290, 520, 350, 45)
        color = colour
        fillRect(300, 530, 330, 25)
    }

    private fun Graphics2D.theBarOfALauncher() {
        color = Color.WHITE
        fillRect(0, 660, 1280, 60)
    }

    @Test
    fun `white or yellow words over the film are seen`() {
        assertEquals(0.0, words {}, 0.0)
        assertTrue(words { aWord(Color.WHITE) } > WORDS_SHARE)
        assertTrue(words { aWord(Color.YELLOW) } > WORDS_SHARE)
    }

    @Test
    fun `the white bar of a launcher below the film is not a word, and hides none`() {
        assertEquals(0.0, words { theBarOfALauncher() }, 0.0)
        val both = words {
            aWord(Color.WHITE)
            theBarOfALauncher()
        }
        assertEquals(words { aWord(Color.WHITE) }, both, 0.0)
    }
}
