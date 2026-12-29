package com.dewijones92.totum.support

import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        in PARTS -> "audio/mpeg" to aTone(channels = if (path == PIANO) 2 else 1)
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

        private val SONG = """{"format":1,"id":"tin-boat","files":[
            {"address":"media/with.mp4","content":"withSinger",$FILM},
            {"address":"media/without.mp4","content":"withoutSinger",$FILM}],
            "tracks":[${part("voice", 1)},${part("piano", 2)},${part("guide", 1)}]}"""

        private const val PIANO = "/sing/songs/r7/audio/piano"
        private val PARTS = setOf("/sing/songs/r7/audio/voice", PIANO, "/sing/songs/r7/audio/guide")
        private const val RATE = 8_000
        private const val SAMPLES = 90 * RATE

        private fun part(name: String, channels: Int) = """{"content":"$name","speed":"normal","key":"original",
            "type":"audio/mpeg","samples":$SAMPLES,"sampleRate":$RATE,"channels":$channels,"cutAtStart":0,
            "pieces":[{"address":"audio/$name","from":0,"samples":$SAMPLES}]}"""

        /** Plain samples in place of an MP3: what a decoder makes of MP3 has its own test. */
        private fun aTone(channels: Int): ByteArray {
            val sound = SAMPLES * channels * Short.SIZE_BYTES
            val file = ByteBuffer.allocate(HEADER_BYTES + sound).order(ByteOrder.LITTLE_ENDIAN)
            file.put("RIFF".toByteArray()).putInt(HEADER_BYTES - 8 + sound).put("WAVEfmt ".toByteArray()).putInt(16)
            file.putShort(1).putShort(channels.toShort()).putInt(RATE).putInt(RATE * channels * Short.SIZE_BYTES)
            file.putShort((channels * Short.SIZE_BYTES).toShort()).putShort(16).put("data".toByteArray()).putInt(sound)
            repeat(SAMPLES * channels) { file.putShort(if (it / channels % 20 < 10) 2_000 else -2_000) }
            return file.array()
        }

        private const val HEADER_BYTES = 44
    }
}
