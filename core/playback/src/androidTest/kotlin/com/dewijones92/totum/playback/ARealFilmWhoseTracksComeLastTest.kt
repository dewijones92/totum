package com.dewijones92.totum.playback

import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ARealFilmWhoseTracksComeLastTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Ranged(val size: Long, val parts: List<Pair<Long, ByteArray>>) : AutoCloseable {
        private val listener = ServerSocket(0)
        val requests = CopyOnWriteArrayList<String>()
        val zeroBytesServed = AtomicLong()
        val url = "http://127.0.0.1:${listener.localPort}/film.mkv"

        init {
            thread(isDaemon = true, name = "ranged-http") {
                while (!listener.isClosed) {
                    val client = runCatching { listener.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { serve(client) } }
                }
            }
        }

        private fun serve(client: Socket) = client.use {
            val head = StringBuilder()
            val input = client.getInputStream()
            while (!head.endsWith("\r\n\r\n")) {
                val byte = input.read()
                if (byte < 0) return
                head.append(byte.toChar())
            }
            val range = RANGE.find(head)
            val start = range?.groupValues?.get(1)?.toLong() ?: 0L
            requests += "from $start"
            val out = client.getOutputStream()
            val status = if (range == null) "200 OK" else "206 Partial Content"
            out.write(
                (
                    "HTTP/1.1 $status\r\nAccept-Ranges: bytes\r\nContent-Length: ${size - start}\r\n" +
                        "Content-Range: bytes $start-${size - 1}/$size\r\nConnection: close\r\n\r\n"
                    ).toByteArray(),
            )
            var at = start
            val chunk = ByteArray(CHUNK)
            try {
                while (at < size) {
                    val count = minOf(CHUNK.toLong(), size - at).toInt()
                    fill(chunk, at, count)
                    out.write(chunk, 0, count)
                    out.flush()
                    at += count
                }
            } catch (_: IOException) {
                requests += "closed by the client at $at"
            }
        }

        private fun fill(target: ByteArray, at: Long, count: Int) {
            target.fill(0, 0, count)
            var fromParts = 0
            parts.forEach { (partAt, bytes) ->
                val from = maxOf(at, partAt)
                val to = minOf(at + count, partAt + bytes.size)
                if (from < to) {
                    System.arraycopy(bytes, (from - partAt).toInt(), target, (from - at).toInt(), (to - from).toInt())
                    fromParts += (to - from).toInt()
                }
            }
            zeroBytesServed.addAndGet((count - fromParts).toLong())
        }

        override fun close() = listener.close()

        private companion object {
            val RANGE = Regex("(?i)range: *bytes=(\\d+)-")
            const val CHUNK = 64 * 1024
        }
    }

    @Test
    fun theTotumChainFindsTheVideoAndAudioOfTheRealFilmFromItsHeadAndItsEnd() {
        val args = InstrumentationRegistry.getArguments()
        val dir = File(context.cacheDir, "real-late-tracks")
        val head = File(dir, "head.bin")
        val tail = File(dir, "tail.bin")
        val size = args.getString("realMkvSize")?.toLong()
        val tailAt = args.getString("realMkvTailAt")?.toLong()
        assumeTrue("no replica of the real film was pushed", head.exists() && tail.exists() && size != null)
        assumeTrue("no tail position was given", tailAt != null)

        Ranged(size!!, listOf(0L to head.readBytes(), tailAt!! to tail.readBytes())).use { server ->
            val pool = Executors.newSingleThreadExecutor()
            val mimes = try {
                pool.submit<List<String>> {
                    val extractor = MediaExtractorCompat(totumExtractors(), DefaultDataSource.Factory(context))
                    try {
                        extractor.setDataSource(Uri.parse(server.url), 0)
                        (0 until extractor.trackCount).map {
                            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
                        }
                    } finally {
                        extractor.release()
                    }
                }.get(TIMEOUT_S, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }

            android.util.Log.i(
                "dewidebug",
                "real film: tracks=$mimes requests=${server.requests} zero-filled bytes served=${server.zeroBytesServed}",
            )
            assertTrue("no video track in $mimes", mimes.any { it.startsWith("video/") })
            assertTrue("no audio track in $mimes", mimes.any { it.startsWith("audio/") })
            val starts = server.requests.filter { it.startsWith("from ") }.map { it.removePrefix("from ").toLong() }
            assertTrue(
                "the second request should start at the Tracks, the third back at the first Cluster: $starts",
                starts.size >= REQUESTS_OF_THE_DETOUR && starts[1] >= tailAt && starts[2] < HEAD_BYTES,
            )
        }
    }

    private companion object {
        const val TIMEOUT_S = 60L
        const val REQUESTS_OF_THE_DETOUR = 3
        const val HEAD_BYTES = 4L * 1024 * 1024
    }
}
