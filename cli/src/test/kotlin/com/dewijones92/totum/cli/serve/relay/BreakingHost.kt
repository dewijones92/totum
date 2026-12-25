package com.dewijones92.totum.cli.serve.relay

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

internal class BreakingHost(private val answer: (Asked) -> Answer) : AutoCloseable {

    class Asked(val path: String, val headers: Map<String, String>, val nth: Int) {
        val from: Int? = headers["range"]?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
        val to: Int? = headers["range"]?.substringAfter('-')?.toIntOrNull()
    }

    enum class Then { CLOSE, RESET, STALL }

    class Answer(
        val status: Int,
        val headers: Map<String, String>,
        val body: ByteArray = ByteArray(0),
        val then: Then = Then.CLOSE,
    )

    val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf())
    private val listener = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
    private val over = CountDownLatch(1)

    init {
        thread(isDaemon = true) {
            while (!listener.isClosed) {
                val client = runCatching { listener.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { client.use { runCatching { serve(it) } } }
            }
        }
    }

    fun url(path: String): String = "http://127.0.0.1:${listener.localPort}/$path"

    private fun serve(client: Socket) {
        val reader = client.getInputStream().bufferedReader()
        val lines = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        val headers = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val request = synchronized(asked) {
            Asked(lines.first().split(' ')[1], headers, asked.size + 1).also { asked += it }
        }
        val reply = answer(request)
        val head = "HTTP/1.1 ${reply.status} X\r\nConnection: close\r\n" +
            reply.headers.map { "${it.key}: ${it.value}\r\n" }.joinToString("") + "\r\n"
        val out = client.getOutputStream()
        try {
            out.write(head.toByteArray() + reply.body)
            out.flush()
        } catch (_: SocketException) {
            return
        }
        when (reply.then) {
            Then.CLOSE -> Unit
            Then.RESET -> {
                Thread.sleep(RESET_AFTER_MS)
                client.setSoLinger(true, 0)
            }
            Then.STALL -> over.await()
        }
    }

    override fun close() {
        over.countDown()
        listener.close()
    }

    companion object {
        private const val BACKLOG = 32
        private const val RESET_AFTER_MS = 500L
        const val TAG = "\"one\""

        /** What an ordinary web server says of [bytes], except that it sends nothing at or after [breaksAt]. */
        fun file(
            bytes: ByteArray,
            asked: Asked,
            breaksAt: Int = bytes.size,
            then: Then = Then.CLOSE,
            marks: Map<String, String> = mapOf("ETag" to TAG),
        ): Answer {
            val from = asked.from ?: 0
            if (from > 0 && from >= bytes.size) return Answer(416, mapOf("Content-Range" to "bytes */${bytes.size}"))
            val end = minOf(asked.to ?: Int.MAX_VALUE, bytes.size - 1) + 1
            val part = asked.headers["range"] != null
            val about = marks + mapOf(
                "Content-Type" to "application/octet-stream",
                "Accept-Ranges" to "bytes",
                "Content-Length" to "${end - from}",
            ) + if (part) mapOf("Content-Range" to "bytes $from-${end - 1}/${bytes.size}") else emptyMap()
            val sent = if (from < minOf(end, breaksAt)) bytes.copyOfRange(from, minOf(end, breaksAt)) else ByteArray(0)
            return Answer(if (part) 206 else 200, about, sent, then)
        }
    }
}
