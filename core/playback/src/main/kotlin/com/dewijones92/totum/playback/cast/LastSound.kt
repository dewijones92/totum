package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Its output as a copy, because a processor writes the next one into the same buffer. */
@OptIn(markerClass = [UnstableApi::class])
internal fun AudioProcessor.taken(): ByteBuffer {
    val made = output
    return ByteBuffer.allocateDirect(made.remaining()).order(ByteOrder.nativeOrder()).put(made).apply { flip() }
}

/** What [processors] still hold when no more sound comes. Each is emptied before it is told that this was the end. */
@OptIn(markerClass = [UnstableApi::class])
internal fun lastSoundOf(processors: List<AudioProcessor>): List<ByteBuffer> =
    processors.fold(emptyList()) { before, processor ->
        val made = before.map {
            processor.queueInput(it)
            processor.taken()
        }
        processor.queueEndOfStream()
        (made + processor.taken()).filter { it.hasRemaining() }
    }
