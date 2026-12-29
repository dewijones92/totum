package com.dewijones92.totum.cli.serve.cast.receivers

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** Hears what comes out of the receiver, in blocks of 20 ms, and knows the pitches of the test sounds. */
internal class Ear private constructor(private val sound: InputStream, private val letGo: () -> Unit) : AutoCloseable {

    class Block(val atMs: Long, val pitch: Int?) {
        val endsMs: Long get() = atMs + BLOCK_MS
    }

    private val heard = mutableListOf<Block>()

    @Volatile
    var jumps = 0
        private set

    init {
        thread(name = "ear", isDaemon = true) { listen() }
    }

    fun since(fromMs: Long): List<Block> = synchronized(heard) { heard.filter { it.atMs >= fromMs } }

    /** The blocks follow each other by their number of samples. A hole in what is delivered moves the clock on. */
    private fun listen() {
        val bytes = ByteArray(BLOCK * BYTES)
        val source = DataInputStream(sound.buffered(BLOCK * BYTES))
        var at = 0L
        try {
            while (true) {
                source.readFully(bytes)
                val now = System.currentTimeMillis() - BLOCK_MS
                if (at == 0L || now - at > A_HOLE_MS) {
                    if (at != 0L) jumps++
                    at = now
                }
                val block = Block(at, pitchOf(bytes))
                synchronized(heard) { heard += block }
                at += BLOCK_MS
            }
        } catch (_: IOException) {
            return
        }
    }

    override fun close() {
        letGo()
        runCatching { sound.close() }
    }

    companion object {
        const val BLOCK_MS = 20L
        private const val RATE = 48_000
        private const val BYTES = 2
        private const val BLOCK = RATE / 1000 * BLOCK_MS.toInt()
        private const val A_HOLE_MS = 300L
        private const val FULL = 32_768.0
        private const val QUIET = 0.003
        private const val MOST_OF_IT = 0.6
        val PITCHES = listOf(440, 880)

        /** The sound comes over a pipe from PulseAudio, or from the small app in `tools/ci/receivers/ear`. */
        fun of(where: String?): Ear? = when {
            where == null -> null
            where == "pulse" -> ProcessBuilder(
                "parec",
                "--device=@DEFAULT_MONITOR@",
                "--format=s16le",
                "--rate=$RATE",
                "--channels=1",
                "--latency-msec=$BLOCK_MS",
            ).redirectError(ProcessBuilder.Redirect.INHERIT).start().let { Ear(it.inputStream, it::destroy) }
            else -> Socket("127.0.0.1", where.toInt()).let { Ear(it.getInputStream(), it::close) }
        }

        internal fun pitchOf(bytes: ByteArray): Int? {
            val samples = DoubleArray(bytes.size / BYTES) { n ->
                ((bytes[n * BYTES + 1].toInt() shl Byte.SIZE_BITS) or (bytes[n * BYTES].toInt() and 0xFF)) / FULL
            }
            val loudness = sqrt(samples.sumOf { it * it } / samples.size)
            if (loudness < QUIET) return null
            return PITCHES.firstOrNull { partOf(samples, it) > MOST_OF_IT * loudness }
        }

        /** Goertzel: how loud this one pitch is. */
        private fun partOf(samples: DoubleArray, pitch: Int): Double {
            val turn = 2 * cos(2 * PI * pitch / RATE)
            var before = 0.0
            var beforeThat = 0.0
            for (sample in samples) {
                val now = sample + turn * before - beforeThat
                beforeThat = before
                before = now
            }
            val power = before * before + beforeThat * beforeThat - turn * before * beforeThat
            return sqrt(2 * power.coerceAtLeast(0.0)) / samples.size
        }
    }
}
