package com.dewijones92.totum.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

class FourTracksWriterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "song.tracks.wav") }

    private fun written(samples: Int, put: (FourTracksWriter) -> Unit): List<List<Int>> {
        FourTracksWriter(file, RATE, samples).use(put)
        val sound = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        sound.position(FourTracks.HEADER_BYTES)
        return List(samples) { List(FourTracks.CHANNELS) { sound.short.toInt() } }
    }

    private fun steady(samples: Int, value: Int) = ShortArray(samples) { value.toShort() }

    @Test
    fun `it is a sound file with four channels that others can read`() {
        written(RATE) { it.put(SongPart.VOICE, steady(RATE, 5), channels = 1, from = 0) }

        AudioSystem.getAudioInputStream(file).use {
            assertEquals(AudioFormat.Encoding.PCM_SIGNED, it.format.encoding)
            assertEquals(4, it.format.channels)
            assertEquals(RATE.toFloat(), it.format.sampleRate)
            assertEquals(RATE.toLong(), it.frameLength)
        }
        assertEquals(FourTracks.bytesFor(RATE), file.length())
    }

    @Test
    fun `each part stands in its own channel, and one that is missing is silent`() {
        val frames = written(2) {
            it.put(SongPart.VOICE, shortArrayOf(10, 20), channels = 1, from = 0)
            it.put(SongPart.PIANO, shortArrayOf(1, 2, 3, 4), channels = 2, from = 0)
        }

        assertEquals(listOf(listOf(10, 1, 2, 0), listOf(20, 3, 4, 0)), frames)
    }

    @Test
    fun `pieces join in the middle of their overlap, without a gap or a step`() {
        val overlap = RATE / 2
        val first = steady(RATE, 1_000)
        val second = steady(RATE, 2_000)

        val voice = written(2 * RATE - overlap) {
            it.put(SongPart.VOICE, first, channels = 1, from = 0)
            it.put(SongPart.VOICE, second, channels = 1, from = RATE - overlap, before = RATE)
        }.map { it[FourTracks.VOICE] }

        assertTrue(voice.zipWithNext().all { (one, next) -> next in one..one + 20 })
        val middle = RATE - overlap / 2
        assertEquals(1_000, voice[middle - RATE / 100])
        assertEquals(2_000, voice[middle + RATE / 100])
        assertEquals(2_000, voice.last())
    }

    @Test
    fun `what a piece has after the end of the song is left out`() {
        assertEquals(3, written(3) { it.put(SongPart.GUIDE, steady(9, 7), channels = 1, from = 1) }.size)
    }

    private companion object {
        const val RATE = 8_000
    }
}
