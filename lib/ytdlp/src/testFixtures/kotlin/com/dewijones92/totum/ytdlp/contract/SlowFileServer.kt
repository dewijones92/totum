package com.dewijones92.totum.ytdlp.contract

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class SlowFileServer : AutoCloseable {

    val sent = AtomicLong()
    val requests = AtomicInteger()

    private val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
    val url: String = "http://127.0.0.1:${socket.localPort}/stopped.mp4"

    init {
        inBackground {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                inBackground { runCatching { answer(client) } }
            }
        }
    }

    private fun answer(client: Socket) = client.use {
        val reader = it.getInputStream().bufferedReader()
        val request = reader.readLine().orEmpty()
        while (reader.readLine().orEmpty().isNotEmpty()) continue
        requests.incrementAndGet()
        val out = it.getOutputStream()
        out.write(HEAD.toByteArray())
        out.flush()
        if (!request.startsWith("GET")) return@use
        val block = ByteArray(BLOCK)
        repeat(BLOCKS) {
            out.write(block)
            out.flush()
            sent.addAndGet(block.size.toLong())
            Thread.sleep(BLOCK_MS)
        }
    }

    private fun inBackground(work: () -> Unit) {
        Thread(work).apply { isDaemon = true }.start()
    }

    override fun close(): Unit = socket.close()

    companion object {
        private const val BLOCK = 65_536
        private const val BLOCKS = 300
        private const val BLOCK_MS = 100L
        private const val BACKLOG = 16
        const val SIZE = BLOCK.toLong() * BLOCKS
        private const val HEAD = "HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\n" +
            "Content-Length: $SIZE\r\nConnection: close\r\n\r\n"
    }
}
