package com.dewijones92.totum.support

import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** A karaoke page on this device with one made-up song, in the shape the real page promises (ADR 305). */
class MadeUpKaraokePage(private val film: ByteArray, private val picture: ByteArray) : Closeable {

    private val socket = ServerSocket(0)

    val address: String get() = "http://127.0.0.1:${socket.localPort}/sing"

    init {
        thread(isDaemon = true, name = "made-up-karaoke-page") {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { client.use(::answer) } }
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    private fun answer(client: Socket) {
        val asked = client.getInputStream().bufferedReader()
        val path = asked.readLine().orEmpty().split(' ').getOrNull(1).orEmpty()
        val range = generateSequence { asked.readLine()?.takeIf { it.isNotBlank() } }.toList()
            .firstOrNull { it.startsWith("Range:", ignoreCase = true) }?.substringAfter("bytes=")
        val (type, body) = whatIsAt(path)
        val first = range?.substringBefore('-')?.toIntOrNull() ?: 0
        val last = minOf(range?.substringAfter('-')?.toIntOrNull() ?: Int.MAX_VALUE, body.size - 1)
        val status = when {
            type == null -> "404 Not Found"
            first > last -> "416 Range Not Satisfiable"
            range != null -> "206 Partial Content"
            else -> "200 OK"
        }
        val length = maxOf(last - first + 1, 0)
        val head = listOfNotNull(
            "HTTP/1.1 $status",
            type?.let { "Content-Type: $it" },
            "Content-Length: $length",
            "Accept-Ranges: bytes",
            "Content-Range: bytes $first-$last/${body.size}".takeIf { range != null && length > 0 },
        )
        client.getOutputStream().run {
            write((head.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            write(body, minOf(first, body.size), length)
            flush()
        }
    }

    private fun whatIsAt(path: String): Pair<String?, ByteArray> = when (path) {
        "/sing/songs/index.json" -> "application/json" to INDEX.toByteArray()
        "/sing/songs/r7/tin-boat.json" -> "application/json" to SONG.toByteArray()
        "/sing/songs/r7/tin-boat.jpg" -> "image/jpeg" to picture
        WITH_SINGER, WITHOUT_SINGER -> "video/mp4" to film
        else -> null to ByteArray(0)
    }

    companion object {
        const val TITLE = "錫船 · Tin boat"
        const val WITH_SINGER = "/sing/songs/r7/media/with.mp4"
        const val WITHOUT_SINGER = "/sing/songs/r7/media/without.mp4"

        private const val INDEX = """{"format":1,"songs":[{"id":"tin-boat",
            "title":{"zh":"錫船","en":"Tin boat"},"credit":{"zh":"無名","en":"Nobody"},"seconds":90,
            "picture":"r7/tin-boat.jpg","data":"r7/tin-boat.json"}]}"""

        private const val FILM = """"bytes":1,"type":"video/mp4","seconds":90,"kind":"film",
            "speed":"normal","key":"original""""

        private const val SONG = """{"format":1,"id":"tin-boat","files":[
            {"address":"media/with.mp4","content":"withSinger",$FILM},
            {"address":"media/without.mp4","content":"withoutSinger",$FILM}]}"""
    }
}
