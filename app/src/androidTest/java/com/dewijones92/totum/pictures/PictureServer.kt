package com.dewijones92.totum.pictures

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

internal class PictureServer(@Volatile var answering: Boolean = true) : Closeable {
    private val socket = ServerSocket(0)
    private val picture = colouredPicture()
    val asked = AtomicInteger()

    init {
        thread(isDaemon = true, name = "picture-server") {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: return@thread
                thread(isDaemon = true) { runCatching { answer(client) } }
            }
        }
    }

    val url: String = "http://127.0.0.1:${socket.localPort}/made-up-${System.nanoTime()}.png"

    override fun close() {
        runCatching { socket.close() }
    }

    private fun answer(client: Socket) = client.use {
        val input = client.getInputStream().bufferedReader()
        var line = input.readLine()
        while (!line.isNullOrBlank()) line = input.readLine()
        asked.incrementAndGet()
        val body = if (answering) picture else ByteArray(0)
        val status = if (answering) "200 OK" else "503 Service Unavailable"
        val head = "HTTP/1.1 $status\r\nContent-Type: image/png\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        client.getOutputStream().apply {
            write(head.toByteArray())
            write(body)
            flush()
        }
    }

    private fun colouredPicture(): ByteArray {
        val bitmap = Bitmap.createBitmap(PICTURE_WIDTH, PICTURE_HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.MAGENTA)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, BEST, out)
            out.toByteArray()
        }
    }

    private companion object {
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 180
        const val BEST = 100
    }
}

internal fun PixelMap.pixelsOfTheTestPicture(): Int {
    var count = 0
    for (y in 0 until height step 2) {
        for (x in 0 until width step 2) {
            if (this[x, y].isTheTestColour()) count++
        }
    }
    return count
}

private fun Color.isTheTestColour(): Boolean = red > STRONG && blue > STRONG && green < WEAK

private const val STRONG = 0.9f
private const val WEAK = 0.1f
