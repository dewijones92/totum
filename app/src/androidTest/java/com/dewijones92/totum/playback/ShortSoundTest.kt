package com.dewijones92.totum.playback

import android.media.MediaPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.kids.AssetKidsVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShortSoundTest {

    private class Watched : MediaPlayer() {
        var letGo = 0

        override fun release() {
            letGo++
            super.release()
        }
    }

    @Test
    fun aPlayerThatCannotStartIsLetGo() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val nonsense = File.createTempFile("no-sound", ".mp3", cache)
        nonsense.writeText("this is no sound")
        val made = mutableListOf<Watched>()
        val sound = ShortSound(AssetKidsVoice.SPOKEN) { Watched().also(made::add) }

        val started = sound.start(
            open = { nonsense.inputStream().use { setDataSource(it.fd) } },
            over = {},
            broken = { _, _, _ -> },
        )
        nonsense.delete()

        assertTrue("it started: $started", started.isFailure)
        assertEquals(listOf(1), made.map { it.letGo })
    }
}
