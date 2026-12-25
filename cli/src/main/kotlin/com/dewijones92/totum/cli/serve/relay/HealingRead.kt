package com.dewijones92.totum.cli.serve.relay

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

internal class HealingRead(
    private val sound: RelayedSound,
    private val first: Long,
    private val length: Long,
    private val total: Long,
    private var body: InputStream? = null,
    private val source: SourceAnswer? = null,
    private val from: (Long) -> InputStream,
) : InputStream() {
    private var passed = 0L

    @Volatile private var closed = false

    init {
        sound.begins(this)
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (passed < this.length) {
            val got = attempt(buffer, offset, minOf(length.toLong(), this.length - passed).toInt())
            if (got > 0) {
                passed += got
                sound.passed(this, got)
                return got
            }
        }
        return -1
    }

    private fun attempt(buffer: ByteArray, offset: Int, room: Int): Int = try {
        if (closed) throw IOException("this reader has left")
        val open = body ?: from(first + passed).also { body = it }
        val got = open.read(buffer, offset, room)
        if (got < 0) throw EOFException("the source ended")
        got
    } catch (e: IOException) {
        closeBody()
        if (closed) throw e
        sound.healOrGiveUp(this, first + passed, total, e, source)
        0
    }

    private fun closeBody() {
        runCatching { body?.close() }
        body = null
    }

    override fun close() {
        closed = true
        closeBody()
    }

    private companion object {
        const val BYTE_MASK = 0xff
    }
}
