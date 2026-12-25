package com.dewijones92.totum.ytdlp.contract

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

internal const val NOTHING_NEW: String = "brought no new byte"
private const val ATTEMPT_MS = 90_000L

internal fun YtDlpEngine.fetching(url: String, ended: (DownloadEvent) -> Unit): Unit = runBlocking {
    val dir = Files.createTempDirectory("totum-weak").toFile()
    try {
        val request = DownloadRequest(HttpUrl.of(url), dir, formatId = "b")
        ended(withTimeout(ATTEMPT_MS) { download(request).last() })
    } finally {
        dir.deleteRecursively()
    }
}

internal fun assertCutOff(end: DownloadEvent) {
    val reason = (end as? DownloadEvent.Failed)?.reason
    assertTrue("a dead link ended as $end", reason is ExtractionResult.Failure.Network)
    assertTrue("it must say why: $reason", NOTHING_NEW in reason.toString())
}

internal class WeakLinkServer(
    private val goesOnFromAPlace: Boolean = true,
    private val bytesBeforeTheCut: (fetch: Int) -> Int?,
) : AutoCloseable {

    val weakFetches = AtomicInteger()
    val asked = CopyOnWriteArrayList<String>()

    private val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))

    init {
        inBackground {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                inBackground { runCatching { client.use(::answer) } }
            }
        }
    }

    fun url(path: String): String = "http://127.0.0.1:${socket.localPort}/$path"

    private fun answer(client: Socket) {
        val lines = client.getInputStream().bufferedReader().let { reader ->
            generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.toList()
        }
        val path = lines.first().split(' ')[1].removePrefix("/")
        val from = lines.firstNotNullOfOrNull { RANGE.find(it)?.groupValues?.get(1)?.toInt() }
        asked += path
        val out = client.getOutputStream()
        when {
            path.endsWith(".m3u8") -> out.playlist(middle = path.removeSuffix(".m3u8"))
            path == GONE -> out.head("404 Not Found", "text/plain", 0)
            from == null -> out.head("200 OK", "video/mp4", SIZE)
            path == WEAK -> out.weak(from, bytesBeforeTheCut(weakFetches.incrementAndGet()))
            else -> out.part(from, SIZE)
        }
        out.flush()
    }

    private fun OutputStream.weak(from: Int, bytes: Int?) = when {
        bytes == null -> head("503 Service Unavailable", "text/plain", 0)
        goesOnFromAPlace -> part(from, bytes)
        else -> {
            head("200 OK", "video/mp4", SIZE)
            write(ByteArray(minOf(bytes, SIZE)))
        }
    }

    private fun OutputStream.part(from: Int, bytes: Int) {
        head("206 Partial Content", "video/mp4", SIZE - from, "Content-Range: bytes $from-${SIZE - 1}/$SIZE\r\n")
        write(ByteArray(minOf(bytes, SIZE - from)))
    }

    private fun OutputStream.playlist(middle: String) {
        val list = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n" +
            listOf(FIRST, middle, LAST).joinToString("") { "#EXTINF:4,\n$it\n" } + "#EXT-X-ENDLIST\n"
        head("200 OK", "application/vnd.apple.mpegurl", list.length)
        write(list.toByteArray())
    }

    private fun OutputStream.head(status: String, type: String, length: Int, more: String = "") {
        val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\n"
        write("$head${more}Connection: close\r\n\r\n".toByteArray())
    }

    private fun inBackground(work: () -> Unit) {
        Thread(work).apply { isDaemon = true }.start()
    }

    override fun close(): Unit = socket.close()

    companion object {
        const val WEAK = "weak.mp4"
        const val GONE = "gone.ts"
        const val FIRST = "first.ts"
        const val LAST = "last.ts"
        const val SIZE = 400_000
        private const val BACKLOG = 16
        private val RANGE = Regex("""^range: bytes=(\d+)-""", RegexOption.IGNORE_CASE)
    }
}
