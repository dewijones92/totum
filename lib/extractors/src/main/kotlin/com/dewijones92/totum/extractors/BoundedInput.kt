package com.dewijones92.totum.extractors

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import java.io.EOFException

@Suppress("TooManyFunctions")
@UnstableApi
internal class BoundedInput(private val source: ExtractorInput, private val limit: Long) : ExtractorInput by source {
    private fun readRoom() = limit - source.position

    private fun peekRoom() = limit - source.peekPosition

    private fun within(length: Int, room: Long) = minOf(length.toLong(), room).toInt()

    private fun fits(length: Int, allowEndOfInput: Boolean, room: Long): Boolean {
        if (room >= length) return true
        if (allowEndOfInput && room <= 0) return false
        throw EOFException()
    }

    override fun getLength(): Long {
        val known = source.length
        return if (known == C.LENGTH_UNSET.toLong()) limit else minOf(known, limit)
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int =
        if (readRoom() <= 0) C.RESULT_END_OF_INPUT else source.read(target, offset, within(length, readRoom()))

    override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean =
        fits(length, allowEndOfInput, readRoom()) && source.readFully(target, offset, length, allowEndOfInput)

    override fun readFully(target: ByteArray, offset: Int, length: Int) {
        readFully(target, offset, length, false)
    }

    override fun skip(length: Int): Int =
        if (readRoom() <= 0) C.RESULT_END_OF_INPUT else source.skip(within(length, readRoom()))

    override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean =
        fits(length, allowEndOfInput, readRoom()) && source.skipFully(length, allowEndOfInput)

    override fun skipFully(length: Int) {
        skipFully(length, false)
    }

    override fun peek(target: ByteArray, offset: Int, length: Int): Int =
        if (peekRoom() <= 0) C.RESULT_END_OF_INPUT else source.peek(target, offset, within(length, peekRoom()))

    override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean =
        fits(length, allowEndOfInput, peekRoom()) && source.peekFully(target, offset, length, allowEndOfInput)

    override fun peekFully(target: ByteArray, offset: Int, length: Int) {
        peekFully(target, offset, length, false)
    }

    override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean =
        fits(length, allowEndOfInput, peekRoom()) && source.advancePeekPosition(length, allowEndOfInput)

    override fun advancePeekPosition(length: Int) {
        advancePeekPosition(length, false)
    }
}
