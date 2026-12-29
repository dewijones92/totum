package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.SendingWalk
import com.dewijones92.totum.playback.cast.WantedThere
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ThePiRemembersWhatADeviceRefusedTest {

    private val dir = Files.createTempDirectory("pi-refused").toFile()
    private val kept = File(dir, "data/refused.json")
    private val song = File(dir, "song.mp3").apply { writeBytes(ByteArray(SONG_BYTES) { (it % 251).toByte() }) }

    @After
    fun tidy() {
        dir.deleteRecursively()
    }

    /** Each call is the Pi after one more start. */
    private fun afterAStart(): SendingWalk {
        val port = TestPorts.free()
        val streams = PiStreams(
            ProcessedSound("ffmpeg-not-run") { null },
            "http://127.0.0.1:$port",
            port,
            refusals = FileMemoryStore(kept),
        )
        val item = CastItem("song", song.path, listening = true, durationMs = 60_000)
        val wanted = WantedThere(item, "A test TV", CastFormat.HLS, TakesFiles { TakesFile.As(it.type) })
        return streams.walk(PiCastTv("A test TV") { null }, wanted, SoundSettings())
    }

    private fun SendingWalk.load(): CastLoad = checkNotNull(load("A test song", startAtMs = 0))

    private fun CastLoad.refused(): CastLoad = (checkNotNull(ifRefused).invoke(0) as NextWay.Go).what

    @Test
    fun `what a device refused while another way played goes later after a restart too`() {
        val original = afterAStart().load()
        assertTrue(original.url, original.url.endsWith("/original.mp3"))
        val pieces = original.refused()
        checkNotNull(pieces.ifItPlays).invoke(emptyList())

        assertTrue("it is kept in the Pi's data folder", kept.isFile)
        assertEquals(pieces.url.substringAfterLast('/'), afterAStart().load().url.substringAfterLast('/'))
    }

    @Test
    fun `a file that cannot be read or written costs the memory and nothing else`() {
        kept.mkdirs()

        val store = FileMemoryStore(kept)
        store.save("{}")

        assertNull(store.load())
        assertTrue(afterAStart().load().url.endsWith("/original.mp3"))
    }

    private companion object {
        const val SONG_BYTES = 8_192
    }
}
