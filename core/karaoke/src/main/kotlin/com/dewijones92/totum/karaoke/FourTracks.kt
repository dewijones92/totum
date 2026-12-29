package com.dewijones92.totum.karaoke

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The parts of a song side by side in one sound file. One file has one clock, so the parts cannot drift apart,
 * whatever the player does (ADR 322).
 */
public object FourTracks {
    public const val CHANNELS: Int = 4
    public const val VOICE: Int = 0
    public const val PIANO_LEFT: Int = 1
    public const val PIANO_RIGHT: Int = 2
    public const val GUIDE: Int = 3

    internal const val HEADER_BYTES = 44
    internal const val FRAME_BYTES = CHANNELS * Short.SIZE_BYTES

    public fun bytesFor(samples: Int): Long = HEADER_BYTES + samples.toLong() * FRAME_BYTES
}

/** Writes [FourTracks], each part in the pieces the page has it in. A part that is never put stays silent. */
public class FourTracksWriter(file: File, sampleRate: Int, private val samples: Int) : Closeable {
    private val opened = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val frames: ByteBuffer = opened.channel
        .map(FileChannel.MapMode.READ_WRITE, 0, FourTracks.bytesFor(samples))
        .order(ByteOrder.LITTLE_ENDIAN)
    private val blend = (sampleRate * BLEND_SECONDS).toInt()

    init {
        writeHeader(sampleRate)
    }

    /**
     * Puts [sound], of [channels] channels, from sample [from] on. Where it overlaps the piece before it, which ended
     * at [before], one goes over into the other in the middle of the overlap.
     */
    public fun put(part: SongPart, sound: ShortArray, channels: Int, from: Int, before: Int = from) {
        val middle = (from + before) / 2
        val blendFrom = maxOf(from, middle - blend / 2)
        val blendUntil = minOf(before, middle + blend / 2)
        val until = minOf(samples, from + sound.size / channels)
        for (at in blendFrom until until) {
            val new = if (at >= blendUntil) 1f else (at - blendFrom + 1f) / (blendUntil - blendFrom + 1f)
            put(part, at, sound, (at - from) * channels, channels, new)
        }
    }

    private fun put(part: SongPart, frame: Int, sound: ShortArray, at: Int, channels: Int, new: Float) {
        val left = sound[at].toInt()
        val right = if (channels > 1) sound[at + 1].toInt() else left
        when (part) {
            SongPart.VOICE -> put(frame, FourTracks.VOICE, (left + right) / 2, new)
            SongPart.GUIDE -> put(frame, FourTracks.GUIDE, (left + right) / 2, new)
            SongPart.PIANO -> {
                put(frame, FourTracks.PIANO_LEFT, left, new)
                put(frame, FourTracks.PIANO_RIGHT, right, new)
            }
        }
    }

    private fun put(frame: Int, channel: Int, value: Int, new: Float) {
        val at = FourTracks.HEADER_BYTES + frame * FourTracks.FRAME_BYTES + channel * Short.SIZE_BYTES
        val mixed = if (new >= 1f) value else Math.round(value * new + frames.getShort(at) * (1 - new))
        frames.putShort(at, mixed.toShort())
    }

    private fun writeHeader(sampleRate: Int) {
        val sound = samples * FourTracks.FRAME_BYTES
        frames.put("RIFF".toByteArray()).putInt(FourTracks.HEADER_BYTES - RIFF_START + sound)
        frames.put("WAVEfmt ".toByteArray()).putInt(FORMAT_BYTES)
        frames.putShort(PLAIN_SAMPLES).putShort(FourTracks.CHANNELS.toShort())
        frames.putInt(sampleRate).putInt(sampleRate * FourTracks.FRAME_BYTES)
        frames.putShort(FourTracks.FRAME_BYTES.toShort()).putShort(Short.SIZE_BITS.toShort())
        frames.put("data".toByteArray()).putInt(sound)
    }

    override fun close(): Unit = opened.close()

    private companion object {
        const val RIFF_START = 8
        const val FORMAT_BYTES = 16
        const val PLAIN_SAMPLES: Short = 1
        const val BLEND_SECONDS = 0.01f
    }
}

public enum class SongPart { VOICE, PIANO, GUIDE }
