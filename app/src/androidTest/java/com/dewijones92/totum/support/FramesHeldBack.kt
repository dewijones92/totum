package com.dewijones92.totum.support

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lets a player learn what `clip.mp4` is and set up its decoders, and keeps the frames from it until [letGo].
 *
 * The clip has its index at the end. A player reads through to the index in one go, and then opens the file a second
 * time for the frames, so every opening after the first one waits.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class FramesHeldBack : DataSource.Factory {

    private val held = CountDownLatch(1)
    private val openings = AtomicInteger()

    fun letGo() = held.countDown()

    override fun createDataSource(): DataSource = Held(FileDataSource())

    private inner class Held(private val file: DataSource) : DataSource by file {
        override fun open(dataSpec: DataSpec): Long {
            if (openings.incrementAndGet() > 1) waitForLetGo()
            return file.open(dataSpec)
        }
    }

    private fun waitForLetGo() {
        try {
            held.await()
        } catch (stopped: InterruptedException) {
            // How a player stops a read when it is released.
            throw InterruptedIOException("released while the frames were held back").apply { initCause(stopped) }
        }
    }
}
