package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AStoppedDownloadLetsGoTest {

    private val request = DownloadRequest(HttpUrl.of("https://www.youtube.com/watch?v=abc"), File("work"))
    private var toldToStop = false

    private fun pythonFetching(blocks: Int) = FaultSafeBridge(
        BridgeTransport { _, args ->
            val listener = args.filterIsInstance<ProgressListener>().single()
            for (block in 1..blocks) {
                if (listener.stopped()) {
                    toldToStop = true
                    break
                }
                listener.onProgress(block * BLOCK, blocks * BLOCK, 1)
                Thread.sleep(BLOCK_MS)
            }
            if (toldToStop) {
                """{"ok":false,"kind":"stopped","detail":"d"}"""
            } else {
                """{"ok":true,"filepath":"work/a.mp4"}"""
            }
        },
    )

    @Test
    fun `a stop is told to the fetch that is running`() = runBlocking {
        pythonFetching(blocks = 1_000).downloading(request) { null }
            .flowOn(Dispatchers.IO)
            .first { it is DownloadEvent.Progress }

        assertTrue("the fetch ran to its end although nobody wanted it any more", toldToStop)
    }

    @Test
    fun `a download that is still wanted is never told to stop`() = runBlocking {
        val events = pythonFetching(blocks = 3).downloading(request) { null }.flowOn(Dispatchers.IO).toList()

        assertFalse(toldToStop)
        assertEquals(DownloadEvent.Completed::class, events.last()::class)
    }

    private companion object {
        const val BLOCK = 65_536L
        const val BLOCK_MS = 5L
    }
}
